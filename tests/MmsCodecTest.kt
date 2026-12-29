package com.pgdevhouse.callerlens.messaging

private fun ByteArray.hex() = joinToString(" ") { "%02x".format(it.toInt() and 255) }
private class Reader(private val data: ByteArray) {
    private var i = 0
    fun byte() = data[i++].toInt() and 255
    fun text(): String { val start = i; while (data[i] != 0.toByte()) i++; return data.copyOfRange(start, i++).toString(Charsets.UTF_8) }
    fun variable(): Int { var n = 0; do { val b = byte(); n = n * 128 + (b and 127); if (b < 128) return n } while (true) }
    fun bytes(n: Int) = data.copyOfRange(i, i+n).also { i += n }
    fun end() = i == data.size
}
fun main() {
    var count = 0
    fun test(label: String, ok: Boolean) { check(ok) { label }; count++; println("PASS: $label") }
    test("uintvar zero", uintvar(0).hex() == "00")
    test("uintvar 127", uintvar(127).hex() == "7f")
    test("uintvar 128", uintvar(128).hex() == "81 00")
    test("uintvar 16384", uintvar(16384).hex() == "81 80 00")
    test("Formatted group destinations", mmsRecipients("+1 (410) 555-0100;4105550101") == listOf("+14105550100", "4105550101"))
    test("Duplicate destinations removed", mmsRecipients("5550100,5550100") == listOf("5550100"))
    test("Invalid group rejected", mmsRecipients("5550100,https://bad") == null && mmsRecipients("5550100,") == null)
    test("Recipient count limited", mmsRecipients((1..11).joinToString(",")) == null)
    test("Unsupported file types blocked", !mmsMediaAllowed("text/html") && mmsMediaAllowed("image/png") && mmsMediaAllowed("video/mp4"))
    val media = MmsPart("image/png", "photo.png", byteArrayOf(1,2,3,4))
    val pdu = encodeMms(listOf("5550100", "5550101"), "Hello 👋", listOf(media), "test-001")
    val r = Reader(pdu)
    test("M-Send.req headers", r.byte() == 0x8c && r.byte() == 0x80 && r.byte() == 0x98 && r.text() == "test-001" && r.byte() == 0x8d && r.byte() == 0x92 && r.byte() == 0x89 && r.byte() == 1 && r.byte() == 0x81)
    test("Both group To headers serialized", r.byte() == 0x97 && r.text() == "5550100/TYPE=PLMN" && r.byte() == 0x97 && r.text() == "5550101/TYPE=PLMN")
    test("Multipart content type and count", r.byte() == 0x8a && r.byte() == 0x80 && r.byte() == 0x84 && r.text() == "application/vnd.wap.multipart.mixed" && r.variable() == 2)
    val h1 = r.variable(); val d1 = r.variable(); val headers1 = r.bytes(h1); val text = r.bytes(d1)
    test("UTF-8 text part intact", text.toString(Charsets.UTF_8) == "Hello 👋" && headers1.toString(Charsets.ISO_8859_1).contains("text/plain"))
    val h2 = r.variable(); val d2 = r.variable(); val headers2 = r.bytes(h2); val image = r.bytes(d2)
    test("Attachment payload intact", image.contentEquals(media.bytes) && headers2.toString(Charsets.ISO_8859_1).contains("image/png") && r.end())
    test("Attachment-only message", encodeMms(listOf("5550100"), "", listOf(media), "test").isNotEmpty())
    test("Text-only group message", encodeMms(listOf("5550100", "5550101"), "hi", emptyList(), "test").isNotEmpty())
    test("Empty message rejected", runCatching { encodeMms(listOf("5550100"), "", emptyList(), "test") }.isFailure)
    test("Over-limit attachment rejected", runCatching { encodeMms(listOf("5550100"), "", listOf(media.copy(bytes=ByteArray(MMS_MAX_BYTES+1))), "test") }.isFailure)
    test("Header overhead counted", runCatching { encodeMms(listOf("5550100"), "", listOf(media.copy(bytes=ByteArray(MMS_MAX_BYTES))), "test") }.isFailure)
    test("Unsupported MIME rejected by encoder", runCatching { encodeMms(listOf("5550100"), "", listOf(media.copy(mime="text/html")), "test") }.isFailure)
    test("Malformed transaction rejected", runCatching { encodeMms(listOf("5550100"), "hi", emptyList(), "bad\u0000id") }.isFailure)
    println("$count MMS codec checks passed (not carrier interoperability tests)")
}
