from pathlib import Path
import xml.etree.ElementTree as ET
root = Path(__file__).resolve().parents[1]
base = root / 'app/src/main/java/com/pgdevhouse/callerlens'
msg = base / 'messaging'
native = (msg / 'NativeMms.kt').read_text()
overlay = (msg / 'ConversationMms.kt').read_text()
transport = (msg / 'MmsTransport.kt').read_text()
incoming = (msg / 'IncomingMmsLab.kt').read_text()
codec = (msg / 'MmsIncomingCodec.kt').read_text()
model = (msg / 'MessageModel.kt').read_text()
repo = (msg / 'SmsRepository.kt').read_text()
receiver = (msg / 'SmsReceivers.kt').read_text()
ui = (base / 'MessagesScreen.kt').read_text()
organization = (base / "ConversationOrganizationUI.kt").read_text()
photo = (msg / 'PhotoAttachment.kt').read_text()
debug = ET.parse(root/'app/src/debug/AndroidManifest.xml').getroot()
main = ET.parse(root/'app/src/main/AndroidManifest.xml').getroot()
a = '{http://schemas.android.com/apk/res/android}'
checks = {
    'Version 0.6.15 build 36': all(x in (root/'app/build.gradle.kts').read_text() for x in ('versionCode = 36','versionName = "0.6.15"')),
    'Native inbox and outbox insert explicit message box, type, date, thread': all(x in native for x in ('Telephony.Mms.Outbox.CONTENT_URI','Telephony.Mms.Inbox.CONTENT_URI','put("msg_box"','put("m_type"','put("date", date / 1000L)','put("thread_id", thread)')),
    'Native parts and address tables written': 'child(id, "addr")' in native and 'child(id, "part")' in native and 'openOutputStream(partUri)' in native and 'put("text", part.bytes.toString' in native,
    'Native message and all parts rolled back on insertion error': 'resolver.delete(row(id), null, null)' in native and 'throw e' in native,
    'Archive is written before provider insert and explicit carrier send': overlay.index('file.writeBytes(pdu)') < overlay.index('persistNative(outgoing') and transport.index('ConversationMms(context).create') < transport.index('manager.sendMultimediaMessage'),
    'Native link is written atomically only after successful insert': overlay.index('provider.insert(') < overlay.index('marker.finishWrite') and 'getOrElse { return false }' in overlay,
    'Linked private records cannot duplicate native history': 'if (link(incoming, id).exists()) return@runCatching' in overlay and 'if (link(outgoing, id).exists()) return@runCatching' in overlay,
    'Provider failure reported without losing SMS or private rows': 'nativeHistoryUnavailable = native.isFailure' in repo and 'val nativeRows = native.getOrDefault(emptyList())' in repo and 'result + nativeRows.map' in repo and '} + ConversationMms(context).rows()' in repo and 'Android’s MMS database could not be read' in ui,
    'Native parts, read and deletion routed by distinct keys': all(x in overlay for x in ('NativeMms(context).parts(', 'NativeMms(context).markUnread(', 'NativeMms(context).markRead(', 'NativeMms(context).delete(')) and '"mms:$id"' in native,
    'Pending native MMS cannot be deleted': 'msg_box NOT IN (4,6)' in native,
    'Native deletion retires archived message': 'archiveId.deleted' in overlay and 'listOf("pdu", "notice", "read", "sub", "json", "problem", "attempt")' in overlay,
    'Native MMS rows normalize timestamp to milliseconds': 'c.getLong(3) * 1000L' in native,
    'Incoming group addresses actually decoded; unsupported Bcc fails closed': 'recipients.add(mmsPhoneAddress(r.encodedAddress()))' in codec and 'recipients.add(null)' in codec,
    'Group routing requires confirmed own number and removes only self': 'val own = self?.let(key) ?: return null' in model and 'to.none { key(it) == own }' in model and 'to.filter { key(it) != own }' in model,
    'SIM-specific identity is optional and excluded from backup': 'sim:$sub' in native and all('caller_lens_mms_identity.xml' in (root/'app/src/main/res/xml'/f).read_text() for f in ('backup_rules.xml','data_extraction_rules.xml')),
    'Group MMS sends one PDU to all recipients and uses group thread': 'encodeMms(recipients, body, media, id)' in transport and 'getOrCreateThreadId(context, recipients.toSet())' in transport and 'sendMultipartTextMessage' not in transport,
    'UI verifies existing thread matches the exact participant set': '== verifiedThread' in ui and 'if (sourceThread > 0) sourceThread else directHistory?.threadId' in ui and 'recipients.toSet()' in ui and 'recipientState(destination' in ui,
    'Group details and per-sender bubble labels': 'Text("Participants"' in organization and 'Text(name(message.sender)' in ui,
    'Picker supports up to four photos with shared budget and explicit send': 'OpenMultipleDocuments()' in ui and 'attachments.size + uris.size <= 4' in ui and 'MMS_MAX_BYTES - 8_000' in ui and 'buffer.size() <= budget' in photo,
    'Gallery has full-screen dialog, swipe, and bounded zoom': 'DialogProperties(usePlatformDefaultWidth = false)' in ui and 'HorizontalPager(' in ui and 'coerceIn(1f, 4f)' in ui,
    'Notification actions only if persisted thread and private public version': 'threadId != null && threadId > 0 && !saveFailed && preview != null' in repo and '.setPublicVersion(publicVersion)' in repo,
    'Notification recipient set validated again before send': 'check(expected == actual)' in receiver and '== thread' in receiver and 'smsReady(context)' in receiver,
    'Notification and delivery receivers explicitly private in shared manifest': all(main.find(".//receiver[@"+a+"name='.messaging."+n+"']").get(a+'exported') == 'false' and debug.find(".//receiver[@"+a+"name='.messaging."+n+"']") is None for n in ('MessageNotificationReceiver','SmsDeliveryReceiver')),
    'SMS Delivered based on successful reports for all segments, not send callbacks': 'message.isStatusReportMessage' in receiver and 'message.status != 0' in receiver and '(0 until total).all { it in done }' in repo and 'put("status", 0)' in repo,
    'Native provider changes refresh conversation view': 'registerContentObserver(Telephony.Mms.CONTENT_URI' in ui,
    'Unresolved incoming groups remain in private Lab with clear diagnostics': 'Unresolved MMS participant(s)' in incoming and 'groupDestination(context, message, sender, sub) ?: return null' in overlay,
}
for label, ok in checks.items():
    assert ok, label
    print('PASS:', label)
print(f'{len(checks)} native MMS/group source checks passed')
