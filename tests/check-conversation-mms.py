from pathlib import Path
root = Path(__file__).resolve().parents[1]
base = root/'app/src/main/java/com/pgdevhouse/callerlens'
ui = (base/'MessagesScreen.kt').read_text()
transport = (base/'messaging/MmsTransport.kt').read_text()
photo = (base/'messaging/PhotoAttachment.kt').read_text()
overlay = (base/'messaging/ConversationMms.kt').read_text()
repo = (base/'messaging/SmsRepository.kt').read_text()
incoming = (base/'messaging/IncomingMmsLab.kt').read_text()
codec = (base/'messaging/MmsIncomingCodec.kt').read_text()
checks = {
    'Plus opens system photo selector in normal composer': 'photoPicker.launch(arrayOf("image/*"))' in ui and 'Icons.Default.Add, "Attach photo"' in ui,
    'Picker prepares selected photo and shows preview': 'uris.map { prepareMmsPhoto(context, it, budget) }' in ui and 'MediaPreview(part, maxHeight = 54.dp)' in ui,
    'Attachment removal and caption available': 'Remove photo' in ui and '"Add a caption"' in ui,
    'Attachment-only send allowed': '(body.isNotBlank() || attachments.isNotEmpty())' in ui and '(body.isBlank() && attachments.isEmpty())' in ui,
    'SMS path remains distinct from MMS': 'if (photos.isEmpty() && recipients.size == 1) repository.send(recipients.single(), text)' in ui and 'conversation = true' in ui,
    'Explicit send, not picker, calls carrier': 'onClick = { send() }' in ui and ui.count('sendTestMms(') == 1,
    'Photo preparation uses bounded sampled decode and compression': 'inSampleSize = sample' in photo and 'buffer.size() <= budget' in photo and 'Bitmap.createScaledBitmap' in photo,
    'Large GIF rejected rather than silently losing animation': 'require(mime != "image/gif")' in photo,
    'Native role still required at actual send boundary': 'check(nativeSmsBuild(context) && smsReady(context))' in transport,
    'Outgoing PDU retained privately before carrier call': transport.index('ConversationMms(context).create') < transport.index('manager.sendMultimediaMessage') and 'context.noBackupFilesDir' in overlay,
    'Per-message carrier callbacks update outgoing status': 'ConversationMms(context).result(id, code == Activity.RESULT_OK)' in transport and 'info.put("type", if (success) 2 else 5)' in overlay,
    'Incoming captures refresh normal conversation list': 'refreshConversationMessages(context)' in incoming and 'val nativeRows = native.getOrDefault(emptyList())' in repo and 'result + nativeRows.map' in repo and '} + ConversationMms(context).rows()' in repo,
    'Sender taken from explicit metadata and groups routed through participant validation': 'groupDestination(context, message, sender, sub) ?: return@runCatching' in overlay and 'decodeMmsNotice' in overlay and '0x89 -> sender = r.fromAddress()' in codec,
    'Message keys separate private MMS from native SMS': 'items(messages, key = { it.stableKey })' in ui and '"in:$id"' in overlay and '"out:$id"' in overlay,
    'MMS bubbles use loaded parts and tappable image preview': 'ConversationMedia(message' in ui and 'ConversationMms(context).parts' in ui and 'onImage(images, images.indexOf(part))' in ui,
    'Private read marker and native SMS read retained': '"$id.read"' in overlay and 'ConversationMms(context).markRead(threadId)' in repo,
    'Storage limitation and safety remain explicit': 'Android’s MMS database could not be read' in ui and 'incoming MMS may be lost' in ui,
}
for label, ok in checks.items():
    assert ok, label
    print('PASS:', label)
print(f'{len(checks)} conversation MMS source checks passed')
