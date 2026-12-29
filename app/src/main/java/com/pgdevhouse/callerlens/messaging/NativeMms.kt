package com.pgdevhouse.callerlens.messaging

import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import android.net.Uri
import android.provider.Telephony
import android.telephony.PhoneNumberUtils
import android.telephony.SubscriptionManager
import android.telephony.TelephonyManager

private const val FROM = 137
private const val TO = 151
private const val CC = 130
private const val BCC = 129
private const val MAX_RETRIEVED = 5 * 1024 * 1024

internal fun defaultMmsSubscription() = SubscriptionManager.getDefaultSmsSubscriptionId()
internal fun groupKey(context: Context, number: String, sub: Int): String {
    val tel = context.getSystemService(TelephonyManager::class.java)
    val country = runCatching { tel.createForSubscriptionId(sub).simCountryIso }.getOrDefault("")
    return runCatching { PhoneNumberUtils.formatNumberToE164(number, country.uppercase()) }.getOrNull() ?: number
}
internal class GroupIdentity(private val context: Context) {
    private val prefs = context.getSharedPreferences("caller_lens_mms_identity", Context.MODE_PRIVATE)
    fun configured(sub: Int): String = prefs.getString("sim:$sub", "").orEmpty()
    fun set(sub: Int, value: String) {
        require(SubscriptionManager.isValidSubscriptionId(sub)) { "Select your SMS SIM first." }
        val number = if (value.isBlank()) "" else requireNotNull(smsDestination(value)) { "Enter your cellular phone number." }
        prefs.edit().apply { if (number.isEmpty()) remove("sim:$sub") else putString("sim:$sub", number) }.apply()
    }
    @Suppress("DEPRECATION")
    fun own(sub: Int): String? {
        if (!SubscriptionManager.isValidSubscriptionId(sub)) return null
        return smsDestination(configured(sub)) ?: runCatching {
            context.getSystemService(TelephonyManager::class.java).createForSubscriptionId(sub).line1Number?.let(::smsDestination)
        }.getOrNull()
    }
}
internal fun groupDestination(context: Context, message: DecodedMms, sender: String?, sub: Int): List<String>? {
    return incomingParticipants(sender, message.recipients, GroupIdentity(context).own(sub)) { groupKey(context, it, sub) }
}

/** Native MMS storage for supported, decoded MMS. The original carrier PDU is separately
 * retained by ConversationMms until explicit deletion. Provider failure rolls back
 * the incomplete row and leaves the private record available. */
internal class NativeMms(private val context: Context) {
    private val resolver get() = context.contentResolver
    private val base get() = Telephony.Mms.CONTENT_URI
    private fun row(id: Long) = ContentUris.withAppendedId(base, id)
    private fun child(id: Long, table: String) = row(id).buildUpon().appendPath(table).build()
    private fun partUri(id: Long) = Uri.parse("content://mms/part/$id")
    private fun ensure() = check(smsReady(context)) { "SMS role unavailable" }
    fun insert(thread: Long, outgoing: Boolean, sender: String?, recipients: List<String>, parts: List<MmsPart>, sub: Int, date: Long, transaction: String): Long {
        ensure()
        // The limited WSP decoder does not preserve SMIL references; save decoded
        // content as mixed parts instead of inserting broken slide references.
        val contentParts = parts.filterNot { it.mime.contains("smil", true) }
        require(thread > 0 && (!outgoing || recipients.isNotEmpty()) && contentParts.isNotEmpty())
        val uri = resolver.insert(if (outgoing) Telephony.Mms.Outbox.CONTENT_URI else Telephony.Mms.Inbox.CONTENT_URI, ContentValues().apply {
            put("thread_id", thread); put("msg_box", if (outgoing) 4 else 1); put("m_type", if (outgoing) 128 else 132)
            put("v", 18); put("ct_t", "application/vnd.wap.multipart.mixed"); put("tr_id", transaction)
            put("date", date / 1000L); put("read", if (outgoing) 1 else 0); put("seen", if (outgoing) 1 else 0)
            if (SubscriptionManager.isValidSubscriptionId(sub)) put("sub_id", sub)
            put("m_size", contentParts.sumOf { it.bytes.size.toLong() }); put("text_only", if (contentParts.all { it.mime == "text/plain" }) 1 else 0)
        }) ?: error("MMS provider refused message")
        val id = ContentUris.parseId(uri)
        try {
            fun address(type: Int, value: String) {
                check(resolver.insert(child(id, "addr"), ContentValues().apply {
                    put("address", value); put("type", type); put("charset", 106)
                }) != null) { "MMS address could not be stored" }
            }
            address(FROM, if (outgoing) GroupIdentity(context).own(sub) ?: "insert-address-token" else requireNotNull(sender))
            recipients.distinct().forEach { address(TO, it) }
            contentParts.forEachIndexed { index, part ->
                // Use safe synthetic names for provider paths; never accept carrier filenames as paths.
                val extension = when (part.mime) {
                    "text/plain" -> "txt"; "image/jpeg" -> "jpg"; "image/png" -> "png"; "image/gif" -> "gif"
                    "video/mp4" -> "mp4"; "video/3gpp" -> "3gp"; else -> "bin"
                }
                val partName = "part-${index + 1}.$extension"
                val text = part.mime == "text/plain" || part.mime.contains("smil", true)
                val partUri = resolver.insert(child(id, "part"), ContentValues().apply {
                    put("mid", id); put("seq", index); put("ct", part.mime); put("name", partName); put("cl", partName)
                    if (text) { put("chset", 106); put("text", part.bytes.toString(Charsets.UTF_8)) }
                }) ?: error("MMS part could not be stored")
                if (!text) resolver.openOutputStream(partUri)?.use { it.write(part.bytes) } ?: error("MMS part could not be written")
            }
            return id
        } catch (e: Exception) {
            runCatching { resolver.delete(row(id), null, null) }
            throw e
        }
    }
    fun result(id: Long, success: Boolean) {
        ensure()
        check(resolver.update(row(id), ContentValues().apply { put("msg_box", if (success) 2 else 5) }, "msg_box=4", null) > 0)
    }
    private data class Address(val type: Int, val number: String?)
    private fun addresses(id: Long): List<Address> {
        val result = mutableListOf<Address>()
        resolver.query(child(id, "addr"), arrayOf("type", "address"), null, null, null)?.use { c ->
            while (c.moveToNext()) result += Address(c.getInt(0), c.getString(1)?.let(::mmsPhoneAddress))
        } ?: error("MMS addresses unavailable")
        return result
    }
    private data class PartRef(val id: Long, val mime: String, val name: String, val text: String?)
    private fun references(id: Long): List<PartRef> {
        val result = mutableListOf<PartRef>()
        resolver.query(child(id, "part"), arrayOf("_id", "ct", "name", "text"), null, null, "seq ASC, _id ASC")?.use { c ->
            while (c.moveToNext()) result += PartRef(c.getLong(0), c.getString(1).orEmpty().substringBefore(';').trim().lowercase(), c.getString(2) ?: "attachment", c.getString(3))
        } ?: error("MMS parts unavailable")
        return result.filterNot { it.mime.contains("smil", true) }
    }
    fun parts(id: Long): List<MmsPart> {
        ensure()
        var remaining = MAX_RETRIEVED
        return references(id).map { part ->
            val bytes = if (part.text != null && part.mime == "text/plain") part.text.toByteArray(Charsets.UTF_8)
            else resolver.openInputStream(partUri(part.id))?.use { input ->
                val out = java.io.ByteArrayOutputStream()
                val buffer = ByteArray(8192)
                while (true) {
                    val n = input.read(buffer); if (n < 0) break
                    require(out.size() + n <= remaining) { "Attachment exceeds preview limit" }
                    out.write(buffer, 0, n)
                }
                out.toByteArray()
            } ?: error("Attachment unavailable")
            remaining -= bytes.size; require(remaining >= 0)
            MmsPart(part.mime, part.name, bytes)
        }
    }
    private data class Envelope(val id: Long, val thread: Long, val box: Int, val date: Long, val read: Boolean, val sub: Int)

    // Query metadata only. Pictures are opened separately when scrolled into view.
    // If a provider restricts the shared part URI, fall back to the per-message URI.
    private fun partsByMessage(messages: List<Envelope>): Map<Long, List<PartRef>> {
        if (messages.size < 2) return emptyMap()
        val ids = messages.map { it.id }.toSet()
        val placeholders = ids.joinToString(",") { "?" }
        val result = mutableMapOf<Long, MutableList<PartRef>>()
        val cols = arrayOf("_id", "ct", "name", "text", "mid")
        resolver.query(Uri.parse("content://mms/part"), cols, "mid IN ($placeholders)",
            ids.map { it.toString() }.toTypedArray(), "mid ASC, seq ASC, _id ASC")?.use { c ->
            while (c.moveToNext()) {
                val mid = c.getLong(4)
                require(mid in ids)
                val mime = c.getString(1).orEmpty().substringBefore(';').trim().lowercase()
                if (!mime.contains("smil", true)) result.getOrPut(mid) { mutableListOf() }
                    .add(PartRef(c.getLong(0), mime, c.getString(2) ?: "attachment", c.getString(3)))
            }
        }
        return result
    }
    suspend fun rows(onlyThread: Long? = null): List<SmsRow> {
        ensure()
        val result = mutableListOf<SmsRow>()
        val cols = arrayOf("_id", "thread_id", "msg_box", "date", "read", "sub_id")
        val projectionFilter = "m_type IN (128,132) AND msg_box IN (1,2,4,5,6)" + if (onlyThread == null) "" else " AND thread_id=?"
        val identity = GroupIdentity(context)
        val ownBySim = mutableMapOf<Int, String?>()
        val keys = mutableMapOf<Pair<Int, String>, String>()
        val envelopes = mutableListOf<Envelope>()
        resolver.query(base, cols, projectionFilter, onlyThread?.let { arrayOf(it.toString()) }, "date DESC, _id DESC")?.use { c ->
            while (c.moveToNext()) {
                currentCoroutineContext().ensureActive()
                envelopes.add(Envelope(c.getLong(0), c.getLong(1), c.getInt(2), c.getLong(3) * 1000L, c.getInt(4) != 0, c.getInt(5)))
            }
        } ?: error("MMS provider unavailable")
        var batchSupported = true
        for (batch in envelopes.chunked(100)) {
            currentCoroutineContext().ensureActive()
            val byMessage = if (batchSupported) runCatching { partsByMessage(batch) }
                .getOrElse { batchSupported = false; emptyMap() } else emptyMap()
            for ((id, thread, box, date, read, sub) in batch) {
                currentCoroutineContext().ensureActive()
                // A single malformed provider row must not hide the rest of the inbox.
                val addr = runCatching { addresses(id) }.getOrDefault(emptyList())
                val sender = addr.firstOrNull { it.type == FROM }?.number
                val to = addr.filter { it.type in listOf(TO, CC, BCC) }.map { if (box == 1 && it.type == BCC) null else it.number }
                if (box == 1 && !ownBySim.containsKey(sub)) ownBySim[sub] = identity.own(sub)
                fun key(number: String) = keys.getOrPut(sub to number) { groupKey(context, number, sub) }
                val participants = if (box == 1) incomingParticipants(sender, to, ownBySim[sub], ::key)
                else to.takeIf { it.isNotEmpty() && it.all { n -> n != null } && it.size <= 10 }?.filterNotNull()?.distinctBy(::key)
                val destination = participants.orEmpty().joinToString(", ")
                val refs = byMessage[id] ?: runCatching { references(id) }.getOrDefault(emptyList())
                val caption = refs.filter { it.mime == "text/plain" }.joinToString("\n") { it.text.orEmpty() }
                val media = refs.filter { it.mime != "text/plain" }
                val body = caption.ifBlank { multimediaPreview("", media.any { it.mime.startsWith("image/") }, media.any { it.mime.startsWith("video/") }) }
                val unresolvedGroupHint = participants == null && (to.size > 1 || addr.any { it.type == CC || it.type == BCC })
                result += SmsRow(id, thread, destination, body, date, box, read, "mms:$id", sender.orEmpty(),
                    attachmentTypes = media.map { it.mime }.toSet(), attachmentNames = media.map { it.name },
                    unresolvedGroupHint = unresolvedGroupHint)
            }
        }
        return result
    }
    fun markRead(thread: Long) {
        ensure()
        resolver.update(base, ContentValues().apply { put("read", 1); put("seen", 1) }, "thread_id=? AND msg_box=1 AND (read=0 OR seen=0)", arrayOf(thread.toString()))
    }
    fun markUnread(id: Long) {
        ensure()
        resolver.update(row(id), ContentValues().apply { put("read", 0) }, "msg_box=1", null)
    }
    fun delete(id: Long) {
        ensure()
        check(resolver.delete(row(id), "msg_box NOT IN (4,6)", null) > 0) { "Could not delete native MMS." }
    }
}
