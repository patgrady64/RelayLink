from pathlib import Path
base = Path(__file__).resolve().parents[1] / 'app/src/main/java/com/pgdevhouse/callerlens'
ui = (base/'MessagesScreen.kt').read_text()
repo = (base/'messaging/SmsRepository.kt').read_text()
receiver = (base/'messaging/SmsReceivers.kt').read_text()
mms = (base/'messaging/IncomingMmsLab.kt').read_text()
checks = {
    'SMS bubbles use selectable text': 'if (message.mediaKey == null) SelectableMessageText(message.body' in ui,
    'MMS text parts use same selection': 'part.mime == "text/plain" -> SelectableMessageText(' in ui,
    'Native selection handles and copy toolbar': 'SelectionContainer {\n            Text(highlightedMessage(body, query,' in ui,
    'Explicit copy all is user initiated': 'MessageAction(Icons.Default.ContentCopy, "Copy entire message") { actionMessage = null; copyMessage(msg) }' in ui and 'ClipData.newPlainText("Message text", text)' in ui,
    'Image preview remains clickable': 'onImage(images, images.indexOf(part))' in ui,
    'SMS actual preview after saved': receiver.index('Saved to Android inbox') < receiver.index('smsNotification(context, thread, sender = address, preview = smsPreview(body), analysisText = body)'),
    'Expanded message preview': '.setContentTitle(title).setContentText(text).setStyle(NotificationCompat.BigTextStyle().bigText(text))' in repo,
    'Public lockscreen redacts sender and message': '.setContentTitle("RelayLink").setContentText("New message")' in repo and '.setPublicVersion(publicVersion)' in repo,
    'Notification still opens original thread': 'putExtra(MESSAGE_THREAD, threadId)' in repo and 'putExtra(OPEN_MESSAGES, true)' in repo,
    'MMS sender from decoded message or notice': 'sender = decoded.sender ?: runCatching { decodeMmsNotice' in mms,
    'Group capture never routes to guessed conversation': 'ConversationMms(context).received(id, decoded, sender, sub' in mms and 'sender == null || people == null' in mms,
    'MMS caption comes from text parts': 'preview = multimediaPreview(caption' in mms,
    'MMS notify after file saved': mms.index('atomic.finishWrite(stream)') < mms.index('smsNotification(context, thread, mms = true, sender = sender, preview = preview,') and 'replyAddress = received?.destination, analysisText = received?.text' in mms,
    'MMS uses same per-thread notification path': 'if (threadId != null && threadId > 0) 1000 + (threadId % 100000).toInt()' in repo,
    'No initial placeholder on successful download initiation': 'finally { pending.finish() }' in receiver.split('class MmsNoticeReceiver')[1].split('class RespondViaMessageService')[0],
    'Notification retains role and permission checks': 'if (!holdsSmsRole(context)) return' in repo and 'Manifest.permission.POST_NOTIFICATIONS' in repo,
    'Native MMS provider failure is visible': 'Android’s MMS database could not be read' in ui,
}
for label, ok in checks.items():
    assert ok, label
    print('PASS:', label)
print(f'{len(checks)} selection and notification source checks passed')
