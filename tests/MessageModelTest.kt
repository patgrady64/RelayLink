package com.pgdevhouse.callerlens.messaging

fun main() {
    var count = 0
    fun test(label: String, condition: Boolean) { check(condition) { label }; count++; println("PASS: $label") }
    val rows = listOf(
        SmsRow(1, 10, "4105550101", "Hello", 10, 1, false),
        SmsRow(2, 10, "4105550101", "Reply", 20, 2, true),
        SmsRow(3, 11, "4105550102", "Newest", 30, 1, false),
        SmsRow(4, 10, "4105550101", "Draft", 40, 3, true),
        SmsRow(5, 10, "4105550101", "Read", 19, 1, true),
        SmsRow(6, -1, "4105550103", "Orphan", 50, 1, false),
        SmsRow(7, 12, "4105550104", "Outgoing", 5, 4, false)
    )
    val list = conversations(rows)
    test("Threads are grouped and drafts/orphans excluded", list.map { it.threadId } == listOf(11L, 10L, 12L))
    test("Latest actual message wins", list[1].latest.id == 2L)
    test("Unread includes only unread incoming SMS", list[1].unread == 1 && list[2].unread == 0)
    test("Empty inbox", conversations(emptyList()).isEmpty())
    fun canonical(number: String) = if (number.length == 10 && !number.startsWith("+")) "+1" + number else number
    val mixedHistory = rows + listOf(
        SmsRow(8, 20, "4105550101, 4105550102", "Group", 100, 1, false, "mms:8"),
        SmsRow(9, 21, "+14105550101", "Photo", 90, 1, true, "mms:9"),
        SmsRow(10, 22, "+442055550101", "Other country", 110, 1, true),
        SmsRow(11, 23, "5550101", "Different number", 120, 1, true),
        SmsRow(12, 20, "4105550101", "Conflicting group row", 130, 1, true)
    )
    val history = conversations(mixedHistory, ::canonical)
    fun lookup(address: String) = existingDirectConversation(history, mixedHistory, address, ::canonical)
    test("Formatted direct shortcut finds latest matching SMS/MMS thread", lookup("(410) 555-0101")?.threadId == 21L)
    test("International equivalent matches the same direct thread", lookup("+1 410 555 0101")?.threadId == 21L)
    test("Different full international number is not matched by suffix", lookup("+442055550101")?.threadId == 22L)
    test("Shorter number does not match by suffix", lookup("5550101")?.threadId == 23L)
    test("Group address and group participant rows never select a group", lookup("4105550101, 4105550102") == null && lookup("4105550101")?.threadId != 20L)
    test("New recipient has no prior conversation", lookup("4105550199") == null)

    val olderSms = SmsRow(31, 100, "(410) 555-0101", "Older text", 10, 1, true)
    val unresolvedMms = SmsRow(32, 100, "", "Photo attachment", 20, 1, false, "mms:32", sender = "+14105550101")
    val fallbackRows = listOf(olderSms, unresolvedMms)
    val fallback = conversations(fallbackRows, ::canonical).single()
    test("Newest unresolved MMS retains older verified thread address", fallback.address == olderSms.address)
    test("Recovered thread still displays newest MMS preview and unread count", fallback.latest == unresolvedMms && fallback.unread == 1)
    test("Recents and Contacts find recovered mixed thread", existingDirectConversation(listOf(fallback), fallbackRows, "+1 410 555 0101", ::canonical)?.threadId == 100L)
    val canonicalOnly = unresolvedMms.copy(canonicalThreadAddress = "+14105550101")
    test("MMS-only thread resolved by complete Android recipient set", conversations(listOf(canonicalOnly), ::canonical).single().address == "+14105550101")
    test("MMS-only recovered thread opens directly", existingDirectConversation(conversations(listOf(canonicalOnly), ::canonical), listOf(canonicalOnly), "4105550101", ::canonical)?.threadId == 100L)
    test("Provider addresses and formatted older messages agree", conversations(listOf(olderSms, canonicalOnly), ::canonical).single().address == "+14105550101")
    test("MMS sender alone cannot identify a conversation", conversations(listOf(unresolvedMms), ::canonical).single().address.isBlank())
    test("Provider conflict remains unresolved", conversations(listOf(olderSms, unresolvedMms.copy(canonicalThreadAddress = "4105550102")), ::canonical).single().address.isBlank())
    test("Conflicting sender remains unresolved even with older SMS", conversations(listOf(olderSms, unresolvedMms.copy(sender = "4105550102")), ::canonical).single().address.isBlank())
    test("Ambiguous group hint does not collapse to direct history", conversations(listOf(olderSms, unresolvedMms.copy(unresolvedGroupHint = true)), ::canonical).single().address.isBlank())
    test("Ambiguous group hint rejects single provider recipient", conversations(listOf(canonicalOnly.copy(unresolvedGroupHint = true)), ::canonical).single().address.isBlank())
    val resolvedGroup = unresolvedMms.copy(canonicalThreadAddress = "+14105550101, 4105550102", unresolvedGroupHint = true)
    val groupHistory = conversations(listOf(resolvedGroup), ::canonical)
    test("Whole canonical group can be displayed but not chosen as a direct thread", groupHistory.single().address == resolvedGroup.canonicalThreadAddress &&
        existingDirectConversation(groupHistory, listOf(resolvedGroup), "4105550101", ::canonical) == null)
    test("Consistent older group survives unresolved newest MMS", conversations(listOf(olderSms.copy(address = "4105550102, 4105550101", mediaKey = "mms:31"), unresolvedMms), ::canonical).single().address == "4105550102, 4105550101")
    test("Group participant orders and phone formatting are equivalent", conversations(listOf(olderSms.copy(address = "4105550102, 4105550101", mediaKey = "mms:31"), resolvedGroup), ::canonical).single().address == resolvedGroup.canonicalThreadAddress)
    test("Conflicting known direct numbers remain unresolved", conversations(listOf(olderSms, olderSms.copy(id = 99, address = "4105550102")), ::canonical).single().address.isBlank())
    test("Unrelated thread cannot recover an unresolved MMS", conversations(listOf(olderSms.copy(threadId = 101), unresolvedMms), ::canonical).first { it.threadId == 100L }.address.isBlank())
    test("Draft is not evidence of prior thread identity", conversations(listOf(olderSms.copy(type = 3), unresolvedMms), ::canonical).single().address.isBlank())
    test("No sender still preserves legitimate provider recipient set", conversations(listOf(canonicalOnly.copy(sender = "")), ::canonical).single().address == "+14105550101")
    val addressesById = mapOf(10L to "(410) 555-0101", 20L to "+1 410 555 0102", 30L to "not a phone", 40L to "4105550101")
    test("Complete canonical recipient list resolved in order", resolveCanonicalRecipients("10  20", addressesById::get) == "4105550101, +14105550102")
    test("Missing canonical recipient prevents partial group recovery", resolveCanonicalRecipients("10 99", addressesById::get) == null)
    test("Invalid canonical recipient prevents partial group recovery", resolveCanonicalRecipients("10 30", addressesById::get) == null)
    test("Invalid and duplicate ID tokens rejected", listOf("10 x", "10 -1", "10 10", "10 40", "", "0").all { resolveCanonicalRecipients(it, addressesById::get) == null })

    test("Malformed destinations never resolve", lookup("*123#") == null && lookup("Private") == null)
    test("Existing draft restored and shared body preserved", mergeConversationDraft("Saved", "") == "Saved" && mergeConversationDraft("", "Shared") == "Shared" && mergeConversationDraft("Saved", "Saved") == "Saved" && mergeConversationDraft("Saved", "Shared") == "Saved\nShared")

    test("Formatted phone", smsDestination("(410) 555-0100") == "4105550100")
    test("International phone", smsDestination("+1 410 555 0100") == "+14105550100")
    test("Short code", smsDestination("12345") == "12345")
    test("Reject multiple recipients", smsDestination("123,456") == null && smsDestination("123;456") == null)
    test("Reject MMI, URL and alphabetic destinations", listOf("*123#", "sms:123", "abc", "").all { smsDestination(it) == null })
    test("Reject internal plus and oversized values", smsDestination("12+3") == null && smsDestination("1".repeat(21)) == null)
    test("Multipart pending until every segment succeeds", sendResult(3, setOf(0, 2), false) == 4)
    test("All parts sent", sendResult(3, setOf(0, 1, 2), false) == 2)
    test("One failed part fails message", sendResult(3, setOf(0, 1), true) == 5)
    test("Duplicate callback cannot complete missing segment", sendResult(2, setOf(0), false) == 4)
    test("Statuses", rows[1].status == "Sent" && rows[6].status == "Sending…" && rows[0].status.isBlank())
    test("SMS preview preserves actual message and newlines", smsPreview("Hi\nthere") == "Hi\nthere")
    test("Blank SMS fallback", smsPreview(" ") == "New text message")
    test("MMS caption preserved", multimediaPreview("Hello", true, false) == "Photo attachment\nHello")
    test("Photo-only preview", multimediaPreview("", true, false) == "Photo attachment")
    test("Text-only MMS preview", multimediaPreview("Hi", false, false) == "Hi")
    test("Video and combined media labels", multimediaPreview("", false, true) == "Video attachment" && multimediaPreview("", true, true) == "Photo and video attachment")
    test("Bounded preview handles long text", boundedMessagePreview("x".repeat(4100)) == "x".repeat(4000) + "…")
    test("Preview does not split emoji surrogate pair", boundedMessagePreview("x".repeat(3999) + "😀abc") == "x".repeat(3999) + "…")
    test("Saved contact replaces address", messageSenderLabel("+14105550100", "Alex Smith") == "Alex Smith")
    test("Unknown contact retains original address", messageSenderLabel("+14105550100", null) == "+14105550100")
    test("Blank name retains number", messageSenderLabel("4105550100", " ") == "4105550100")
    test("Empty address fallback", messageSenderLabel("", null) == "Unknown sender")
    test("Unique contact name", uniqueMessageContactName(listOf(" Alex Smith ", null, "Alex Smith")) == "Alex Smith")
    test("Conflicting contact names not guessed", uniqueMessageContactName(listOf("Alex", "Sam")) == null)
    test("No contact name", uniqueMessageContactName(listOf(null, " ")) == null)
    test("Pending and queued messages cannot be deleted", !rows[6].canDelete && !rows[6].copy(type=6).canDelete)
    test("Received, sent and failed messages can be deleted", rows[0].canDelete && rows[1].canDelete && rows[6].copy(type=5).canDelete)
    test("MMS selection keys are distinct from SMS and each other", rows[0].copy(id=-1, mediaKey="in:abc").stableKey != rows[0].copy(id=-1, mediaKey="out:abc").stableKey && rows[0].stableKey == "sms:1")
    test("Delivered only when sent and marked delivered", rows[1].copy(delivered=true).status == "Delivered" && rows[6].copy(delivered=true).status == "Sending…")
    test("Native MMS key does not collide with SMS", rows[0].copy(mediaKey="mms:1").stableKey != rows[0].stableKey)
    println("$count message logic checks passed")
}
