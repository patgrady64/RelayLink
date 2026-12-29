package com.pgdevhouse.callerlens.messaging

fun main() {
    fun b(vararg bytes: Int) = bytes.map(Int::toByte).toByteArray()
    fun decode(x: String) = java.net.URLDecoder.decode(x.replace("+", "%2B"), "UTF-8")
    val link = composeLink("+14105550100?body=Meet%20at%205%3F%20A%26B", null, ::decode)
    check(link == ComposeLink("+14105550100", "Meet at 5? A&B"))
    check(composeLink("//%2B14105550100;5550101?body=ignore", "From share", ::decode) == ComposeLink("+14105550100;5550101","From share"))
    check(composeLink("", null, ::decode) == ComposeLink("", ""))
    val notice = IncomingNotice("v123", "https://carrier.invalid/mms?id=")
    check(notice.downloadLocation(true) == notice.location + "v123")
    check(notice.downloadLocation(false) == notice.location)
    check(notice.copy(location = notice.location + "full").downloadLocation(true).endsWith("full"))
    for (bad in listOf("file:///tmp/a","https://user@example.invalid/m","http://","https://x.invalid/#frag")) {
        check(runCatching { notice.copy(location = bad).downloadLocation(false) }.isFailure)
    }
    val retrieve = b(0x8c,0x84,0x84)
    check(decodeRetrievedMms(retrieve + b(0x9e,1,2,3)).single().mime == "image/jpeg")
    val latin = retrieve + b(3,0x83,0x81,0x84,0x43,0x61,0x66,0xe9)
    check(decodeRetrievedMms(latin).single().bytes.decodeToString() == "Café")
    val utf16 = retrieve + b(0xa3,1,6,4,5,0x83,0x81,2,3,0xf5,0,65,0,66)
    check(decodeRetrievedMms(utf16).single().bytes.decodeToString() == "AB")
    check(runCatching { decodeRetrievedMms(retrieve + b(3,2,1,0x83,65)) }.isFailure)
    check(runCatching { decodeRetrievedMms(retrieve + b(0x83)) }.isFailure)
    val ext = b(0x8c,0x84) + "X-Carrier".toByteArray() + b(0,0x80,0x84,0x83,65)
    check(decodeRetrievedMms(ext).single().bytes.decodeToString() == "A")
    println("Compose links, carrier URLs, bounded content types and text encodings passed")
}
