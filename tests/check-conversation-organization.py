from pathlib import Path
import xml.etree.ElementTree as ET
root=Path(__file__).resolve().parents[1]
base=root/'app/src/main/java/com/pgdevhouse/callerlens'
ui=(base/'MessagesScreen.kt').read_text()
org=(base/'ConversationOrganizationUI.kt').read_text()
model=(base/'messaging/MessageModel.kt').read_text()
manage=(base/'messaging/MessageManagement.kt').read_text()
native=(base/'messaging/NativeMms.kt').read_text()
overlay=(base/'messaging/ConversationMms.kt').read_text()
repo=(base/'messaging/SmsRepository.kt').read_text()
checks={
 'Organization prefs stored independently of provider': 'getSharedPreferences("caller_lens_conversations"' in manage and 'putInt("thread:$thread", flags)' in manage and 'ContentResolver' not in manage.split('internal class ConversationPreferences')[1].split('internal data class PendingAttachmentSave')[0],
 'Preferences excluded from cloud and device transfer': all('caller_lens_conversations.xml' in (root/'app/src/main/res/xml'/f).read_text() for f in ('backup_rules.xml','data_extraction_rules.xml')),
 'Pin, favorite, archive and mute flags distinct': all(x in model for x in ('val pinned: Boolean','val favorite: Boolean','val archived: Boolean','val muted: Boolean','fun flags(): Int')),
 'Pinned ordering explicit, date inside groups': 'compareByDescending<SmsConversation> { settings[it.threadId]?.pinned == true }' in model and '.thenByDescending { it.latest.date }' in model,
 'All unread favorites archived filter state wired': 'InboxFilterBar(InboxFilter.valueOf(inboxFilter))' in ui and all(x in model for x in ('InboxFilter.ALL ->','InboxFilter.UNREAD ->','InboxFilter.FAVORITES ->','InboxFilter.ARCHIVED ->')),
 'Archive is reversible and preserves records': 'it.copy(archived = archive)' in ui and 'archiveThreads(setOf(item.threadId), !flags.archived)' in ui and 'deleteMessages' not in ui.split('fun archiveThreads')[1].split('fun requestDeleteThreads')[0],
 'Muted notifications suppressed at delivery path only after role check': 'ConversationPreferences(context).get(threadId)' in repo and 'conversation.muted) return' in repo and '!saveFailed && threadId != null' in repo and 'if (!holdsSmsRole(context)) return' in repo,
 'Muting cancels an existing per-thread notification': 'ids.filter { settings(it).muted || settings(it).hidePreview }.forEach' in ui and 'NotificationManager::class.java).cancel' in ui,
 'All four preferences available in details and inbox indicators': all(x in org for x in ('"Pin conversation"','"Favorite"','"Mute notifications"','"Archive conversation"','ConversationBadges(preferences)')),
 'Swipes non-destructive and disabled during search or selection': 'ConversationSwipe(enabled = !activeSearch && !selectionMode && !managementBusy' in ui and 'SwipeToDismissBox(' in org and 'readAction()' in org and 'archiveAction()' in org and 'deleteMessages' not in org,
 'Search modes and actual media metadata': 'MessageSearchFilter.ATTACHMENTS -> row.hasAttachment' in model and 'attachmentTypes = media.map' in native and 'attachmentTypes = attachmentTypes(message.parts)' in overlay,
 'Search names, numbers, and full body or attachment terms': 'conversationName(it.address).contains(query.trim(), true)' in ui and 'it.address.contains(query.trim(), true)' in ui and 'messageMatches(it, query, mode)' in ui and 'row.body.contains(term, true)' in model,
 'Attachment-only mode can list all attachments without typing': 'mode == MessageSearchFilter.ATTACHMENTS' in ui and 'term.isEmpty() || attachmentSearchText(row).contains' in model,
 'All search may include archived results': 'searchArchive = activeSearch' in ui and 'InboxFilter.ALL -> !state.archived || searchArchive' in model,
 'Conversation opener supports ordinary and search-result navigation': 'fun openConversation(item: SmsConversation, message: SmsRow? = null, search: String = "")' in ui and 'else openConversation(item)' in ui and 'clearThreadSearch()' in ui.split('fun openConversation(')[1].split('fun updateBody')[0] and 'threadQuery = search' in ui.split('fun openConversation(')[1].split('fun updateBody')[0] and 'jumpTo(message)' in ui.split('fun openConversation(')[1].split('fun updateBody')[0],
 'Results use stable message key and exact jump': 'openConversation(item, message, query.trim())' in ui and 'jumpTarget = message.stableKey' in ui and 'state.scrollToItem(index)' in ui,
 'Matching text highlighted, partial selection retained': 'searchMatchRanges(value, query)' in org and 'addStyle(SpanStyle(' in org and 'SelectionContainer {' in ui and 'Text(highlightedMessage(body, query,' in ui,
 'Thread search has directional match navigation': 'Search this conversation' in ui and 'Previous matching message' in ui and 'Next matching message' in ui and 'threadMatches' in ui,
 'Multiple conversation selection uses thread ids and visible selection': 'selectedThreads = setOf(item.threadId)' in ui and 'Select all visible conversations' in ui and 'selectedThreads + visibleIds' in ui,
 'Bulk archive and mark read use selected IDs': 'archiveThreads(ids, !allArchived)' in ui and 'markThreadsRead(ids)' in ui,
 'Bulk destructive operation captures only selected IDs and asks confirmation': 'rows.filter { it.threadId in ids }' in ui and 'deleteThreads = ids' in ui and 'repository.deleteMessages(target)' in ui and 'permanently removes' in ui,
 'Pending rows block bulk deletion and new messages keep thread settings': 'target.any { !it.canDelete }' in ui and 'wholeThreads.filterNot { it in remaining }' in ui,
 'Shared gallery shows photo messages with lazy loading and same viewer': 'messages.filter { it.hasPhoto }' in org and 'LazyColumn(' in org and 'ConversationMms(context).parts' in org and 'SharedMediaDialog(' in ui and 'expandedImages = images' in ui,
 'Photo save launches file picker with actual MIME/name': 'Intent(Intent.ACTION_CREATE_DOCUMENT)' in manage and 'type = save.mime' in manage and 'putExtra(Intent.EXTRA_TITLE, save.filename)' in manage and 'addCategory(Intent.CATEGORY_OPENABLE)' in manage and 'savePicker.launch(attachmentSaveIntent(save))' in ui,
 'No fixed destination or added external storage permission': 'MediaStore' not in manage and 'Pictures/DialSpace' not in ui and not any('WRITE_EXTERNAL_STORAGE' in (root/'app/src'/variant/'AndroidManifest.xml').read_text() for variant in ('main','debug')),
 'Staging in private cache with bound and lifecycle-safe token': 'context.cacheDir, "message-exports"' in manage and 'require(part.bytes.size in 1..(5 * 1024 * 1024))' in manage and 'var pendingSave by rememberSaveable' in ui,
 'Save only writes chosen content URI after RESULT_OK': 'result.resultCode == Activity.RESULT_OK && uri != null' in ui and 'saveMessageAttachment(context, export, uri)' in ui and 'require(uri.scheme == "content")' in manage and 'openOutputStream(uri, "w")' in manage,
 'Picker cancellation and failure clean staged data, no arbitrary delete': 'else if (export != null) {\n            discardAttachmentSave(context, export)' in ui and 'finally {\n                    discardAttachmentSave(context, export)' in ui and 'resolver.delete(uri' not in manage,
 'Photo success surfaced only after write': ui.index('saveMessageAttachment(context, export, uri)') < ui.index('Photo saved to your selected location.'),
 'Save preserves viewer and share remains explicit': 'IconButton(onClick = { onSave(photos[pager.currentPage]) })' in ui and 'shareMessageAttachment(context, part)' in ui,
}
for label,ok in checks.items():
    assert ok,label
    print('PASS:',label)
print(f'{len(checks)} conversation organization and Save As source checks passed')
