package com.pgdevhouse.callerlens.messaging

import java.io.ByteArrayOutputStream

internal const val MMS_MAX_BYTES = 280_000
internal data class MmsPart(val mime: String, val name: String, val bytes: ByteArray)
internal fun mmsRecipients(input: String): List<String>? {
    val parts = input.split(',', ';').map { smsDestination(it) ?: return null }.distinct()
    return parts.takeIf { it.isNotEmpty() && it.size <= 10 }
}
internal fun mmsMediaAllowed(mime: String) = mime in setOf("image/jpeg", "image/png", "image/gif", "video/mp4", "video/3gpp")

// WSP uintvar and text-string encodings, used by MMS 1.2 M-Send.req.
internal fun uintvar(value: Int): ByteArray {
    require(value >= 0)
    var n = value
    val chunks = mutableListOf(n and 127)
    while (n ushr 7 != 0) { n = n ushr 7; chunks.add(n and 127) }
    return chunks.reversed().mapIndexed { i, b -> (b or if (i < chunks.lastIndex) 128 else 0).toByte() }.toByteArray()
}
private fun ByteArrayOutputStream.octet(n: Int) { write(n) }
private fun ByteArrayOutputStream.raw(b: ByteArray) { write(b, 0, b.size) }
private fun ByteArrayOutputStream.text(s: String) {
    val bytes = s.toByteArray(Charsets.UTF_8)
    require(bytes.none { it == 0.toByte() })
    if (bytes.isNotEmpty() && bytes[0].toInt() and 0x80 != 0) octet(0x7f)
    raw(bytes); octet(0)
}
private fun ByteArrayOutputStream.length(n: Int) { if (n <= 30) octet(n) else { octet(31); raw(uintvar(n)) } }
internal fun encodeMms(recipients: List<String>, body: String, media: List<MmsPart>, transaction: String): ByteArray {
    require(recipients.isNotEmpty() && recipients.size <= 10 && recipients.all { smsDestination(it) == it })
    require(transaction.matches(Regex("[A-Za-z0-9-]{1,80}")))
    require(media.size <= 4 && media.all { mmsMediaAllowed(it.mime) && it.bytes.isNotEmpty() && it.name.matches(Regex("[A-Za-z0-9_.-]{1,80}")) })
    require(body.isNotBlank() || media.isNotEmpty())
    require(media.sumOf { it.bytes.size.toLong() } + body.toByteArray().size <= MMS_MAX_BYTES)
    val parts = (if (body.isNotBlank()) listOf(MmsPart("text/plain", "text.txt", body.toByteArray(Charsets.UTF_8))) else emptyList()) + media.mapIndexed { index, part ->
        val extension = when (part.mime) { "image/jpeg" -> "jpg"; "video/3gpp" -> "3gp"; else -> part.mime.substringAfter('/') }
        part.copy(name = "attachment-${index+1}.$extension")
    }
    val out = ByteArrayOutputStream()
    out.octet(0x8c); out.octet(0x80) // message-type: m-send-req
    out.octet(0x98); out.text(transaction)
    out.octet(0x8d); out.octet(0x92) // version 1.2
    out.octet(0x89); out.octet(1); out.octet(0x81) // From: insert-address-token
    recipients.forEach { out.octet(0x97); out.text("$it/TYPE=PLMN") }
    out.octet(0x8a); out.octet(0x80) // personal message class
    out.octet(0x84); out.text("application/vnd.wap.multipart.mixed")
    out.raw(uintvar(parts.size))
    parts.forEach { p ->
        val type = ByteArrayOutputStream().apply {
            text(p.mime); octet(0x85); text(p.name) // name parameter
            if (p.mime == "text/plain") { octet(0x81); octet(0xea) } // UTF-8 charset 106
        }.toByteArray()
        val headers = ByteArrayOutputStream().apply { length(type.size); raw(type); octet(0x8e); text(p.name) }.toByteArray()
        out.raw(uintvar(headers.size)); out.raw(uintvar(p.bytes.size)); out.raw(headers); out.raw(p.bytes)
    }
    return out.toByteArray().also { require(it.size <= MMS_MAX_BYTES) { "MMS is too large after encoding." } }
}
