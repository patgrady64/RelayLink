from pathlib import Path

root = Path(__file__).resolve().parents[1]
base = root / 'app/src/main/java/com/pgdevhouse/callerlens'
home = (base/'MainActivity.kt').read_text()
ui = (base/'MessagesScreen.kt').read_text()
contacts = (base/'ContactsScreen.kt').read_text()
repo = (base/'messaging/SmsRepository.kt').read_text()
shortcut = home.split('val openText: (String) -> Unit = {')[1].split('LaunchedEffect(incomingMessage)')[0]
request = ui.split('else if (request.openDirectConversation')[1].split('else if (request.address.isNotBlank()')[0]
lookup = ui.split('if (fixedRecipient && thread <= 0) {')[1].split('val target = pendingDirectAddress')[0]
checks = {
    'Shared shortcuts explicitly request a fixed recipient': 'MessageRequest(requestSequence, destination, openDirectConversation = true)' in shortcut and 'onText = openText' in home,
    'Existing Recents shortcuts both reuse this request': 'onText = { openText(entry.number) }' in home and 'onText = { openText(caller.number) }' in home,
    'Fixed recipient request never enters New Message compose state': 'composing = false' in request and 'fixedRecipient = true' in request and 'thread = -1' in request and 'address = requireNotNull(smsDestination(request.address))' in request,
    'Previous saved compose screen not rendered while new request is applied': 'request.sequence != handledRequest' in ui and 'Never render it while a fresh fixed-recipient request' in ui,
    'Conversation and inbox modes independent of whether a real thread exists': 'val inConversation = thread > 0 || fixedRecipient' in ui and 'val inInbox = !inConversation && !composing' in ui,
    'Header shows actual number or contact name, not New message': 'Text(if (inConversation) conversationName(destination) else if (composing) "New message"' in ui,
    'Existing matches open full conversation; no match leaves same view': 'if (directHistory != null) openExistingDirect(directHistory)' in lookup and 'else pendingDirectAddress = null' in lookup and 'composing = true' not in lookup and 'fixedRecipient = false' not in lookup,
    'Negative placeholder thread never reads orphan rows': 'if (thread > 0) rows.filter { it.threadId == thread && it.type != 3 }' in ui and 'else emptyList()' in ui.split('val messages = remember(rows, thread)')[1].split('LaunchedEffect')[0],
    'No phantom message or synthetic provider thread is created when opening': 'repository.send' not in lookup and 'threadFor(' not in lookup and 'getOrCreateThreadId(' not in lookup,
    'No history empty state only appears after a successful lookup': 'fixedRecipient && messages.isEmpty() && historyReady && !resolvingShortcut && !sending' in ui and 'Text("No messages yet"' in ui,
    'Empty view keeps reply composer and prevents early sending': 'placeholder = { Text(if (attachments.isEmpty()) "Text message"' in ui and '|| resolvingShortcut ||' in ui and 'repository.send(recipients.single(), text)' in ui,
    'Thread-dependent actions continue to require an actual thread': 'if (thread > 0 && selectedKeys.isEmpty()) Box' in ui and 'if (ready && thread > 0 && messages.any' in ui,
    'Back, inbox and forwarding reset fixed recipient state': 'pendingDirectAddress = null; fixedRecipient = false; thread = -1; composing = false' in ui and 'thread = -1; fixedRecipient = false; composing = true' in ui,
    'Missing SMS access never shows a false empty history or automatically opens another composer': 'if (!ready) {\n            if (fixedRecipient)' in ui and 'Open in default messaging app' in ui and 'externalSms(' not in shortcut and 'Allow SMS permissions' in ui,
    'Contact list has a visible text bubble for valid numbers': 'if (textableNumbers.isNotEmpty()) FilledTonalIconButton' in contacts and 'Icon(Icons.Default.Message, "Text ${contact.name}")' in contacts,
    'Single-number contact shortcut directly opens that number': 'if (textableNumbers.size == 1) onText(textableNumbers.single().number)' in contacts,
    'Multiple contact numbers require an explicit choice': 'else textContactId = contact.id' in contacts and 'textableNumbers.forEach { phone ->' in contacts and 'textContactId = null\n                                onText(phone.number)' in contacts,
    'Contact detail text also uses shared handler and validates destination': 'OutlinedButton(enabled = smsDestination(phone.number) != null, onClick = { onDismiss(); onText(phone.number) })' in contacts,
    'New Message button remains an explicit inbox-only action': 'if (inInbox && selectedThreads.isEmpty()) FilledTonalIconButton' in ui and 'fixedRecipient = false; composing = true' in ui,
}
for label, ok in checks.items():
    assert ok, label
    print('PASS:', label)
print(f'{len(checks)} fixed-recipient conversation source checks passed')
