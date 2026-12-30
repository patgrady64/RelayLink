from pathlib import Path
base = Path(__file__).resolve().parents[1] / 'app/src/main/java/com/pgdevhouse/callerlens'
ui = (base/'MessagesScreen.kt').read_text()
repo = (base/'messaging/SmsRepository.kt').read_text()
lookup = (base/'messaging/MessageContactLookup.kt').read_text()
receivers = (base/'messaging/SmsReceivers.kt').read_text()
mms = (base/'messaging/IncomingMmsLab.kt').read_text()
checks = {
    'Local platform phone lookup handles number formats': 'PhoneLookup.CONTENT_FILTER_URI, Uri.encode(number)' in lookup and 'PhoneLookup.DISPLAY_NAME' in lookup,
    'Only valid phone addresses queried': 'smsDestination(address) ?: return null' in lookup,
    'Read contacts permission checked before lookup': lookup.index('Manifest.permission.READ_CONTACTS') < lookup.index('contentResolver.query'),
    'Ambiguous results are not guessed': 'uniqueMessageContactName(names)' in lookup,
    'Missing or inaccessible contacts fall back safely': 'catch (_: Exception) { null }' in lookup,
    'Shared notification title resolves names': 'messageSenderLabel(sender, messageContactName(context, sender))' in repo,
    'SMS and MMS use shared notification function': 'sender = address, preview = smsPreview(body)' in receivers and 'sender = sender, preview = preview' in mms,
    'Inbox uses same lookup off main thread': 'withContext(Dispatchers.IO) {\n            missing.associateWith { ensureActive(); messageContactName(context, it) }' in ui,
    'Conversation header uses resolved name': 'Text(if (inConversation) conversationName(destination)' in ui,
    'Inbox uses name for display and search': 'SearchHighlightedText(conversationName(item.address)' in ui and 'conversationName(it.address).contains(query.trim(), true)' in ui,
    'Contact edits trigger refresh': 'registerContentObserver(ContactsContract.Contacts.CONTENT_URI' in ui and 'registerContentObserver(ContactsContract.Data.CONTENT_URI' in ui and 'LaunchedEffect(lookupAddresses, contactRevision, contactAccess)' in ui,
    'Revoked access hides cached names': 'if (contactAccess) contactNames[number] else null' in ui,
    'Permission can be enabled directly from inbox': 'Allow contacts to show names' in ui,
    'Header does not repeat phone number': 'else "SMS / MMS"' in ui,
    'Notification opens unchanged thread and keeps redacted public version': 'putExtra(MESSAGE_THREAD, threadId)' in repo and '.setContentTitle("DialSpace").setContentText("New message")' in repo,
}
for label, ok in checks.items():
    assert ok, label
    print('PASS:', label)
print(f'{len(checks)} message contact name source checks passed')
