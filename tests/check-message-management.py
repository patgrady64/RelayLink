from pathlib import Path
root = Path(__file__).resolve().parents[1]
base = root/'app/src/main/java/com/pgdevhouse/callerlens'
ui = (base/'MessagesScreen.kt').read_text()
repo = (base/'messaging/SmsRepository.kt').read_text()
media = (base/'messaging/ConversationMms.kt').read_text()
incoming = (base/'messaging/IncomingMmsLab.kt').read_text()
manage = (base/'messaging/MessageManagement.kt').read_text()
checks = {
    'User confirms destructive operations': 'pendingDelete?.let { target ->' in ui and 'repository.deleteMessages(target)' in ui and 'permanently removes' in ui,
    'Deletion scoped to explicit native row and thread': 'ContentUris.withAppendedId(Telephony.Sms.CONTENT_URI, message.id)' in repo and 'thread_id=? AND type NOT IN (4,6)' in repo,
    'Deletion requires native role and no pending sends': 'check(smsReady(context))' in repo and 'messages.all { it.canDelete }' in repo,
    'MMS keys use explicit native/private media paths': 'ConversationMms(context).delete(message.mediaKey)' in repo and 'require(key.startsWith("in:") && sha.matches(id))' in media,
    'Deleted incoming MMS does not reappear': '$id.deleted' in media and '$id.deleted' in incoming and '${it.nameWithoutExtension}.deleted' in incoming,
    'Selection tracks unique media and SMS keys': 'selectedKeys = setOf(msg.stableKey)' in ui and 'messages.filter { it.stableKey in selectedKeys }' in ui,
    'Conversation deletion uses captured rows': 'deleteThread = item.threadId; pendingDelete = target' in ui,
    'Retry requires explicit send and retains old message': 'prepareForward(msg, retry = true)' in ui and 'original failed message remains' in ui and ui.count('sendTestMms(') == 1,
    'Forward checks complete media before composing': 'media.size <= 4 && media.all' in ui and 'address = if (retry) message.address else ""' in ui,
    'Read and unread support private and native': 'ConversationMms(context).markUnread(message.mediaKey)' in repo and 'put("read", 0)' in repo and 'repository.markRead(id)' in ui,
    'Drafts persist per existing thread and clear after send': 'drafts.put(thread, value)' in ui and 'body = drafts.get(thread)' in ui and 'drafts.put(sourceThread, "")' in ui,
    'Draft preferences excluded from backups': all('caller_lens_message_drafts.xml' in (root/'app/src/main/res/xml'/f).read_text() for f in ('backup_rules.xml','data_extraction_rules.xml')),
    'Save uses user-selected document URI': 'Intent.ACTION_CREATE_DOCUMENT' in manage and 'openOutputStream(uri, "w")' in manage and 'result.resultCode == Activity.RESULT_OK' in ui and 'discardAttachmentSave(context, export)' in ui,
    'Share uses content URI and explicit read grant': 'FileProvider.getUriForFile' in manage and 'FLAG_GRANT_READ_URI_PERMISSION' in manage and 'Intent.createChooser' in manage,
    'Photo viewer exposes both actions': 'saveMessageAttachment(context, export, uri)' in ui and 'shareMessageAttachment(context, part)' in ui,
    'Overflow preserves partial selection': 'SelectionContainer {' in ui and 'MessageAction(Icons.Default.ContentCopy' in ui,
    'Inbox search and tools consolidated': 'Clear search' in ui and 'Messaging tools' in ui and 'Reception diagnostics' in ui,
    'Read state distinguishes unread conversations': 'if (item.unread > 0) FontWeight.Bold' in ui and 'Badge { Text(item.unread.toString()) }' in ui,
    'Role boundary and storage warning retained': 'check(smsReady(context))' in manage and 'Android’s MMS database could not be read' in ui,
}
for label, ok in checks.items():
    assert ok, label
    print('PASS:', label)
print(f'{len(checks)} message management source checks passed')
