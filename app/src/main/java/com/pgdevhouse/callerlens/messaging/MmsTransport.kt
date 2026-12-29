package com.pgdevhouse.callerlens.messaging

import android.app.Activity
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.telephony.SmsManager
import android.telephony.SubscriptionManager
import androidx.core.content.FileProvider
import java.io.File
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal const val MMS_RESULT = "caller_lens_mms_result"
internal suspend fun readMmsPart(context: Context, uri: Uri): MmsPart = withContext(Dispatchers.IO) {
    val mime = context.contentResolver.getType(uri).orEmpty()
    require(mmsMediaAllowed(mime)) { "Choose a JPEG, PNG, GIF, MP4 or 3GP file." }
    val bytes = context.contentResolver.openInputStream(uri)?.use { stream ->
        val out = java.io.ByteArrayOutputStream()
        val buffer = ByteArray(8192)
        while (true) { val n = stream.read(buffer); if (n < 0) break; require(out.size() + n <= MMS_MAX_BYTES) { "Attachment exceeds the 280 KB limit." }; out.write(buffer, 0, n) }
        out.toByteArray()
    } ?: error("Could not open attachment")
    require(bytes.isNotEmpty()) { "Empty attachment" }
    val ext = when(mime) { "image/jpeg" -> "jpg"; "video/3gpp" -> "3gp"; else -> mime.substringAfter('/') }
    MmsPart(mime, "attachment-$ext.$ext", bytes)
}

// Only explicit Send actions call this transport. No automatic retries.
@Suppress("DEPRECATION")
internal suspend fun sendTestMms(context: Context, recipients: List<String>, body: String, media: List<MmsPart>, conversation: Boolean = false): Long = withContext(Dispatchers.IO) {
    check(nativeSmsBuild(context) && smsReady(context)) { "Choose RelayLink as your SMS app and allow messaging permissions first." }
    val sub = SubscriptionManager.getDefaultSmsSubscriptionId()
    check(SubscriptionManager.isValidSubscriptionId(sub)) { "Select a default SMS SIM first." }
    val manager = if (Build.VERSION.SDK_INT >= 31) context.getSystemService(SmsManager::class.java).createForSubscriptionId(sub) else SmsManager.getSmsManagerForSubscriptionId(sub)
    val id = UUID.randomUUID().toString()
    val pdu = encodeMms(recipients, body, media, id)
    val config = runCatching { manager.carrierConfigValues }.getOrNull()
    check(config?.getBoolean(SmsManager.MMS_CONFIG_MMS_ENABLED, true) != false) { "MMS is disabled on this SIM." }
    val carrierLimit = config?.getInt(SmsManager.MMS_CONFIG_MAX_MESSAGE_SIZE, 0) ?: 0
    require(carrierLimit <= 0 || pdu.size <= carrierLimit) { "Your carrier limits MMS to ${carrierLimit / 1000} KB. Choose fewer or smaller photos." }
    val thread = if (conversation) {
        android.provider.Telephony.Threads.getOrCreateThreadId(context, recipients.toSet())
    } else -1L
    val dir = File(context.cacheDir, "mms-test").apply { mkdirs() }
    val file = File(dir, "$id.pdu").apply { writeBytes(pdu) }
    val uri = FileProvider.getUriForFile(context, "${context.packageName}.mmsfiles", file)
    val callback = PendingIntent.getBroadcast(context, 0, Intent(context, MmsTestResultReceiver::class.java).apply {
        data = Uri.parse("callerlens://mms-test/$id"); putExtra("transaction", id); putExtra(MESSAGE_THREAD, thread)
    }, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    val state = File(context.noBackupFilesDir, MMS_RESULT)
    try {
        if (conversation) ConversationMms(context).create(id, recipients, pdu, sub, thread)
        runCatching { state.writeText("Submitted to carrier · awaiting result") }
        check(smsReady(context)) { "Messaging access changed. Check Android defaults." }
        manager.sendMultimediaMessage(context, uri, null, null, callback)
    } catch (e: Exception) {
        file.delete()
        if (conversation) runCatching { ConversationMms(context).result(id, false) }
        runCatching { state.writeText("MMS submission failed") }
        throw e
    }
    refreshConversationMessages(context)
    thread
}
private val resultWorker = java.util.concurrent.Executors.newSingleThreadExecutor()
class MmsTestResultReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val id = intent.getStringExtra("transaction") ?: return
        if (!id.matches(Regex("[a-f0-9-]{36}"))) return
        val code = resultCode
        val pending = goAsync()
        resultWorker.execute {
            try {
                File(context.cacheDir, "mms-test/$id.pdu").delete()
                runCatching { ConversationMms(context).result(id, code == Activity.RESULT_OK) }
                val detail = if (code == Activity.RESULT_OK) "Carrier reported send success (not a delivery receipt)" else mmsFailure(code)
                runCatching { File(context.noBackupFilesDir, MMS_RESULT).writeText(detail) }
                if (code != Activity.RESULT_OK) sendFailure(context, intent.getLongExtra(MESSAGE_THREAD, -1), "MMS", detail)
                else ReceptionDiagnostics.record(context, "MMS send", detail)
            } finally { pending.finish() }
        }
    }
}
