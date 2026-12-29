package com.pgdevhouse.callerlens.messaging

data class SmsRow(val id: Long, val threadId: Long, val address: String, val body: String, val date: Long, val type: Int, val read: Boolean, val mediaKey: String? = null, val sender: String = address, val delivered: Boolean = false, val attachmentTypes: Set<String> = emptySet(), val attachmentNames: List<String> = emptyList(),
    // Optional read-only provider metadata. Never infer the sender from it.
    val canonicalThreadAddress: String? = null,
    val unresolvedGroupHint: Boolean = false
) {
    val stableKey get() = mediaKey ?: "sms:$id"
    val incoming get() = type == 1
    val canDelete get() = type != 4 && type != 6
    val status get() = when(type) { 2 -> if (delivered) "Delivered" else "Sent"; 3 -> "Draft"; 4, 6 -> "Sending…"; 5 -> "Failed"; else -> "" }
}
data class SmsConversation(val threadId: Long, val address: String, val latest: SmsRow, val unread: Int)
fun conversations(rows: List<SmsRow>, canonicalKey: (String) -> String = { it }): List<SmsConversation> =
    rows.filter { it.threadId > 0 && it.type != 3 }
        .groupBy { it.threadId }.map { (id, messages) ->
            val latest = messages.maxWithOrNull(compareBy<SmsRow> { it.date }.thenBy { it.id })!!
            SmsConversation(id, conversationAddress(messages, canonicalKey), latest, messages.count { it.incoming && !it.read })
        }.sortedWith(compareByDescending<SmsConversation> { it.latest.date }.thenByDescending { it.latest.id })

// Accept one ordinary telephone destination (including short codes); no URI lists or MMI strings.
fun smsDestination(input: String): String? {
    val clean = input.trim().filterNot { it.isWhitespace() || it in "()- ." }
    return clean.takeIf { it.matches(Regex("\\+?[0-9]{1,20}")) }
}
/** Resolve every canonical recipient ID, or none. Never drop an unknown group
 * member and accidentally turn a group into a one-to-one conversation. */
internal fun resolveCanonicalRecipients(rawIds: String?, lookup: (Long) -> String?): String? {
    val tokens = rawIds?.trim()?.takeIf { it.isNotEmpty() }?.split(Regex("\\s+")) ?: return null
    if (tokens.size !in 1..10) return null
    val ids = tokens.map { it.toLongOrNull()?.takeIf { id -> id > 0 } ?: return null }
    if (ids.distinct().size != ids.size) return null
    val numbers = ids.map { id -> lookup(id)?.let(::smsDestination) ?: return null }
    if (numbers.distinct().size != numbers.size) return null
    return numbers.joinToString(", ")
}

private fun phoneParticipantKeys(value: String, canonicalKey: (String) -> String): Set<String>? {
    val parts = value.split(',', ';')
    if (parts.size !in 1..10) return null
    return parts.map { smsDestination(it)?.let(canonicalKey) ?: return null }.toSet()
}

/** Thread identity is separate from the newest message's preview. Android's
 * complete canonical recipient set is preferred; when unavailable, consistent
 * known addresses on this same provider thread can recover its identity.
 * Conflicting evidence fails closed, with messages still visible by thread ID. */
private fun conversationAddress(messages: List<SmsRow>, canonicalKey: (String) -> String): String {
    val providerAddresses = messages.mapNotNull { it.canonicalThreadAddress?.takeIf(String::isNotBlank) }.distinct()
    val resolvedMessages = messages.filter { it.address.isNotBlank() }
    val latestKnown = resolvedMessages.maxWithOrNull(compareBy<SmsRow> { it.date }.thenBy { it.id })
    val candidate = providerAddresses.firstOrNull() ?: latestKnown?.address ?: return ""
    val phoneKeys = phoneParticipantKeys(candidate, canonicalKey)
    fun agrees(value: String): Boolean =
        if (phoneKeys != null) phoneParticipantKeys(value, canonicalKey) == phoneKeys
        else value.trim() == candidate.trim()
    if (providerAddresses.any { !agrees(it) } || resolvedMessages.any { !agrees(it.address) }) return ""
    // An explicit group clue cannot be reduced to a direct recipient, even
    // when an older SMS or incomplete provider record suggests one.
    if (messages.any { it.unresolvedGroupHint } && (phoneKeys?.size ?: 0) < 2) return ""
    // Check any available incoming MMS sender without treating that sender
    // alone as the recipient set. A genuinely missing sender stays unknown.
    if (phoneKeys != null && messages.any { row ->
            row.incoming && row.mediaKey != null && row.address.isBlank() &&
                smsDestination(row.sender)?.let { canonicalKey(it) !in phoneKeys } == true
        }) return ""
    return candidate
}

/** Resolve a one-to-one thread only; never use a group participant or a partial
 * phone-number match as a destination. The caller supplies the platform's canonical key. */
internal fun existingDirectConversation(
    threads: List<SmsConversation>,
    rows: List<SmsRow>,
    address: String,
    canonicalKey: (String) -> String
): SmsConversation? {
    fun key(value: String): String? = smsDestination(value)?.let(canonicalKey)
    val wanted = key(address) ?: return null
    return threads.firstOrNull { item ->
        key(item.address) == wanted && rows.none { row ->
            row.threadId == item.threadId && row.type != 3 &&
                (row.unresolvedGroupHint ||
                    (row.address.isNotBlank() && key(row.address) != wanted) ||
                    (row.canonicalThreadAddress != null && key(row.canonicalThreadAddress) != wanted) ||
                    (row.incoming && row.mediaKey != null && row.address.isBlank() &&
                        key(row.sender)?.let { it != wanted } == true))
        }
    }
}

/** Never discard a saved draft when a Text shortcut or share link supplies text. */
internal fun mergeConversationDraft(saved: String, incoming: String): String = when {
    incoming.isBlank() -> saved
    saved.isBlank() || saved == incoming -> incoming
    else -> saved + "\n" + incoming
}

fun sendResult(parts: Int, successful: Set<Int>, failed: Boolean): Int = when {
    failed -> 5
    parts > 0 && (0 until parts).all { it in successful } -> 2
    else -> 4
}

/** Keep a notification within Android's text limits, without cutting a surrogate pair. */
internal fun boundedMessagePreview(value: String): String {
    if (value.length <= 4000) return value
    val end = if (value[3999].isHighSurrogate()) 3999 else 4000
    return value.substring(0, end) + "…"
}
internal fun smsPreview(body: String?): String = boundedMessagePreview(body?.takeIf { it.isNotBlank() } ?: "New text message")
internal fun multimediaPreview(caption: String, photo: Boolean, video: Boolean): String {
    val media = when {
        photo && video -> "Photo and video attachment"
        photo -> "Photo attachment"
        video -> "Video attachment"
        else -> "Multimedia message"
    }
    return boundedMessagePreview(if (caption.isBlank()) media else if (photo || video) "$media\n$caption" else caption)
}

/** Never guess between conflicting contact names for the same number. */
internal fun uniqueMessageContactName(candidates: Iterable<String?>): String? = candidates
    .mapNotNull { it?.trim()?.takeIf(String::isNotEmpty) }.distinct().singleOrNull()

internal fun messageSenderLabel(address: String, contactName: String?): String =
    contactName?.trim()?.takeIf { it.isNotEmpty() } ?: address.ifBlank { "Unknown sender" }

/** For group replies exclude only a positively identified own number. Unknown/ambiguous
 * addresses are not silently discarded. A null result keeps the PDU available for recovery. */
internal fun incomingParticipants(sender: String?, recipients: List<String?>, self: String?, key: (String) -> String = { it }): List<String>? {
    val from = sender?.let(::smsDestination) ?: return null
    if (recipients.any { it == null }) return null
    val to = recipients.filterNotNull()
    if (to.size <= 1) {
        // When the SIM identity is available, a mismatched To is not safe to route.
        if (self != null && to.isNotEmpty() && key(to.single()) != key(self) && key(to.single()) != key(from)) return null
        return listOf(from)
    }
    val own = self?.let(key) ?: return null
    if (to.none { key(it) == own } || key(from) == own) return null
    return (listOf(from) + to.filter { key(it) != own }).distinctBy(key).takeIf { it.size in 2..10 }
}


/** Local inbox organization does not mutate the Android SMS/MMS provider. */
internal data class ConversationSettings(
    val pinned: Boolean = false, val favorite: Boolean = false, val archived: Boolean = false, val muted: Boolean = false, val hidePreview: Boolean = false
) {
    fun flags(): Int = (if (pinned) 1 else 0) or (if (favorite) 2 else 0) or (if (archived) 4 else 0) or (if (muted) 8 else 0) or (if (hidePreview) 16 else 0)
    companion object {
        fun fromFlags(flags: Int) = ConversationSettings((flags and 1) != 0, (flags and 2) != 0, (flags and 4) != 0, (flags and 8) != 0, (flags and 16) != 0)
    }
}
internal enum class InboxFilter(val label: String) { ALL("All"), UNREAD("Unread"), FAVORITES("Favorites"), ARCHIVED("Archived"), SPAM("Spam") }
internal enum class MessageSearchFilter(val label: String) { ALL("Everything"), MESSAGES("Messages"), ATTACHMENTS("Attachments") }

internal fun organizedConversations(
    threads: List<SmsConversation>, settings: Map<Long, ConversationSettings>, filter: InboxFilter,
    searchArchive: Boolean = false, spamThreads: Set<Long> = emptySet()
): List<SmsConversation> = threads.filter { item ->
    val state = settings[item.threadId] ?: ConversationSettings()
    if (item.threadId in spamThreads) filter == InboxFilter.SPAM else when (filter) {
        InboxFilter.ALL -> !state.archived || searchArchive
        InboxFilter.UNREAD -> !state.archived && item.unread > 0
        InboxFilter.FAVORITES -> !state.archived && state.favorite
        InboxFilter.ARCHIVED -> state.archived
        InboxFilter.SPAM -> false
    }
}.sortedWith(compareByDescending<SmsConversation> { settings[it.threadId]?.pinned == true }
    .thenByDescending { it.latest.date }.thenByDescending { it.latest.id }.thenBy { it.threadId })

internal val SmsRow.hasAttachment: Boolean get() = attachmentTypes.isNotEmpty()
internal val SmsRow.hasPhoto: Boolean get() = attachmentTypes.any { it.startsWith("image/") }

internal fun attachmentSearchText(row: SmsRow): String {
    if (!row.hasAttachment) return ""
    val labels = row.attachmentTypes.map { mime ->
        when {
            mime.startsWith("image/") -> "photo image picture"
            mime.startsWith("video/") -> "video"
            mime.startsWith("audio/") -> "audio"
            else -> "file"
        } + " " + mime
    }
    return (labels + row.attachmentNames + "attachment").joinToString(" ")
}
internal fun messageMatches(row: SmsRow, query: String, filter: MessageSearchFilter): Boolean {
    val term = query.trim()
    return when (filter) {
        MessageSearchFilter.ATTACHMENTS -> row.hasAttachment && (term.isEmpty() || attachmentSearchText(row).contains(term, true) || row.body.contains(term, true))
        MessageSearchFilter.MESSAGES -> term.isNotEmpty() && row.body.contains(term, true)
        MessageSearchFilter.ALL -> term.isNotEmpty() && (row.body.contains(term, true) || attachmentSearchText(row).contains(term, true))
    }
}
internal fun searchSnippet(value: String, query: String, maxLength: Int = 170): String {
    if (value.length <= maxLength) return value
    val index = value.indexOf(query.trim(), ignoreCase = true).coerceAtLeast(0)
    var start = (index - maxLength / 3).coerceIn(0, value.length - maxLength)
    if (start > 0 && value[start].isLowSurrogate()) start--
    var end = (start + maxLength).coerceAtMost(value.length)
    if (end < value.length && value[end - 1].isHighSurrogate()) end--
    return (if (start > 0) "…" else "") + value.substring(start, end) + if (end < value.length) "…" else ""
}
internal fun searchMatchRanges(value: String, query: String): List<IntRange> {
    val term = query.trim()
    if (term.isEmpty()) return emptyList()
    val ranges = mutableListOf<IntRange>()
    var cursor = 0
    while (cursor < value.length) {
        val start = value.indexOf(term, cursor, ignoreCase = true)
        if (start < 0) break
        ranges += start until (start + term.length)
        cursor = start + term.length
    }
    return ranges
}

/** Parameters in opaque sms:/mms: URIs are not exposed by Uri.getQueryParameter.
 * Split first, then decode. In particular a country-code '+' is not a space. */
internal data class ComposeLink(val address: String, val body: String)
internal fun composeLink(encoded: String, extra: String?, decode: (String) -> String): ComposeLink {
    val address = decode(encoded.substringBefore('?').removePrefix("//")).trim()
    val queryBody = encoded.substringAfter('?', "").split('&')
        .firstOrNull { it.substringBefore('=').equals("body", ignoreCase = true) }
        ?.substringAfter('=', "")?.let(decode).orEmpty()
    return ComposeLink(address, extra ?: queryBody)
}
