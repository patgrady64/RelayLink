package com.pgdevhouse.callerlens.messaging

fun main() {
    var count = 0
    fun test(label: String, ok: Boolean) { check(ok) { label }; count++; println("PASS: $label") }
    val a = SmsRow(1, 10, "4105550100", "Hey, see you at dinner", 100, 1, false)
    val b = SmsRow(2, 11, "4105550101", "A photo of the dog", 400, 1, true, "mms:2",
        attachmentTypes = setOf("image/jpeg"), attachmentNames = listOf("dog.jpg"))
    val c = SmsRow(3, 12, "4105550102", "Late message", 300, 1, false)
    val d = SmsRow(4, 13, "4105550103", "Trip video", 200, 2, true, "mms:4",
        attachmentTypes = setOf("video/mp4"), attachmentNames = listOf("trip.mp4"))
    val threads = conversations(listOf(a,b,c,d))
    val settings = mapOf(10L to ConversationSettings(pinned=true, favorite=true),
        11L to ConversationSettings(archived=true, pinned=true, favorite=true, muted=true),
        12L to ConversationSettings(favorite=true), 13L to ConversationSettings(muted=true))
    fun ids(filter: InboxFilter, archive: Boolean = false) = organizedConversations(threads, settings, filter, archive).map { it.threadId }
    test("Flags round-trip all 32 combinations", (0..31).all { ConversationSettings.fromFlags(it).flags() == it })
    test("Pin ranks before more recent unpinned rows", ids(InboxFilter.ALL) == listOf(10L,12L,13L))
    test("Archived rows excluded from normal inbox", 11L !in ids(InboxFilter.ALL))
    test("Unread filter excludes read and archived", ids(InboxFilter.UNREAD) == listOf(10L,12L))
    test("Favorites keep only active starred records", ids(InboxFilter.FAVORITES) == listOf(10L,12L))
    test("Archive filter contains pinned/archived records", ids(InboxFilter.ARCHIVED) == listOf(11L))
    test("Global search can include archive", ids(InboxFilter.ALL, true) == listOf(11L,10L,12L,13L))
    test("Archive restoration keeps other flags", settings.getValue(11L).copy(archived=false) == ConversationSettings(pinned=true,favorite=true,muted=true))
    test("Mute does not affect grouping or unread totals", ids(InboxFilter.ALL).contains(13L) && threads.first { it.threadId == 10L }.unread == 1)
    test("Case-insensitive trimmed text search", messageMatches(a," DINNER ",MessageSearchFilter.ALL))
    test("Empty term is not a message search", !messageMatches(a,"  ",MessageSearchFilter.ALL))
    test("Empty attachment search matches only actual media", messageMatches(b,"",MessageSearchFilter.ATTACHMENTS) && !messageMatches(a,"",MessageSearchFilter.ATTACHMENTS))
    test("Attachment MIME, filename and photo synonym searchable", messageMatches(b,"jpeg",MessageSearchFilter.ATTACHMENTS) && messageMatches(b,"DOG.JPG",MessageSearchFilter.ATTACHMENTS) && messageMatches(b,"picture",MessageSearchFilter.ATTACHMENTS))
    test("Photo-only media gallery distinction", b.hasPhoto && !a.hasPhoto && !d.hasPhoto && d.hasAttachment)
    test("No attachment false positive from ordinary SMS text", !messageMatches(a,"see",MessageSearchFilter.ATTACHMENTS))
    test("Exact MMS key in hits", listOf(a,b,c,d).filter { messageMatches(it,"dog",MessageSearchFilter.ALL) }.single().stableKey == "mms:2")
    test("Message search caption works without matching attachment metadata", messageMatches(b,"dog",MessageSearchFilter.MESSAGES) && !messageMatches(b,"jpg",MessageSearchFilter.MESSAGES))
    test("All matching spans found case-insensitively", searchMatchRanges("Dog and DOG and dog","dog") == listOf(0..2,8..10,16..18))
    test("Empty match range returns nothing", searchMatchRanges("word","").isEmpty())
    test("Snippet contains late match", searchSnippet("x".repeat(250)+"dinner"+"x".repeat(220),"dinner").contains("dinner"))
    test("Snippet respects bound and Unicode", searchSnippet("😀".repeat(100)+"end","end").let { it.length <= 172 && !it.last().isHighSurrogate() })
    test("Distinct drafts not returned as conversation rows", conversations(listOf(a,a.copy(id=9,type=3,date=999))).single().latest.id == a.id)
    println("$count conversation organization model checks passed")
}
