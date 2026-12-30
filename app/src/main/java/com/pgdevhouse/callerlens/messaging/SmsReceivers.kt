package com.pgdevhouse.callerlens.messaging

import android.app.Service
import android.Manifest
import com.pgdevhouse.callerlens.hasPermission
import android.content.BroadcastReceiver
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.os.IBinder
import android.provider.Telephony
import android.widget.Toast
import java.util.concurrent.Executors

@Suppress("DEPRECATION")
internal fun incomingSubscription(intent: Intent): Int {
    // Devices send both Int and Long for the legacy subscription extra.
    val extras = intent.extras
    for (key in listOf(android.telephony.SubscriptionManager.EXTRA_SUBSCRIPTION_INDEX, "subscription")) {
        val value = (extras?.get(key) as? Number)?.toLong() ?: continue
        if (value in 0L until Int.MAX_VALUE.toLong()) return value.toInt()
    }
    return defaultMmsSubscription()
}

private val smsWorker = Executors.newSingleThreadExecutor()
// MMS downloads and quick replies can involve slow provider reads. A long
// conversation lookup should never postpone writing a newly delivered text.
private val noticeWorker = Executors.newSingleThreadExecutor()
private val actionWorker = Executors.newSingleThreadExecutor()
class IncomingSmsReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Telephony.Sms.Intents.SMS_DELIVER_ACTION || !nativeSmsBuild(context)) return
        ReceptionDiagnostics.record(context, "SMS_DELIVER", "Android default-app delivery observed")
        if (!holdsSmsRole(context) || !hasPermission(context, Manifest.permission.RECEIVE_SMS)) {
            ReceptionDiagnostics.record(context, "SMS save", "Role or receive permission missing")
            return
        }
        val pending = goAsync()
        smsWorker.execute {
            var stage = "role check"
            try {
                if (!holdsSmsRole(context)) { ReceptionDiagnostics.record(context, "SMS save", "Default role changed"); return@execute }
                stage = "decode"
                val parts = Telephony.Sms.Intents.getMessagesFromIntent(intent)
                val first = parts.firstOrNull() ?: error("No SMS parts")
                val address = first.displayOriginatingAddress ?: first.originatingAddress ?: error("No originating address")
                val body = parts.joinToString("") { it.displayMessageBody.orEmpty() }
                stage = "inbox insert"
                // Let Android's SMS provider allocate the conversation thread at insert time.
                // Avoid a separate thread lookup that can fail before the message is saved.
                val row = context.contentResolver.insert(Telephony.Sms.Inbox.CONTENT_URI, ContentValues().apply {
                    put("address", address); put("body", body); put("date", System.currentTimeMillis()); put("date_sent", first.timestampMillis); put("type", 1); put("read", 0); put("seen", 0)
                    val subscription = incomingSubscription(intent)
                    if (subscription >= 0) put("sub_id", subscription)
                }) ?: error("Provider returned no row")
                ReceptionDiagnostics.record(context, "SMS save", "Saved to Android inbox (${parts.size} part(s))")
                val thread = runCatching { context.contentResolver.query(row, arrayOf("thread_id"), null, null, null)?.use { if (it.moveToFirst()) it.getLong(0) else null } }.getOrNull()
                runCatching { context.contentResolver.notifyChange(Telephony.Sms.CONTENT_URI, null) }
                runCatching { smsNotification(context, thread, sender = address, preview = smsPreview(body), analysisText = body) }
            } catch (e: Exception) {
                ReceptionDiagnostics.record(context, "SMS save", "Failed at $stage (${e.javaClass.simpleName})")
                runCatching { smsNotification(context, null, saveFailed = true) }
            } finally { pending.finish() }
        }
    }
}
class SmsSentReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val code = resultCode
        val pending = goAsync()
        smsWorker.execute {
            try { SmsRepository.recordPart(context, intent.getLongExtra("id", -1), intent.getIntExtra("part", -1), intent.getIntExtra("total", 0), code) }
            catch (_: Exception) { /* Provider or role may have changed. Do not resend automatically. */ }
            finally { pending.finish() }
        }
    }
}
// Incoming MMS download, native storage and private PDU fallback.
class MmsNoticeReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Telephony.Sms.Intents.WAP_PUSH_DELIVER_ACTION || !nativeSmsBuild(context)) return
        ReceptionDiagnostics.record(context, "MMS push", "Android WAP push observed")
        if (!holdsSmsRole(context)) { ReceptionDiagnostics.record(context, "MMS stage", "Default SMS role missing"); return }
        val pending = goAsync()
        noticeWorker.execute {
            try {
                java.io.File(context.noBackupFilesDir, MMS_NOTICE).writeText(System.currentTimeMillis().toString())
                captureIncomingMms(context, intent)
            } catch (e: Exception) {
                ReceptionDiagnostics.record(context, "MMS stage", "Capture failed (${e.javaClass.simpleName}); see capture status")
                val file = java.io.File(context.noBackupFilesDir, MMS_RECEIVE_RESULT)
                runCatching { file.appendText(" · capture failed (${e.javaClass.simpleName})") }
                runCatching { smsNotification(context, null, mms = true) }
            } finally { pending.finish() }
        }
    }
}
class RespondViaMessageService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val address = intent?.data?.schemeSpecificPart.orEmpty()
        val text = intent?.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString().orEmpty()
        if (intent?.action != "android.intent.action.RESPOND_VIA_MESSAGE" || intent.data?.scheme !in listOf("sms", "smsto", "mms", "mmsto") || !smsReady(this) || smsDestination(address) == null || text.isBlank()) {
            stopSelf(startId); return START_NOT_STICKY
        }
        smsWorker.execute {
            try { SmsRepository(applicationContext).sendNow(address, text) }
            catch (_: Exception) { android.os.Handler(mainLooper).post { Toast.makeText(applicationContext, "Quick reply could not be sent. Open Messages to retry.", Toast.LENGTH_LONG).show() } }
            finally { stopSelf(startId) }
        }
        return START_NOT_STICKY
    }
}

/** SMS delivery reports are optional and carrier-specific. Only an explicit success
 * report for every segment is labeled Delivered, never a send callback alone. */
class SmsDeliveryReceiver : BroadcastReceiver() {
    @Suppress("DEPRECATION")
    override fun onReceive(context: Context, intent: Intent) {
        val pdu = intent.getByteArrayExtra("pdu") ?: return
        if (resultCode != android.app.Activity.RESULT_OK) return
        val message = runCatching {
            val format = intent.getStringExtra("format")
            if (format != null) android.telephony.SmsMessage.createFromPdu(pdu, format)
            else android.telephony.SmsMessage.createFromPdu(pdu)
        }.getOrNull() ?: return
        if (!message.isStatusReportMessage || message.status != 0) return
        val pending = goAsync()
        smsWorker.execute {
            try { SmsRepository.recordDelivery(context, intent.getLongExtra("id", -1), intent.getIntExtra("part", -1), intent.getIntExtra("total", 0)) }
            catch (_: Exception) { /* Keep prior status if provider access changed. */ }
            finally { pending.finish() }
        }
    }
}

/** Explicit, app-internal notification actions. Revalidate role, thread and exact
 * recipient set at action time; never turn a group reply into separate SMS sends. */
class MessageNotificationReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (!smsReady(context)) return
        val thread = intent.getLongExtra(MESSAGE_THREAD, -1)
        if (thread <= 0 || intent.action !in listOf("mark-read", "reply")) return
        val text = androidx.core.app.RemoteInput.getResultsFromIntent(intent)?.getCharSequence("message_reply")?.toString().orEmpty()
        val pending = goAsync()
        actionWorker.execute {
            try {
                kotlinx.coroutines.runBlocking {
                    val repo = SmsRepository(context)
                    if (intent.action == "reply") {
                        require(text.isNotBlank())
                        val sub = defaultMmsSubscription()
                        val recipients = requireNotNull(mmsRecipients(intent.getStringExtra(MESSAGE_ADDRESS).orEmpty()))
                        val expected = recipients.map { groupKey(context, it, sub) }.toSet()
                        val latest = conversations(repo.rows(thread), directConversationNumberKey(context)).firstOrNull { it.threadId == thread }
                        val actual = mmsRecipients(latest?.address.orEmpty())?.map { groupKey(context, it, sub) }?.toSet()
                        check(expected == actual) { "Conversation recipients changed. Open DialSpace." }
                        check(Telephony.Threads.getOrCreateThreadId(context, recipients.toSet()) == thread) { "Thread changed. Open DialSpace." }
                        if (recipients.size == 1) repo.send(recipients.single(), text)
                        else sendTestMms(context, recipients, text, emptyList(), conversation = true)
                    }
                    repo.markRead(thread)
                }
                context.getSystemService(android.app.NotificationManager::class.java).cancel(1000 + (thread % 100000).toInt())
            } catch (_: Exception) {
                runCatching { smsNotification(context, thread, preview = "Action could not be completed. Open DialSpace to check the conversation.", replyAddress = null) }
            } finally { pending.finish() }
        }
    }
}
