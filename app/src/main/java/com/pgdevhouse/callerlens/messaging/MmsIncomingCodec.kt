package com.pgdevhouse.callerlens.messaging

/** Bounded WSP reader for a common MMS notification and multipart retrieve PDU.
 * Unknown or malformed encodings fail closed; the original PDU is retained for diagnosis.
 */
internal class MmsReader(private val data: ByteArray) {
    var pos = 0; private set
    val remaining get() = data.size - pos
    fun peek(): Int { require(remaining > 0); return data[pos].toInt() and 255 }
    fun byte(): Int = peek().also { pos++ }
    fun take(n: Int): ByteArray { require(n in 0..remaining); return data.copyOfRange(pos, pos+n).also { pos += n } }
    fun uint(): Int { var value = 0L; repeat(5) { val b = byte(); value = (value shl 7) or (b and 127).toLong(); require(value <= Int.MAX_VALUE); if (b and 128 == 0) return value.toInt() }; error("Invalid uintvar") }
    fun length(): Int { val n = byte(); require(n <= 31); return if (n == 31) uint() else n }
    fun text(): String { if (peek() == 127) byte(); val start = pos; while (peek() != 0) byte(); return data.copyOfRange(start, pos).toString(Charsets.UTF_8).also { byte() } }
    fun skipValue() { when (peek()) { in 0..31 -> take(length()); in 128..255 -> byte(); else -> text() } }
    // Do not recursively parse nested value-lengths from carrier-controlled input.
    private fun typeToken(): String {
        require(peek() > 31)
        if (peek() < 128) return text().substringBefore(';').trim().lowercase()
        return when (byte() and 127) {
            0x03 -> "text/plain"; 0x1e -> "image/jpeg"; 0x1d -> "image/gif"; 0x20 -> "image/png"
            0x33 -> "application/vnd.wap.multipart.related"; 0x23 -> "application/vnd.wap.multipart.mixed"
            0x0c -> "multipart/mixed"; 0x1c -> "image/*"; 0x3e -> "application/vnd.wap.mms-message"
            else -> "application/octet-stream"
        }
    }
    fun contentType(): ContentType {
        if (peek() > 31) return ContentType(typeToken())
        val field = MmsReader(take(length()))
        val mime = field.typeToken()
        var charset = 106
        // The name and charset parameters can appear in either order. Stop at an
        // unknown parameter since it could use a different WSP value encoding.
        while (field.remaining > 1) {
            when (field.byte()) {
                0x85, 0x86, 0x97, 0x98 -> field.text()
                0x81 -> charset = when (field.peek()) {
                    in 128..255 -> field.byte() and 127
                    in 1..4 -> field.take(field.byte()).fold(0) { acc, x -> (acc shl 8) or (x.toInt() and 255) }
                    in 32..127 -> when (field.text().lowercase()) {
                        "iso-8859-1" -> 4
                        "utf-16" -> 1015
                        else -> 106
                    }
                    else -> break
                }
                else -> break
            }
        }
        return ContentType(mime, charset)
    }
    fun mediaType() = contentType().mime
}

internal data class ContentType(val mime: String, val charset: Int = 106) {
    fun part(index: Int, raw: ByteArray): MmsPart {
        val body = if (mime != "text/plain") raw else {
            val source = when (charset) {
                4 -> Charsets.ISO_8859_1
                1000, 1013 -> Charsets.UTF_16BE
                1014 -> Charsets.UTF_16LE
                1015 -> Charsets.UTF_16
                else -> Charsets.UTF_8
            }
            if (source == Charsets.UTF_8) raw else raw.toString(source).toByteArray(Charsets.UTF_8)
        }
        return MmsPart(if (mime == "image/jpg") "image/jpeg" else mime, "part-${index + 1}", body)
    }
}
// MMS From is a length-delimited address-present token + encoded string.
private fun MmsReader.encodedAddress(): String {
    if (peek() > 31) return text()
    val value = MmsReader(take(length()))
    if (value.remaining == 0) return ""
    // Charset is an integer-value (short or long integer); phone addresses are ASCII.
    if (value.peek() >= 128) value.byte() else value.take(value.byte())
    return if (value.remaining > 0) value.text() else ""
}
private fun MmsReader.fromAddress(): String? {
    val field = MmsReader(take(length()))
    return runCatching {
        if (field.byte() != 0x80 || field.remaining == 0) null
        else mmsPhoneAddress(field.encodedAddress())
    }.getOrNull()
}
internal fun mmsPhoneAddress(value: String): String? {
    val marker = value.indexOf("/TYPE=", ignoreCase = true)
    if (marker >= 0 && !value.substring(marker + 6).equals("PLMN", ignoreCase = true)) return null
    val number = (if (marker >= 0) value.substring(0, marker) else value).trim()
    return smsDestination(number)
}
internal data class IncomingNotice(val transaction: String, val location: String, val sender: String? = null)
internal fun decodeMmsNotice(bytes: ByteArray): IncomingNotice {
    require(bytes.size in 1..65536)
    val r = MmsReader(bytes); var type = -1; var transaction = ""; var location = ""; var sender: String? = null
    while (r.remaining > 0) {
        if (r.peek() in 32..126) { r.text(); r.skipValue(); continue }
        when (r.byte()) {
            0x8c -> type = r.byte()
            0x98 -> transaction = r.text()
            0x83 -> location = r.text()
            0x89 -> sender = r.fromAddress()
            else -> r.skipValue()
        }
    }
    require(type == 0x82 && transaction.isNotBlank() && transaction.length <= 512)
    require(location.length <= 4096 && (location.startsWith("http://", true) || location.startsWith("https://", true)))
    return IncomingNotice(transaction, location, sender)
}
internal data class DecodedMms(val sender: String?, val parts: List<MmsPart>, val group: Boolean, val recipients: List<String?> = emptyList())
internal fun decodeRetrievedMms(bytes: ByteArray): List<MmsPart> = decodeConversationMms(bytes).parts
internal fun decodeConversationMms(bytes: ByteArray, outgoing: Boolean = false): DecodedMms {
    require(bytes.size in 1..(5*1024*1024))
    val r = MmsReader(bytes); var type = -1; var content: ContentType? = null; var sender: String? = null; val recipients = mutableListOf<String?>()
    while (r.remaining > 0) {
        if (r.peek() in 32..126) { r.text(); r.skipValue(); continue }
        when (r.byte()) {
            0x8c -> type = r.byte()
            0x89 -> sender = r.fromAddress()
            0x97, 0x82 -> recipients.add(mmsPhoneAddress(r.encodedAddress()))
            0x81 -> { r.skipValue(); recipients.add(null) } // Bcc: cannot safely infer a reply-all set.
            0x84 -> { content = r.contentType(); break }
            else -> r.skipValue()
        }
    }
    require(type == (if (outgoing) 0x80 else 0x84)) { "Unsupported retrieve PDU" }
    val top = requireNotNull(content)
    if (!outgoing && (top.mime == "text/plain" || mmsMediaAllowed(top.mime))) {
        require(r.remaining > 0)
        return DecodedMms(sender, listOf(top.part(0, r.take(r.remaining))), recipients.size > 1, recipients)
    }
    require(top.mime in setOf("application/vnd.wap.multipart.related", "application/vnd.wap.multipart.mixed", "multipart/mixed", "multipart/related"))
    val count = r.uint(); require(count in 1..40)
    val parts = List(count) { i ->
        val headerLen = r.uint(); val bodyLen = r.uint(); require(headerLen in 1..65536 && bodyLen <= r.remaining-headerLen)
        val headers = MmsReader(r.take(headerLen))
        headers.contentType().part(i, r.take(bodyLen))
    }.also { require(r.remaining == 0) }
    return DecodedMms(sender, parts, recipients.size > 1, recipients)
}

/** Some carriers supply the URL prefix and transaction ID separately. */
internal fun IncomingNotice.downloadLocation(appendId: Boolean): String {
    val url = if (appendId && location.endsWith("=")) {
        require(transaction.matches(Regex("[A-Za-z0-9._~+%=-]{1,512}")))
        location + transaction
    } else location
    val parsed = java.net.URI(url)
    require(parsed.scheme.lowercase() in setOf("https", "http") && !parsed.host.isNullOrBlank() &&
        parsed.rawUserInfo == null && parsed.rawFragment == null)
    return url
}
