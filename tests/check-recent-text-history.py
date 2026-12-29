from pathlib import Path

root = Path(__file__).resolve().parents[1]
base = root / 'app/src/main/java/com/pgdevhouse/callerlens'
main = (base / 'MainActivity.kt').read_text()
ui = (base / 'MessagesScreen.kt').read_text()
model = (base / 'messaging/MessageModel.kt').read_text()
repo = (base / 'messaging/SmsRepository.kt').read_text()
checks = {
    'Both Recents variants forward the number to shared text navigation': 'onText = { openText(entry.number) }' in main and 'onText = { openText(caller.number) }' in main,
    'Both message bubbles have accessible descriptions and verified recipient checks': main.count('FilledTonalIconButton(onClick = onText)') == 2 and 'callable && smsDestination(entry.number) != null' in main and 'isUsablePhoneNumber(caller.number) && smsDestination(caller.number) != null' in main,
    'Contacts, keypad and Recents share the same text handler': 'onText = openText' in main and 'openText(dialNumber)' in main and 'MessageRequest(requestSequence, destination, openDirectConversation = true)' in main,
    'Default external messaging app is available only by explicit handoff': 'Open in default messaging app' in ui and 'TextButton(onClick = { openExternal() })' in ui and 'externalSms(context, destination)' not in main and 'setPackage(pkg)' in repo,
    'Fresh complete provider read precedes recipient resolution': 'loadedRevision = requestedRevision' in ui and 'loadedRevision == revision' in ui and 'if (!historyReady || sending || preparing || managementBusy) return@LaunchedEffect' in ui and 'if (!composing || smsDestination(address) != target) return@LaunchedEffect' in ui,
    'Pending shortcut persisted until read completes and canceled on leave or editing': 'var pendingDirectAddress by rememberSaveable' in ui and 'pendingDirectAddress = null; fixedRecipient = false; thread = -1; composing = false' in ui and 'fun updateRecipient(value: String) { pendingDirectAddress = null;' in ui,
    'All shortcut requests with prior histories reuse thread ID': 'if (directHistory != null) openExistingDirect(directHistory)' in ui and 'thread = item.threadId' in ui.split('fun openExistingDirect')[1].split('LaunchedEffect')[0],
    'Draft and imported text retained': 'mergeConversationDraft(drafts.get(thread), typed)' in ui and 'drafts.put(thread, body)' in ui.split('fun openExistingDirect')[1].split('LaunchedEffect')[0],
    'New shortcut recipients stay in the same conversation view after lookup': 'if (fixedRecipient && thread <= 0)' in ui and 'else pendingDirectAddress = null' in ui and 'val inConversation = thread > 0 || fixedRecipient' in ui,
    'Manual recipient entry automatically previews matching history and can open it': 'items(previousMessages, key = { it.stableKey })' in ui and 'KeyboardActions(onDone' in ui and 'Open existing conversation' in ui,
    'Full normalized number matched, groups and conflicting rows rejected': 'smsDestination(value)?.let(canonicalKey)' in model and 'key(item.address) == wanted' in model and 'key(row.address) != wanted' in model and 'formatNumberToE164' in repo,
    'Reply checks actual Android thread ID and prevents send before history resolves': '== verifiedThread' in ui and '|| !historyReady ||' in ui,
    'Explicit notification thread and spam routes preserved': 'request.thread > 0 && ready' in ui and 'if (request.showSpam)' in ui,
    'History query failures are visible and retryable': 'Retry history lookup' in ui and 'loadedRevision = -1; loadError = true' in ui,
}
for label, ok in checks.items():
    assert ok, label
    print('PASS:', label)
print(f'{len(checks)} recent-text and history source checks passed')
