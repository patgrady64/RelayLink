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
import android.util.AtomicFile
import androidx.core.content.FileProvider
import java.io.File
import java.security.MessageDigest
import java.util.UUID
import java.util.concurrent.Executors

internal const val MMS_RECEIVE_RESULT = "caller_lens_mms_receive_result"
private val mmsWorker = Executors.newSingleThreadExecutor()
private val transferLock = Any()
private fun archive(context: Context) = File(context.noBackupFilesDir, "mms-received-test").apply { mkdirs() }
private fun status(context: Context, value: String) {
    runCatching { File(context.noBackupFilesDir, MMS_RECEIVE_RESULT).writeText(value) }
    runCatching { ReceptionDiagnostics.record(context, "MMS stage", value) }
}
private fun safeId(value: String) = value.matches(Regex("[a-f0-9]{64}"))
private fun captureKey(raw: ByteArray, sub: Int) = MessageDigest.getInstance("SHA-256")
    .digest(raw + sub.toString().toByteArray()).joinToString("") { "%02x".format(it.toInt() and 255) }
internal fun receivedMmsFiles(context: Context): List<File> = archive(context).listFiles()?.filter {
    it.name.endsWith(".pdu") && !File(it.parentFile, "${it.nameWithoutExtension}.deleted").exists() && it.length() in 1..(5L*1024*1024)
}?.sortedByDescending { it.lastModified() }.orEmpty()

internal data class PendingMms(val id: String, val time: Long, val downloaded: Boolean, val busy: Boolean, val detail: String)
private fun active(marker: File) = marker.isFile && System.currentTimeMillis() - marker.lastModified() in 0L..179_999L
internal fun pendingMms(context: Context, visible: Set<String>): List<PendingMms> {
    if (!smsReady(context)) return emptyList()
    val dir = archive(context)
    val files = dir.list()?.toSet().orEmpty()
    return files.asSequence().filter { it.endsWith(".notice") }.mapNotNull { name ->
        val id = name.removeSuffix(".notice")
        if (!safeId(id) || id in visible || "$id.native" in files || "$id.deleted" in files) return@mapNotNull null
        val downloaded = "$id.pdu" in files
        val busy = !downloaded && active(File(dir, "$id.attempt"))
        val problem = runCatching { File(dir, "$id.problem").takeIf { it.isFile }?.readText() }.getOrNull()
        val detail = when {
            busy -> "Downloading through your carrier…"
            problem != null -> problem
            downloaded -> "Saved locally. Check your cellular number for group messages."
            else -> "Download incomplete. Check mobile data and try again."
        }
        PendingMms(id, File(dir, name).lastModified(), downloaded, busy, detail)
    }.sortedByDescending { it.time }.toList()
}
private fun recordProblem(context: Context, id: String, detail: String) {
    runCatching { File(archive(context), "$id.problem").writeText(detail) }
    status(context, detail)
}

internal fun mmsFailure(code: Int): String = when (code) {
    SmsManager.MMS_ERROR_DATA_DISABLED, SmsManager.MMS_ERROR_NO_DATA_NETWORK -> "Check mobile data for your messaging SIM."
    SmsManager.MMS_ERROR_INACTIVE_SUBSCRIPTION, SmsManager.MMS_ERROR_INVALID_SUBSCRIPTION_ID -> "Check the active SMS SIM in Android settings."
    SmsManager.MMS_ERROR_INVALID_APN, SmsManager.MMS_ERROR_CONFIGURATION_ERROR -> "Check your carrier’s MMS settings."
    SmsManager.MMS_ERROR_MMS_DISABLED_BY_CARRIER -> "This carrier has disabled MMS."
    SmsManager.MMS_ERROR_HTTP_FAILURE -> "The carrier server rejected the request. The message may have expired."
    SmsManager.MMS_ERROR_RETRY, SmsManager.MMS_ERROR_UNABLE_CONNECT_MMS -> "Carrier unavailable. Try again when you have service."
    else -> "Carrier error $code. Check your connection and try again."
}

// The raw carrier notice, never an arbitrary user-entered URL, is the only download source.
internal fun captureIncomingMms(context: Context, intent: Intent) = synchronized(transferLock) {
    check(holdsSmsRole(context))
    val raw = intent.getByteArrayExtra("data") ?: error("Missing WAP notification")
    require(raw.size in 1..65536)
    // Delivery/read reports are not download notices.
    if (raw.size >= 2 && raw[0] == 0x8c.toByte() && raw[1] != 0x82.toByte()) return@synchronized
    val sub = incomingSubscription(intent)
    val id = captureKey(raw, sub)
    val dir = archive(context)
    if (File(dir, "$id.deleted").exists() || File(dir, "$id.pdu").exists() || File(dir, "$id.native").exists()) return@synchronized
    val noticeFile = File(dir, "$id.notice")
    if (!noticeFile.exists()) noticeFile.writeBytes(raw)
    File(dir, "$id.sub").writeText(sub.toString())
    if (active(File(dir, "$id.attempt"))) return@synchronized
    try {
        startDownload(context, id, sub, raw)
    } catch (e: Exception) {
        recordProblem(context, id, if (!smsReady(context)) "Allow messaging permissions to download." else "Download could not start. Check your SIM and mobile data.")
        throw e
    } finally { refreshConversationMessages(context) }
}

@Suppress("DEPRECATION")
private fun startDownload(context: Context, id: String, sub: Int, raw: ByteArray) {
    check(nativeSmsBuild(context) && smsReady(context))
    check(SubscriptionManager.isValidSubscriptionId(sub)) { "Select your SMS SIM first." }
    require(captureKey(raw, sub) == id)
    status(context, "Original notice retained · decoding notification")
    val notice = decodeMmsNotice(raw)
    val manager = if (Build.VERSION.SDK_INT >= 31) context.getSystemService(SmsManager::class.java).createForSubscriptionId(sub)
        else SmsManager.getSmsManagerForSubscriptionId(sub)
    val appendId = runCatching { manager.carrierConfigValues.getBoolean(SmsManager.MMS_CONFIG_APPEND_TRANSACTION_ID) }.getOrDefault(false)
    val location = notice.downloadLocation(appendId)
    val dir = archive(context)
    val marker = File(dir, "$id.attempt")
    check(!active(marker)) { "Download already in progress." }
    val token = UUID.randomUUID().toString()
    val output = File(context.cacheDir, "mms-test").apply { mkdirs() }.resolve("receive-$id-$token.pdu")
    val previous = marker.takeIf { it.isFile }?.readText()
    if (previous != null && previous.matches(Regex("[a-f0-9-]{36}"))) File(output.parentFile, "receive-$id-$previous.pdu").delete()
    marker.writeText(token)
    try {
        output.writeBytes(byteArrayOf())
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.mmsfiles", output)
        val callback = PendingIntent.getBroadcast(context, 0, Intent(context, IncomingMmsResultReceiver::class.java).apply {
            data = Uri.parse("callerlens://mms-receive/$id/$token")
            putExtra("capture_id", id); putExtra("attempt", token)
        }, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        File(dir, "$id.problem").delete()
        manager.downloadMultimediaMessage(context, location, uri, null, callback)
        status(context, "Incoming MMS detected · downloading through carrier")
    } catch (e: Exception) {
        marker.delete(); output.delete()
        throw e
    }
}

/** A local recheck never downloads again. Neither path sends any messages. */
internal fun recoverMms(context: Context, id: String): String = synchronized(transferLock) {
    check(smsReady(context)); require(safeId(id))
    val dir = archive(context)
    check(!File(dir, "$id.deleted").exists() && !File(dir, "$id.native").exists()) { "This message is no longer pending." }
    val file = File(dir, "$id.pdu")
    val notice = File(dir, "$id.notice")
    require(notice.length() in 1..65536L)
    val sub = File(dir, "$id.sub").readText().toInt()
    if (file.exists()) {
        require(file.length() in 1..(5L*1024*1024))
        val route = importDownload(context, id, file)
        refreshConversationMessages(context)
        if (route != null) "Check your conversations." else "Still unresolved. Check group messaging setup."
    } else {
        startDownload(context, id, sub, notice.readBytes())
        refreshConversationMessages(context)
        "Download requested."
    }
}

private data class Received(val thread: Long, val sender: String, val destination: String, val preview: String, val text: String)
private fun importDownload(context: Context, id: String, file: File): Received? {
    val dir = archive(context)
    val decoded = runCatching { decodeConversationMms(file.readBytes()) }.getOrNull()
    if (decoded == null) {
        recordProblem(context, id, "Unsupported MMS format. The original is saved on this device.")
        return null
    }
    if (!smsReady(context)) {
        recordProblem(context, id, "Restore SMS access, then recheck this message.")
        return null
    }
    val sender = decoded.sender ?: runCatching { decodeMmsNotice(File(dir, "$id.notice").readBytes()).sender }.getOrNull()
    val sub = File(dir, "$id.sub").readText().toInt()
    val people = groupDestination(context, decoded, sender, sub)
    if (sender == null || people == null) {
        recordProblem(context, id, "Unresolved MMS participant(s). Check your own cellular number for groups.")
        return null
    }
    val saved = ConversationMms(context).received(id, decoded, sender, sub, file.lastModified()) ?: return null
    File(dir, "$id.problem").delete()
    status(context, if (saved.second) "MMS saved to Android native inbox" else "MMS saved in the private conversation archive")
    val parts = decoded.parts
    val caption = parts.filter { it.mime == "text/plain" }.joinToString("\n") { it.bytes.toString(Charsets.UTF_8) }
    val preview = multimediaPreview(caption, parts.any { it.mime.startsWith("image/") }, parts.any { it.mime.startsWith("video/") })
    return Received(saved.first, sender, people.joinToString(", "), preview, caption)
}

class IncomingMmsResultReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val id = intent.getStringExtra("capture_id") ?: return
        if (!safeId(id)) return
        val token = intent.getStringExtra("attempt")
        if (token != null && !token.matches(Regex("[a-f0-9-]{36}"))) return
        val code = resultCode
        val pending = goAsync()
        mmsWorker.execute {
            try {
                val received = synchronized(transferLock) {
                    val dir = archive(context)
                    val marker = File(dir, "$id.attempt")
                    val output = File(context.cacheDir, if (token == null) "mms-test/receive-$id.pdu" else "mms-test/receive-$id-$token.pdu")
                    if (token != marker.takeIf { it.isFile }?.readText()) { output.delete(); return@execute }
                    val file = File(dir, "$id.pdu")
                    try {
                        if (File(dir, "$id.deleted").exists() || file.exists() || File(dir, "$id.native").exists()) return@execute
                        if (code != Activity.RESULT_OK || output.length() !in 1..(5L*1024*1024)) {
                            recordProblem(context, id, if (code == Activity.RESULT_OK) "No usable data received or MMS exceeds 5 MB." else mmsFailure(code))
                            null
                        } else {
                            val atomic = AtomicFile(file)
                            val stream = atomic.startWrite()
                            try { stream.write(output.readBytes()); atomic.finishWrite(stream) }
                            catch (e: Exception) { atomic.failWrite(stream); throw e }
                            importDownload(context, id, file)
                        }
                    } catch (_: Exception) {
                        recordProblem(context, id, "MMS could not be opened. Check storage and retry.")
                        null
                    } finally { marker.delete(); output.delete() }
                }
                val thread = received?.thread
                val sender = received?.sender
                val preview = received?.preview
                refreshConversationMessages(context)
                runCatching { smsNotification(context, thread, mms = true, sender = sender, preview = preview,
                    replyAddress = received?.destination, analysisText = received?.text) }
            } finally { pending.finish() }
        }
    }
}
