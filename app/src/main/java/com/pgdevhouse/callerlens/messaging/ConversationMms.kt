package com.pgdevhouse.callerlens.messaging

import android.content.Context
import android.provider.Telephony
import android.util.AtomicFile
import org.json.JSONObject
import java.io.File

/** Private PDU archive and compatibility fallback for older or provider-rejected MMS.
 * A durable provider link suppresses the private copy once the native record is stored. */
internal class ConversationMms(private val context: Context) {
    private val outgoing get() = File(context.noBackupFilesDir, "mms-conversation-out").apply { mkdirs() }
    private val incoming get() = File(context.noBackupFilesDir, "mms-received-test")
    private val uuid = Regex("[a-f0-9-]{36}")
    private val sha = Regex("[a-f0-9]{64}")
    private fun meta(id: String) = AtomicFile(File(outgoing, "$id.json"))
    private fun metadata(id: String) = JSONObject(meta(id).readFully().toString(Charsets.UTF_8))
    private fun write(id: String, json: JSONObject) {
        val f = meta(id); val stream = f.startWrite()
        try { stream.write(json.toString().toByteArray(Charsets.UTF_8)); f.finishWrite(stream) }
        catch (e: Exception) { f.failWrite(stream); throw e }
    }
    fun create(id: String, recipients: List<String>, pdu: ByteArray, sub: Int, thread: Long) {
        require(uuid.matches(id) && recipients.isNotEmpty() && recipients.all { smsDestination(it) == it })
        check(smsReady(context))
        val file = File(outgoing, "$id.pdu")
        file.writeBytes(pdu)
        val date = System.currentTimeMillis()
        try { write(id, JSONObject().put("address", recipients.joinToString(", ")).put("date", date).put("type", 4).put("sub", sub)) }
        catch (e: Exception) { file.delete(); throw e }
        val decoded = decodeConversationMms(pdu, outgoing = true)
        persistNative(outgoing, id, thread, true, null, recipients, decoded.parts, sub, date, id)
    }
    fun result(id: String, success: Boolean) {
        if (!uuid.matches(id) || !File(outgoing, "$id.json").exists()) return
        val info = metadata(id)
        if (info.optInt("type") == 4) {
            nativeId(outgoing, id)?.let { runCatching { NativeMms(context).result(it, success) } }
            write(id, info.put("type", if (success) 2 else 5))
        }
        refreshConversationMessages(context)
    }
    private fun link(dir: File, id: String) = File(dir, "$id.native")
    private fun nativeId(dir: File, id: String): Long? = runCatching { link(dir, id).readText().toLong() }.getOrNull()
    private fun persistNative(dir: File, id: String, thread: Long, sent: Boolean, sender: String?, recipients: List<String>, parts: List<MmsPart>, sub: Int, date: Long, transaction: String): Boolean {
        if (link(dir, id).exists()) return true
        val provider = NativeMms(context)
        val native = runCatching { provider.insert(thread, sent, sender, recipients, parts, sub, date, transaction) }.getOrElse { return false }
        return try {
            val marker = AtomicFile(link(dir, id))
            val stream = marker.startWrite()
            try { stream.write(native.toString().toByteArray()); marker.finishWrite(stream) }
            catch (e: Exception) { marker.failWrite(stream); throw e }
            true
        } catch (_: Exception) {
            runCatching { if (sent) provider.result(native, false); provider.delete(native) }
            false
        }
    }
    fun received(id: String, message: DecodedMms, sender: String, sub: Int, date: Long): Pair<Long, Boolean>? {
        require(sha.matches(id))
        val people = groupDestination(context, message, sender, sub) ?: return null
        val thread = Telephony.Threads.getOrCreateThreadId(context, people.toSet())
        // Keep the To/Cc recipients (including the receiving SIM) for native readers.
        val nativeTo = message.recipients.filterNotNull().ifEmpty { listOfNotNull(GroupIdentity(context).own(sub)) }
        val saved = persistNative(incoming, id, thread, false, sender, nativeTo, message.parts, sub, date, id)
        return thread to saved
    }
    private fun attachmentTypes(parts: List<MmsPart>) = parts.filter { it.mime != "text/plain" && !it.mime.contains("smil", true) }.map { it.mime }.toSet()
    private fun attachmentNames(parts: List<MmsPart>) = parts.filter { it.mime != "text/plain" && !it.mime.contains("smil", true) }.map { it.name }
    private fun preview(parts: List<MmsPart>): String = parts.filter { it.mime == "text/plain" }.joinToString("\n") { it.bytes.toString(Charsets.UTF_8) }.ifBlank { if (parts.any { it.mime.startsWith("image/") }) "Photo attachment" else "Multimedia message" }
    fun rows(): List<SmsRow> {
        if (!smsReady(context)) return emptyList()
        val result = mutableListOf<SmsRow>()
        for (file in receivedMmsFiles(context)) runCatching {
            val id = file.nameWithoutExtension
            if (!sha.matches(id)) return@runCatching
            if (link(incoming, id).exists()) return@runCatching
            val message = decodeConversationMms(file.readBytes())
            val sender = message.sender ?: runCatching { decodeMmsNotice(File(incoming, "$id.notice").readBytes()).sender }.getOrNull() ?: return@runCatching
            val sub = runCatching { File(incoming, "$id.sub").readText().toInt() }.getOrDefault(-1)
            val people = groupDestination(context, message, sender, sub) ?: return@runCatching
            val thread = Telephony.Threads.getOrCreateThreadId(context, people.toSet())
            result += SmsRow(-1, thread, people.joinToString(", "), preview(message.parts), file.lastModified(), 1, File(incoming, "$id.read").exists(), "in:$id", sender, attachmentTypes = attachmentTypes(message.parts), attachmentNames = attachmentNames(message.parts))
        }
        for (file in outgoing.listFiles().orEmpty().filter { it.extension == "json" }) runCatching {
            val id = file.nameWithoutExtension
            if (!uuid.matches(id)) return@runCatching
            if (link(outgoing, id).exists()) return@runCatching
            val info = metadata(id); val people = mmsRecipients(info.getString("address")) ?: return@runCatching
            val number = people.joinToString(", ")
            val parts = decodeConversationMms(File(outgoing, "$id.pdu").readBytes(), outgoing = true).parts
            result += SmsRow(-1, Telephony.Threads.getOrCreateThreadId(context, people.toSet()), number, preview(parts), info.getLong("date"), info.getInt("type"), true, "out:$id", attachmentTypes = attachmentTypes(parts), attachmentNames = attachmentNames(parts))
        }
        return result
    }
    fun parts(key: String): List<MmsPart> {
        check(smsReady(context))
        if (key.startsWith("mms:")) return NativeMms(context).parts(requireNotNull(key.removePrefix("mms:").toLongOrNull()))
        val id = key.substringAfter(':')
        val isOut = key.startsWith("out:")
        require(if (isOut) uuid.matches(id) else key.startsWith("in:") && sha.matches(id))
        val file = File(if (isOut) outgoing else incoming, "$id.pdu")
        require(file.length() in 1..(5L*1024*1024))
        return decodeConversationMms(file.readBytes(), outgoing = isOut).parts.filter { !it.mime.contains("smil", true) }
    }
    fun delete(key: String) {
        check(smsReady(context))
        val id = key.substringAfter(':')
        if (key.startsWith("mms:")) {
            val native = requireNotNull(id.toLongOrNull())
            NativeMms(context).delete(native)
            // Preserve the link/tombstone to prevent a duplicate push or external deletion
            // from resurrecting the private PDU. Remove its archived content as well.
            for (dir in listOf(incoming, outgoing)) {
                dir.listFiles().orEmpty().filter { it.extension == "native" && nativeId(dir, it.nameWithoutExtension) == native }.forEach { marker ->
                    val archiveId = marker.nameWithoutExtension
                    if (dir == incoming) File(dir, "$archiveId.deleted").writeText("1")
                    for (ext in listOf("pdu", "notice", "read", "sub", "json", "problem", "attempt")) {
                        val file = File(dir, "$archiveId.$ext")
                        check(!file.exists() || file.delete()) { "Native message removed, but an archived file could not be removed." }
                    }
                }
            }
            refreshConversationMessages(context)
            return
        }
        if (key.startsWith("out:") && uuid.matches(id)) {
            val info = metadata(id)
            check(info.optInt("type") !in listOf(4, 6)) { "Wait for the send result." }
            meta(id).delete()
            check(!File(outgoing, "$id.json").exists()) { "Could not remove MMS record." }
            check(!File(outgoing, "$id.pdu").exists() || File(outgoing, "$id.pdu").delete()) { "Could not remove MMS data." }
        } else {
            require(key.startsWith("in:") && sha.matches(id))
            File(incoming, "$id.deleted").writeText("1")
            for (extension in listOf("pdu", "notice", "read", "sub", "problem", "attempt")) {
                val file = File(incoming, "$id.$extension")
                check(!file.exists() || file.delete()) { "Could not remove MMS data." }
            }
        }
        refreshConversationMessages(context)
    }
    fun markUnread(key: String) {
        check(smsReady(context))
        if (key.startsWith("mms:")) { NativeMms(context).markUnread(requireNotNull(key.removePrefix("mms:").toLongOrNull())); return }
        val id = key.removePrefix("in:")
        require(key.startsWith("in:") && sha.matches(id))
        val marker = File(incoming, "$id.read")
        check(!marker.exists() || marker.delete()) { "Could not mark unread." }
    }
    fun markRead(thread: Long) {
        runCatching { NativeMms(context).markRead(thread) }
        var changed = false
        rows().filter { it.threadId == thread && it.incoming && !it.read }.forEach { row ->
            val id = row.mediaKey?.removePrefix("in:") ?: return@forEach
            if (sha.matches(id)) { File(incoming, "$id.read").writeText("1"); changed = true }
        }
        if (changed) refreshConversationMessages(context)
    }
}
internal fun refreshConversationMessages(context: Context) {
    runCatching { context.contentResolver.notifyChange(Telephony.Sms.CONTENT_URI, null) }
}
