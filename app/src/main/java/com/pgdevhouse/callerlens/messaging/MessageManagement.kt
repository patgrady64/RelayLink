package com.pgdevhouse.callerlens.messaging

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.content.FileProvider
import java.io.File
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Drafts are local only; neither cloud backup nor the SMS provider is used. */
internal class MessageDrafts(context: Context) {
    private val prefs = context.getSharedPreferences("caller_lens_message_drafts", Context.MODE_PRIVATE)
    fun get(thread: Long): String = if (thread > 0) prefs.getString("thread:$thread", "").orEmpty() else ""
    fun put(thread: Long, text: String) {
        if (thread <= 0) return
        prefs.edit().apply { if (text.isBlank()) remove("thread:$thread") else putString("thread:$thread", text) }.apply()
    }
}
private fun attachmentName(part: MmsPart): String {
    val extension = when (part.mime) {
        "image/jpeg" -> "jpg"; "image/png" -> "png"; "image/gif" -> "gif"
        "video/mp4" -> "mp4"; "video/3gpp" -> "3gp"; else -> error("Unsupported attachment format")
    }
    return "DialSpace-${UUID.randomUUID()}.$extension"
}
/** App-local conversation preferences; no message content or external sync. */
internal class ConversationPreferences(context: Context) {
    private val prefs = context.getSharedPreferences("caller_lens_conversations", Context.MODE_PRIVATE)
    fun all(): Map<Long, ConversationSettings> = prefs.all.mapNotNull { (key, value) ->
        val thread = key.removePrefix("thread:").toLongOrNull()
        if (thread == null || thread <= 0 || !key.startsWith("thread:") || value !is Int) null
        else thread to ConversationSettings.fromFlags(value)
    }.toMap()
    fun get(thread: Long) = ConversationSettings.fromFlags(prefs.getInt("thread:$thread", 0))
    fun update(threads: Set<Long>, change: (ConversationSettings) -> ConversationSettings) {
        prefs.edit().apply {
            threads.filter { it > 0 }.forEach { thread ->
                val flags = change(get(thread)).flags()
                if (flags == 0) remove("thread:$thread") else putInt("thread:$thread", flags)
            }
        }.apply()
    }
    fun clear(thread: Long) { if (thread > 0) prefs.edit().remove("thread:$thread").apply() }
}
internal data class PendingAttachmentSave(val id: String, val mime: String, val filename: String)
private val exportId = Regex("[a-f0-9-]{36}")
private fun exportDirectory(context: Context) = File(context.cacheDir, "message-exports").apply { mkdirs() }
private fun stagedExport(context: Context, id: String): File {
    require(exportId.matches(id))
    return File(exportDirectory(context), "$id.data")
}
internal suspend fun prepareAttachmentSave(context: Context, part: MmsPart): PendingAttachmentSave = withContext(Dispatchers.IO) {
    check(smsReady(context)); require(mmsMediaAllowed(part.mime))
    require(part.bytes.size in 1..(5 * 1024 * 1024))
    exportDirectory(context).listFiles()?.filter { System.currentTimeMillis() - it.lastModified() > 24*60*60*1000L }?.forEach { it.delete() }
    val id = UUID.randomUUID().toString()
    val file = stagedExport(context, id)
    try { file.writeBytes(part.bytes) }
    catch (e: Exception) { file.delete(); throw e }
    PendingAttachmentSave(id, part.mime, attachmentName(part))
}
internal fun attachmentSaveIntent(save: PendingAttachmentSave) = Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
    addCategory(Intent.CATEGORY_OPENABLE)
    type = save.mime
    putExtra(Intent.EXTRA_TITLE, save.filename)
}
internal suspend fun saveMessageAttachment(context: Context, export: String, uri: Uri) = withContext(Dispatchers.IO) {
    check(smsReady(context)); require(uri.scheme == "content")
    val file = stagedExport(context, export)
    check(file.length() in 1..(5L*1024*1024)) { "Photo no longer available. Open it and try again." }
    // Only the user-selected document is written. Never delete another provider's
    // document on failure; report the error instead.
    context.contentResolver.openOutputStream(uri, "w")?.use { out -> file.inputStream().use { it.copyTo(out) } }
        ?: error("The selected location could not be written.")
}
internal fun discardAttachmentSave(context: Context, export: String) {
    if (exportId.matches(export)) stagedExport(context, export).delete()
}
internal suspend fun shareMessageAttachment(context: Context, part: MmsPart) {
    val intent = withContext(Dispatchers.IO) {
        check(smsReady(context)); require(mmsMediaAllowed(part.mime))
        val dir = File(context.cacheDir, "mms-test/share").apply { mkdirs() }
        dir.listFiles()?.filter { System.currentTimeMillis() - it.lastModified() > 24*60*60*1000L }?.forEach { it.delete() }
        val file = File(dir, attachmentName(part)).apply { writeBytes(part.bytes) }
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.mmsfiles", file)
        Intent(Intent.ACTION_SEND).apply {
            type = part.mime; putExtra(Intent.EXTRA_STREAM, uri)
            clipData = ClipData.newRawUri("Attachment", uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    }
    context.startActivity(Intent.createChooser(intent, "Share attachment"))
}
