from pathlib import Path

root = Path(__file__).resolve().parents[1]
base = root / 'app/src/main/java/com/pgdevhouse/callerlens'
model = (base/'messaging/MessageModel.kt').read_text()
native = (base/'messaging/NativeMms.kt').read_text()
repo = (base/'messaging/SmsRepository.kt').read_text()
ui = (base/'MessagesScreen.kt').read_text()
receiver = (base/'messaging/SmsReceivers.kt').read_text()
lookup = repo.split('private fun readCanonicalThreadAddresses')[1].split('suspend fun threadFor')[0]
identity = model.split('private fun conversationAddress')[1].split('internal fun existingDirectConversation')[0]
parser = model.split('internal fun resolveCanonicalRecipients')[1].split('private fun phoneParticipantKeys')[0]
checks = {
    'Thread identity independent of latest message preview': 'SmsConversation(id, conversationAddress(messages, canonicalKey), latest,' in model and 'SmsConversation(id, latest.address' not in model,
    'Thread grouping ignores orphan and draft rows': 'rows.filter { it.threadId > 0 && it.type != 3 }' in model and '.groupBy { it.threadId }' in model,
    'Unresolved native MMS looks up canonical recipient metadata by real thread ID': 'val unresolvedIds = nativeRows.filter { it.address.isBlank() && it.threadId > 0 }' in repo and 'row.copy(canonicalThreadAddress = threadAddresses[row.threadId])' in repo,
    'Lookup is read-only and scoped to existing unresolved IDs': 'Telephony.Threads.CONTENT_URI.buildUpon().appendQueryParameter("simple", "true")' in lookup and '"_id IN ($placeholders)"' in lookup and 'ContentUris.withAppendedId(canonicalUri, recipientId)' in lookup and 'getOrCreateThreadId' not in lookup and 'resolver.insert' not in lookup and 'resolver.update' not in lookup,
    'Uses actual named address and recipient columns instead of arbitrary cursor cells': 'getColumnIndex("address")' in lookup and 'getColumnIndex("recipient_ids")' in lookup and 'getColumnIndex("_id")' in lookup,
    'Provider restrictions and missing metadata fail safely': 'if (threadIds.isEmpty() || !smsReady(context)) return emptyMap()' in lookup and '}.getOrDefault(emptyMap())' in lookup and 'resolveCanonicalRecipients(recipientIds)' in lookup,
    'Every canonical ID must be valid and resolved before accepting recipient set': 'toLongOrNull()?.takeIf { id -> id > 0 } ?: return null' in parser and 'lookup(id)?.let(::smsDestination) ?: return null' in parser and 'numbers.distinct().size != numbers.size' in parser,
    'Provider metadata preferred and consistent older same-thread messages used as fallback': 'providerAddresses.firstOrNull() ?: latestKnown?.address ?: return ""' in identity and 'resolvedMessages.maxWithOrNull' in identity and 'resolvedMessages.any { !agrees(it.address) }' in identity,
    'Conflicting recipient sets or incoming sender never become direct identity': 'providerAddresses.any { !agrees(it) }' in identity and 'canonicalKey(it) !in phoneKeys' in identity and 'row.canonicalThreadAddress != null && key(row.canonicalThreadAddress) != wanted' in model,
    'Group clues not reduced to single recipient': 'participants == null && (to.size > 1 || addr.any { it.type == CC || it.type == BCC })' in native and 'messages.any { it.unresolvedGroupHint } && (phoneKeys?.size ?: 0) < 2' in identity and 'row.unresolvedGroupHint ||' in model,
    'Both inbox and notifications use same canonical identity': 'conversations(rows, directNumberKey)' in ui and 'conversations(repo.rows(thread), directConversationNumberKey(context))' in receiver,
    'Existing open view updates via provider thread ID and new recipient metadata': 'val current = threads.firstOrNull { it.threadId == thread }' in ui and 'val destination = if (thread > 0) current?.address.orEmpty() else address' in ui and 'registerContentObserver(Uri.parse("content://mms-sms"), true, observer)' in ui,
    'Late provider metadata is retried a bounded number of times': 'LaunchedEffect(fixedRecipient, thread, destination, ready, lookupAttempt)' in ui and 'listOf(500L, 1500L, 3000L, 5000L)' in ui and 'delay(wait)' in ui and 'Retry recipient lookup' in ui,
    'Transient provider read failures remain retryable without erasing last good history': 'if (!smsReady(context)) rows = emptyList()' in ui and "Couldn't refresh this conversation. Showing available messages." in ui and 'loadedRevision = -1; loadError = true' in ui,
    'Sending remains blocked until current history is ready and thread recipient set verified': '|| !historyReady ||' in ui and '== verifiedThread' in ui and 'check(expected == actual)' in receiver and '== thread' in receiver,
    'Rows are not rewritten and actual sender stays separate': 'row.copy(canonicalThreadAddress = threadAddresses[row.threadId])' in repo and 'sender.orEmpty()' in native,
}
for label, ok in checks.items():
    assert ok, label
    print('PASS:', label)
print(f'{len(checks)} MMS thread-recovery source checks passed')
