package com.pgdevhouse.callerlens.messaging

import android.Manifest
import android.app.Activity
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.role.RoleManager
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.net.Uri
import android.os.Build
import android.provider.Telephony
import android.telephony.SmsManager
import android.telephony.SubscriptionManager
import androidx.core.app.NotificationCompat
import androidx.core.app.RemoteInput
import com.pgdevhouse.callerlens.MainActivity
import com.pgdevhouse.callerlens.R
import com.pgdevhouse.callerlens.hasPermission
import com.pgdevhouse.callerlens.data.PersonalizationStore
import com.pgdevhouse.callerlens.data.notificationShowsPreview
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal const val OPEN_MESSAGES = "caller_lens_open_messages"
internal const val MESSAGE_ADDRESS = "caller_lens_message_address"
internal const val MESSAGE_BODY = "caller_lens_message_body"
internal const val MESSAGE_THREAD = "caller_lens_message_thread"
internal const val OPEN_MMS_RECOVERY = "caller_lens_open_mms_recovery"
internal const val MMS_NOTICE = "caller_lens_mms_notice"
internal const val SMS_CHANNEL = "caller_lens_sms"
internal val smsPermissions = arrayOf(Manifest.permission.READ_SMS, Manifest.permission.SEND_SMS, Manifest.permission.RECEIVE_SMS, Manifest.permission.RECEIVE_MMS, Manifest.permission.RECEIVE_WAP_PUSH)
// Both build types declare the Android messaging components. The test lab is separate.
internal fun messagingLabAvailable(context: Context) = context.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0
internal fun nativeSmsBuild(context: Context) = context.getSystemService(RoleManager::class.java).isRoleAvailable(RoleManager.ROLE_SMS)
internal fun holdsSmsRole(context: Context): Boolean = nativeSmsBuild(context) && context.getSystemService(RoleManager::class.java).isRoleHeld(RoleManager.ROLE_SMS)
// WAP pushes with the MMS MIME type are delivered under RECEIVE_MMS.
// Some phones decline the separate generic WAP permission even for the SMS role.
internal fun smsReady(context: Context) = holdsSmsRole(context) && smsPermissions.all {
    it == Manifest.permission.RECEIVE_WAP_PUSH || hasPermission(context, it)
}
internal fun externalSms(context: Context, number: String = "", body: String = ""): Boolean = runCatching {
    val pkg = Telephony.Sms.getDefaultSmsPackage(context)
    if (pkg == null || pkg == context.packageName) return false
    val launch = if (number.isBlank() && body.isBlank()) context.packageManager.getLaunchIntentForPackage(pkg) else null
    context.startActivity(launch ?: Intent(Intent.ACTION_SENDTO, Uri.fromParts("smsto", number, null)).setPackage(pkg).putExtra("sms_body", body))
    true
}.getOrDefault(false)
/** Use the sending SIM's country (then the device locale) for full international
 * equivalence. Short codes and unparseable numbers match only their exact digits. */
internal fun directConversationNumberKey(context: Context): (String) -> String {
    val country = runCatching {
        context.getSystemService(android.telephony.TelephonyManager::class.java)
            .createForSubscriptionId(defaultMmsSubscription()).simCountryIso.orEmpty()
    }.getOrDefault("").ifBlank { java.util.Locale.getDefault().country }.uppercase(java.util.Locale.ROOT)
    // The region is read once and keys are cached for this inbox snapshot, not
    // looked up from the telephony service for every row or every keystroke.
    val cache = mutableMapOf<String, String>()
    return { number ->
        cache.getOrPut(number) {
            runCatching { android.telephony.PhoneNumberUtils.formatNumberToE164(number, country) }.getOrNull() ?: number
        }
    }
}
internal class SmsRepository(private val context: Context) {
    private val resolver get() = context.contentResolver
    @Volatile var nativeHistoryUnavailable = false
        private set
    suspend fun rows(onlyThread: Long? = null): List<SmsRow> = withContext(Dispatchers.IO) {
        require(onlyThread == null || onlyThread > 0)
        check(smsReady(context)) { "SMS access unavailable" }
        val columns = arrayOf("_id", "thread_id", "address", "body", "date", "type", "read", "status")
        val result = mutableListOf<SmsRow>()
        resolver.query(Telephony.Sms.CONTENT_URI, columns, onlyThread?.let { "thread_id=?" },
            onlyThread?.let { arrayOf(it.toString()) }, "date DESC, _id DESC")?.use { c ->
            while (c.moveToNext()) {
                currentCoroutineContext().ensureActive()
                result += SmsRow(c.getLong(0), c.getLong(1), c.getString(2).orEmpty(), c.getString(3).orEmpty(), c.getLong(4), c.getInt(5), c.getInt(6) != 0, delivered = c.getInt(5) == 2 && c.getInt(7) == 0 && !c.isNull(7))
            }
        } ?: error("SMS provider unavailable")
        val native = runCatching { NativeMms(context).rows(onlyThread) }
        currentCoroutineContext().ensureActive()
        if (onlyThread != null) native.getOrThrow()
        nativeHistoryUnavailable = native.isFailure
        val nativeRows = native.getOrDefault(emptyList())
        val unresolvedIds = nativeRows.filter { it.address.isBlank() && it.threadId > 0 }.map { it.threadId }.toSet()
        val threadAddresses = readCanonicalThreadAddresses(unresolvedIds)
        result + nativeRows.map { row ->
            if (row.address.isBlank()) row.copy(canonicalThreadAddress = threadAddresses[row.threadId]) else row
        } + ConversationMms(context).rows().filter { onlyThread == null || it.threadId == onlyThread }
    }
    /** Best effort, read-only lookup using the AOSP telephony provider's
     * conversation recipient IDs and canonical-address endpoints. Some OEMs
     * don't expose them; older consistent rows remain the fallback. */
    private fun readCanonicalThreadAddresses(threadIds: Set<Long>): Map<Long, String> {
        if (threadIds.isEmpty() || !smsReady(context)) return emptyMap()
        return runCatching {
            val recipientsByThread = mutableMapOf<Long, String>()
            val threadsUri = Telephony.Threads.CONTENT_URI.buildUpon().appendQueryParameter("simple", "true").build()
            val projection = arrayOf("_id", "recipient_ids")
            // Bound the SQL argument count without querying unrelated threads.
            for (batch in threadIds.chunked(200)) {
                val placeholders = batch.joinToString(",") { "?" }
                resolver.query(threadsUri, projection, "_id IN ($placeholders)", batch.map { it.toString() }.toTypedArray(), null)?.use { c ->
                    val threadColumn = c.getColumnIndex("_id")
                    val recipientColumn = c.getColumnIndex("recipient_ids")
                    if (threadColumn >= 0 && recipientColumn >= 0) {
                        while (c.moveToNext()) {
                            val id = c.getLong(threadColumn)
                            if (id in threadIds && !c.isNull(recipientColumn)) recipientsByThread[id] = c.getString(recipientColumn)
                        }
                    }
                }
            }
            val canonicalUri = Uri.parse("content://mms-sms/canonical-address")
            val cache = mutableMapOf<Long, String?>()
            val addresses = mutableMapOf<Long, String>()
            for ((id, recipientIds) in recipientsByThread) {
                val resolved = resolveCanonicalRecipients(recipientIds) { recipientId ->
                    if (cache.containsKey(recipientId)) cache[recipientId] else {
                        // OEM providers differ: some expose the singular item URI,
                        // others only the canonical-addresses collection.
                        val value = sequenceOf(
                            Triple(ContentUris.withAppendedId(canonicalUri, recipientId), null, null),
                            Triple(Uri.parse("content://mms-sms/canonical-addresses"), "_id=?", arrayOf(recipientId.toString()))
                        ).mapNotNull { (uri, selection, args) ->
                            runCatching {
                                resolver.query(uri, null, selection, args, null)?.use { c ->
                                    val column = c.getColumnIndex("address")
                                    val idColumn = c.getColumnIndex("_id")
                                    if (column >= 0 && c.moveToFirst() && !c.isNull(column) &&
                                        (if (selection != null) idColumn >= 0 && c.getLong(idColumn) == recipientId
                                         else idColumn < 0 || c.getLong(idColumn) == recipientId)) {
                                        c.getString(column).takeIf { !c.moveToNext() }
                                    } else null
                                }
                            }.getOrNull()?.let(::smsDestination)
                        }.firstOrNull()
                        cache[recipientId] = value
                        value
                    }
                }
                if (resolved != null) addresses[id] = resolved
            }
            addresses
        }.getOrDefault(emptyMap())
    }
    suspend fun threadFor(address: String): Long = withContext(Dispatchers.IO) {
        check(smsReady(context)); Telephony.Threads.getOrCreateThreadId(context, address)
    }
    suspend fun markRead(threadId: Long) = withContext(Dispatchers.IO) {
        if (smsReady(context)) resolver.update(Telephony.Sms.CONTENT_URI, ContentValues().apply { put("read", 1); put("seen", 1) }, "thread_id=? AND type=1 AND (read=0 OR seen=0)", arrayOf(threadId.toString()))
        if (smsReady(context)) ConversationMms(context).markRead(threadId)
    }
    suspend fun deleteMessages(messages: List<SmsRow>) = withContext(Dispatchers.IO) {
        check(smsReady(context)) { "Messaging access is unavailable." }
        require(messages.isNotEmpty() && messages.all { it.canDelete }) { "Wait for pending messages before deleting." }
        for (message in messages.distinctBy { it.stableKey }) {
            check(smsReady(context))
            if (message.mediaKey != null) ConversationMms(context).delete(message.mediaKey)
            else {
                require(message.id >= 0)
                val deleted = resolver.delete(ContentUris.withAppendedId(Telephony.Sms.CONTENT_URI, message.id), "thread_id=? AND type NOT IN (4,6)", arrayOf(message.threadId.toString()))
                check(deleted > 0) { "Could not delete one of the messages. Refresh to see which messages remain." }
                java.io.File(context.noBackupFilesDir, "sms-delivery-${message.id}").delete()
            }
        }
        refreshConversationMessages(context)
    }
    suspend fun markUnread(message: SmsRow) = withContext(Dispatchers.IO) {
        check(smsReady(context)); require(message.incoming)
        if (message.mediaKey != null) ConversationMms(context).markUnread(message.mediaKey)
        else resolver.update(ContentUris.withAppendedId(Telephony.Sms.CONTENT_URI, message.id), ContentValues().apply { put("read", 0) }, "type=1", null)
        refreshConversationMessages(context)
    }
    suspend fun send(address: String, body: String): Long = withContext(Dispatchers.IO) { sendNow(address, body) }
    @Suppress("DEPRECATION")
    fun sendNow(address: String, body: String): Long {
        check(smsReady(context)) { "Set DialSpace as the SMS app and allow permissions first." }
        val number = requireNotNull(smsDestination(address)) { "Enter one valid phone number." }
        require(body.isNotBlank()) { "Enter a message." }
        val subscription = SubscriptionManager.getDefaultSmsSubscriptionId()
        check(SubscriptionManager.isValidSubscriptionId(subscription)) { "Select a default SMS SIM in Android settings." }
        val manager = if (Build.VERSION.SDK_INT >= 31) context.getSystemService(SmsManager::class.java).createForSubscriptionId(subscription) else SmsManager.getSmsManagerForSubscriptionId(subscription)
        val parts = manager.divideMessage(body)
        check(parts.isNotEmpty())
        val thread = Telephony.Threads.getOrCreateThreadId(context, number)
        val row = resolver.insert(Telephony.Sms.Outbox.CONTENT_URI, ContentValues().apply {
            put("thread_id", thread); put("address", number); put("body", body); put("date", System.currentTimeMillis()); put("type", 4); put("status", 32); put("read", 1); put("seen", 1); put("sub_id", subscription)
        }) ?: error("Could not save outgoing message")
        val id = ContentUris.parseId(row)
        try {
            val sent = ArrayList(parts.indices.map { index ->
                PendingIntent.getBroadcast(context, 0, Intent(context, SmsSentReceiver::class.java).apply {
                    data = Uri.parse("callerlens://sms-result/$id/$index"); putExtra("id", id); putExtra("part", index); putExtra("total", parts.size)
                }, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
            })
            val delivery = ArrayList(parts.indices.map { index ->
                PendingIntent.getBroadcast(context, 0, Intent(context, SmsDeliveryReceiver::class.java).apply {
                    data = Uri.parse("callerlens://sms-delivery/$id/$index"); putExtra("id", id); putExtra("part", index); putExtra("total", parts.size)
                }, PendingIntent.FLAG_MUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
            })
            if (parts.size == 1) manager.sendTextMessage(number, null, body, sent[0], delivery[0])
            else manager.sendMultipartTextMessage(number, null, parts, sent, delivery)
        } catch (e: Exception) {
            resolver.update(row, ContentValues().apply { put("type", 5) }, null, null)
            throw e
        }
        return thread
    }
    companion object {
        @Synchronized fun recordDelivery(context: Context, id: Long, part: Int, total: Int) {
            if (!smsReady(context) || id < 0 || total !in 1..1000 || part !in 0 until total) return
            val row = ContentUris.withAppendedId(Telephony.Sms.CONTENT_URI, id)
            val state = context.contentResolver.query(row, arrayOf("type", "status"), null, null, null)?.use { if (it.moveToFirst()) it.getInt(0) to it.getInt(1) else null } ?: return
            if (state.first !in listOf(2, 4) || state.second != 32) return
            val file = java.io.File(context.noBackupFilesDir, "sms-delivery-$id")
            val done = if (file.exists()) file.readLines().mapNotNull(String::toIntOrNull).toMutableSet() else mutableSetOf()
            done.add(part)
            if ((0 until total).all { it in done }) {
                context.contentResolver.update(row, ContentValues().apply { put("status", 0) }, "type IN (2,4) AND status=32", null)
                file.delete()
            } else file.writeText(done.sorted().joinToString("\n"))
        }
        @Synchronized fun recordPart(context: Context, id: Long, part: Int, total: Int, resultCode: Int) {
            if (!smsReady(context) || id < 0 || total < 1 || part !in 0 until total) return
            val row = ContentUris.withAppendedId(Telephony.Sms.CONTENT_URI, id)
            val thread = context.contentResolver.query(row, arrayOf("type", "thread_id"), null, null, null)?.use {
                if (it.moveToFirst() && it.getInt(0) == 4) it.getLong(1) else null
            } ?: return
            // Keep only callback IDs (no message text) in a no-backup directory.
            val file = java.io.File(context.noBackupFilesDir, "sms-parts-$id")
            val done = if (file.exists()) file.readLines().mapNotNull(String::toIntOrNull).toMutableSet() else mutableSetOf()
            if (resultCode == Activity.RESULT_OK) done.add(part)
            val status = sendResult(total, done, resultCode != Activity.RESULT_OK)
            if (status == 4) file.writeText(done.sorted().joinToString("\n"))
            else {
                val updated = context.contentResolver.update(row, ContentValues().apply {
                    put("type", status)
                    if (status == 5) put("status", 64)
                }, "type=4", null)
                file.delete()
                if (updated > 0) {
                    refreshConversationMessages(context)
                    if (status == 5) {
                        java.io.File(context.noBackupFilesDir, "sms-delivery-$id").delete()
                        val reason = when (resultCode) {
                            SmsManager.RESULT_ERROR_NO_SERVICE -> "No cellular service."
                            SmsManager.RESULT_ERROR_RADIO_OFF -> "Check airplane mode and mobile service."
                            SmsManager.RESULT_ERROR_LIMIT_EXCEEDED -> "Android’s text message sending limit was reached."
                            SmsManager.RESULT_ERROR_SHORT_CODE_NOT_ALLOWED, SmsManager.RESULT_ERROR_SHORT_CODE_NEVER_ALLOWED -> "Short-code messaging is restricted."
                            else -> "Android reported error $resultCode."
                        }
                        sendFailure(context, thread, "SMS", reason)
                    } else ReceptionDiagnostics.record(context, "SMS send", "Submitted all $total part(s)")
                }
            }
        }
    }
}
internal fun smsNotification(context: Context, threadId: Long?, mms: Boolean = false, saveFailed: Boolean = false, sender: String? = null, preview: String? = null, replyAddress: String? = sender, analysisText: String? = preview, held: ProtectionAction? = null) {
    if (!holdsSmsRole(context)) return
    val protection = held ?: if (!saveFailed && threadId != null && threadId > 0 && !sender.isNullOrBlank() && preview != null) {
        val direct = !mms || (replyAddress != null && protectionKey(replyAddress) == protectionKey(sender) && protectionKey(sender) != null)
        runCatching { ProtectionStore(context).received(threadId, sender, analysisText.orEmpty(), direct) }.getOrDefault(ProtectionAction.ALLOW)
    } else ProtectionAction.ALLOW
    val notificationSettings = PersonalizationStore(context).notifications()
    val conversation = if (threadId != null && threadId > 0) ConversationPreferences(context).get(threadId) else ConversationSettings()
    // Muting affects notifications only; persistence and unread counters are unchanged.
    if (!saveFailed && threadId != null && threadId > 0 && conversation.muted) return
    if (protection == ProtectionAction.REVIEW && !notificationSettings.reviewAlerts) return
    if (protection == ProtectionAction.WARN && !notificationSettings.warnings) return
    if (Build.VERSION.SDK_INT >= 33 && !hasPermission(context, Manifest.permission.POST_NOTIFICATIONS)) return
    if (held == null && !saveFailed && threadId != null && threadId > 0 && !sender.isNullOrBlank() && preview != null &&
        DeferredNotifications.hold(context, threadId, mms, protection)) return
    val manager = ensureMessageChannels(context)
    val channel = when (protection) {
        ProtectionAction.REVIEW -> SPAM_REVIEW_CHANNEL
        ProtectionAction.WARN -> SPAM_WARNING_CHANNEL
        ProtectionAction.ALLOW -> SMS_CHANNEL
    }
    val id = if (threadId != null && threadId > 0) 1000 + (threadId % 100000).toInt() else if (mms) 900 else 1000
    val open = PendingIntent.getActivity(context, id, Intent(context, MainActivity::class.java).apply {
        putExtra(OPEN_MESSAGES, true)
        if (protection == ProtectionAction.REVIEW) putExtra(OPEN_SPAM, true)
        else if (threadId != null && threadId > 0) putExtra(MESSAGE_THREAD, threadId)
        else if (mms) putExtra(OPEN_MMS_RECOVERY, true)
        addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
    }, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    val isGroup = (mmsRecipients(replyAddress.orEmpty())?.size ?: 0) > 1
    val originalTitle = when {
        saveFailed -> "SMS could not be saved"
        !sender.isNullOrBlank() -> messageSenderLabel(sender, messageContactName(context, sender)) + if (isGroup) " · Group MMS" else ""
        mms && preview == null -> "MMS needs attention"
        mms -> "New multimedia message"
        else -> "New text message"
    }
    val showPreview = notificationShowsPreview(notificationSettings, conversation.hidePreview, saveFailed)
    val title = when {
        protection == ProtectionAction.REVIEW -> "Spam inbox"
        !showPreview -> if (protection == ProtectionAction.WARN) "Possible spam" else "DialSpace"
        protection == ProtectionAction.WARN -> "Possible spam · $originalTitle"
        else -> originalTitle
    }
    val text = when {
        protection == ProtectionAction.REVIEW -> "A conversation is ready to review"
        saveFailed -> "Switch to your normal messaging app and ask the sender to resend."
        mms && preview == null -> "Open Messages and check MMS recovery."
        !showPreview -> "New message"
        preview != null -> boundedMessagePreview(preview)
        mms -> "Open Messages and check MMS recovery."
        else -> "New text message"
    }
    // Android controls sensitive lock-screen visibility. The public version never contains sender/body.
    val publicVersion = NotificationCompat.Builder(context, channel).setSmallIcon(R.drawable.ic_dial_space)
        .setContentTitle("DialSpace").setContentText("New message")
        .setVisibility(NotificationCompat.VISIBILITY_PUBLIC).build()
    val builder = NotificationCompat.Builder(context, channel).setSmallIcon(R.drawable.ic_dial_space)
        .setContentTitle(title).setContentText(text).setStyle(NotificationCompat.BigTextStyle().bigText(text))
        .setCategory(NotificationCompat.CATEGORY_MESSAGE).setContentIntent(open).setAutoCancel(true)
        .setVisibility(NotificationCompat.VISIBILITY_PRIVATE).setPublicVersion(publicVersion)
    if (threadId != null && threadId > 0 && !saveFailed && preview != null && protection != ProtectionAction.REVIEW) {
        fun actionIntent(action: String, mutable: Boolean): PendingIntent = PendingIntent.getBroadcast(context, id,
            Intent(context, MessageNotificationReceiver::class.java).apply {
                this.action = action; data = Uri.parse("callerlens://notification/$action/$threadId")
                putExtra(MESSAGE_THREAD, threadId); putExtra(MESSAGE_ADDRESS, replyAddress.orEmpty())
            }, PendingIntent.FLAG_UPDATE_CURRENT or (if (mutable) PendingIntent.FLAG_MUTABLE else PendingIntent.FLAG_IMMUTABLE))
        builder.addAction(NotificationCompat.Action.Builder(0, "Mark read", actionIntent("mark-read", false)).build())
        if (showPreview && mmsRecipients(replyAddress.orEmpty()) != null) builder.addAction(
            NotificationCompat.Action.Builder(0, if (isGroup) "Reply to group" else "Reply", actionIntent("reply", true))
                .addRemoteInput(RemoteInput.Builder("message_reply").setLabel("Reply").build())
                .setAllowGeneratedReplies(false).build())
    }
    synchronized(MessageNotificationGate.lock) {
        // A privacy/mute change during contact lookup must not post an old visible preview.
        if (!saveFailed) {
            if (PersonalizationStore(context).notifications() != notificationSettings) return
            if (threadId != null && threadId > 0 && ConversationPreferences(context).get(threadId) != conversation) return
        }
        runCatching { manager.notify(id, builder.build()) }
    }
}


// A failure is independent of an incoming notification in the same conversation.
// Send failures never trigger a resend, reveal the recipient, or offer a reply.
internal fun sendFailure(context: Context, thread: Long, kind: String, reason: String) {
    if (!holdsSmsRole(context)) return
    ReceptionDiagnostics.record(context, "$kind send", reason)
    if (thread <= 0 || (Build.VERSION.SDK_INT >= 33 && !hasPermission(context, Manifest.permission.POST_NOTIFICATIONS))) return
    if (ConversationPreferences(context).get(thread).muted) return
    val open = PendingIntent.getActivity(context, 0, Intent(context, MainActivity::class.java).apply {
        data = Uri.parse("callerlens://failed/$thread")
        putExtra(OPEN_MESSAGES, true)
        putExtra(MESSAGE_THREAD, thread)
        addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
    }, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    val note = NotificationCompat.Builder(context, SMS_CHANNEL)
        .setSmallIcon(R.drawable.ic_dial_space).setContentTitle("$kind send failed")
        .setContentText(reason).setStyle(NotificationCompat.BigTextStyle().bigText(reason))
        .setVisibility(NotificationCompat.VISIBILITY_PRIVATE).setContentIntent(open).setAutoCancel(true).build()
    runCatching { ensureMessageChannels(context).notify("failed:$thread", 1, note) }
}
