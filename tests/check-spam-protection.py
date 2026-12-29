from pathlib import Path
import re
import xml.etree.ElementTree as ET
root=Path(__file__).resolve().parents[1]
base=root/'app/src/main/java/com/pgdevhouse/callerlens'
def read(name): return (base/name).read_text()
ui=read('MessagesScreen.kt'); main=read('MainActivity.kt'); center=read('ProtectionScreen.kt'); settings=read('RelayLinkSettings.kt')
model=read('messaging/SpamProtectionModel.kt'); store=read('messaging/ProtectionStore.kt')
repo=read('messaging/SmsRepository.kt'); receiver=read('messaging/SmsReceivers.kt')
mms=read('messaging/IncomingMmsLab.kt'); msg=read('messaging/MessageModel.kt')
block=read('data/BlockedNumberRepository.kt'); call=read('telecom/RelayLinkInCallService.kt')
checks={
 'Default warning mode, filtering opt-in': 'val enabled: Boolean = true, val quarantine: Boolean = false' in model,
 'Rule engine bounded, local and explainable': 'body.take(16000)' in model and 'reasons += reason' in model and not re.search(r'openConnection|HttpClient|WebView|OkHttp|URL\(',model+store),
 'Three sensitivity thresholds': all(x in model for x in ('LOW("Conservative", 6)', 'BALANCED("Balanced", 4)', 'HIGH("Sensitive", 3)')),
 'Ordinary links alone are not classified as spam': 'if (links.isNotEmpty()) add(1' in model,
 'Automatic review requires known noncontact and direct phone': 'options.quarantine && direct && ordinaryPhone && contactKnown == false && !assessment.protectDelivery' in model,
 'Contact lookup fails open': 'if (!hasPermission(context, Manifest.permission.READ_CONTACTS)) return null' in store and '?.use { it.moveToFirst() }' in store,
 'Recognized codes and safety terms and incomplete inspection protected': all(x in model for x in ('verification','appointment','emergency','body.length > 16000')),
 'Manual action independent from auto, group warning only': 'if (manual && !trusted) return if (direct) ProtectionAction.REVIEW else ProtectionAction.WARN' in model,
 'Trust clears both manual and automatic state and legacy caller label': 'putString("trusted:$key", sender.trim()).remove("manual:$key")' in store and 'clearReviews(editor, key)' in store and 'JournalStore(context).setMarkedSpam(sender, false)' in store,
 'Manual spam clears trust and labels caller': 'putString("manual:$key", sender.trim()).remove("trusted:$key")' in store and 'JournalStore(context).setMarkedSpam(sender, marked)' in store,
 'Review scoped by both thread and sender': 'reviews[thread]?.takeIf { protectionKey(it.sender) == key }' in store,
 'Group recipient keys rejected and alpha IDs not normalized as phone': "raw.contains(',')" in store and '"sender:" + raw.lowercase(Locale.ROOT)' in store,
 'Disable auto restores reviews without resurrecting them': 'if (!options.enabled || !options.quarantine) strings("review:").keys.forEach { editor.remove("review:$it") }' in store,
 'Clean direct delivery clears automatic review': 'else if (direct && old != null && protectionKey(old.sender) == key) editor.remove("review:$thread")' in store,
 'SMS is saved before classification receives full body': receiver.index('Saved to Android inbox') < receiver.index('analysisText = body'),
 'MMS is saved before classification receives caption': mms.index('ConversationMms(context).received') < mms.index('val caption = parts.filter') < mms.index('smsNotification(context, thread, mms = true') and 'analysisText = received?.text' in mms,
 'Classification only for resolved saved incoming data': '!saveFailed && threadId != null && threadId > 0 && !sender.isNullOrBlank() && preview != null' in repo,
 'Group reply address must match sender for direct filtering': '!mms || (replyAddress != null && protectionKey(replyAddress) == protectionKey(sender)' in repo,
 'Failed filter write does not suppress notification': 'val saved = editor.commit()' in store and 'if (!saved && action == ProtectionAction.REVIEW) ProtectionAction.WARN' in store,
 'Review exits only notification path, not provider persistence': 'if (protection == ProtectionAction.REVIEW && !notificationSettings.reviewAlerts) return' in repo and 'deleteMessages' not in store and 'contentResolver.delete' not in store,
 'Existing mute still applied after classification': repo.index('ProtectionStore(context).received') < repo.index('conversation.muted) return'),
 'Warnings retain message body preview and private lockscreen': 'Possible spam · $originalTitle' in repo and '.setContentTitle(title).setContentText(text)' in repo and '.setPublicVersion(publicVersion)' in repo,
 'Spam filter isolated even in normal search and archive': 'if (item.threadId in spamThreads) filter == InboxFilter.SPAM' in msg and 'spamThreads = spamReasons.keys' in ui,
 'Spam review reason and stable navigation': 'protection.review(item.threadId, item.address)' in ui and 'Spam review' in ui and 'openConversation(item, message, query.trim())' in ui,
 'Group sender actions scoped to actual sender': 'protectSender = msg.sender' in ui and 'if (protectionKey(destination) != null)' in ui,
 'Settings and messages entry points and spam deep link': 'onProtection = { showProtection = true }' in main and 'ProtectionEntryCard(onClick = onProtection)' in settings and 'Text("Protection Center")' in ui and 'showSpam = true' in main and 'if (request.showSpam)' in ui,
 'Center has settings, senders, history, and controls': all(x in center for x in ('"Protection", "Senders", "Activity"','"Open Spam inbox"','"Mark safe & trust sender"','"Mark as spam"','"Unblock"')),
 'Blocking explicitly warns Android can discard future messages': 'Android may discard future calls and messages' in center and 'They will not appear in the Spam inbox' in center and 'Block in Android' in center,
 'Android block role is checked and success verified': 'RoleManager.ROLE_DIALER' in block and 'RoleManager.ROLE_SMS' in block and 'val blocked = BlockedNumberContract.isBlocked(context, number)' in block,
 'Emergency and short numbers cannot be hard-blocked': 'number.count(Char::isDigit) in 7..20' in store and '!PhoneNumberUtils.isEmergencyNumber(number)' in store,
 'System block reads fail distinguishable from empty list': 'blockedNumbersResult(): List<BlockedNumberItem>?' in block and 'result != null' in center,
 'Shared call warning and bounded once-per-call event': 'protection.callMarkedSpam(number)' in call and 'warnedCalls.add(call)' in call and 'warnedCalls.remove(call)' in call,
 'Metadata only bounded log and reversible reviews': '.take(100)' in store and '.drop(199)' in store and 'val reasons: List<String>' in store and 'val body:' not in store,
 'History clear does not clear trust or reviews': 'prefs.edit().remove("events").apply()' in store,
 'Protection preferences excluded from both backup paths': all('caller_lens_protection.xml' in (root/'app/src/main/res/xml'/name).read_text() for name in ('backup_rules.xml','data_extraction_rules.xml')),
 'No new manifest permissions': 'INTERNET' not in model+store and 'SmsManager' not in model+store,
 'Conversation opener hotfix retained': 'fun openConversation(item: SmsConversation, message: SmsRow? = null, search: String = "")' in ui,
}
for label, ok in checks.items():
    assert ok,label
    print('PASS:',label)
print(f'{len(checks)} spam protection source checks passed')
