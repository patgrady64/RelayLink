from pathlib import Path
import xml.etree.ElementTree as ET
root = Path(__file__).resolve().parents[1]
base = root/'app/src/main/java/com/pgdevhouse/callerlens'
main = (base/'MainActivity.kt').read_text()
ui = (base/'MessagesScreen.kt').read_text()
repo = (base/'messaging/SmsRepository.kt').read_text()
receivers = (base/'messaging/SmsReceivers.kt').read_text()
contact = (base/'ContactsScreen.kt').read_text()
manifest = ET.parse(root/'app/src/main/AndroidManifest.xml').getroot()
debug = ET.parse(root/'app/src/debug/AndroidManifest.xml').getroot()
a = '{http://schemas.android.com/apk/res/android}'
perms = lambda x: {e.get(a+'name') for e in x.findall('uses-permission')}
sms = {'android.permission.'+p for p in ('READ_SMS','SEND_SMS','RECEIVE_SMS','RECEIVE_MMS','RECEIVE_WAP_PUSH')}
checks = {
    'Restricted SMS permissions declared once in shared manifest': sms <= perms(manifest) and not (perms(debug)&sms),
    'Explicit role request after warning': 'if (warning) AlertDialog' in ui and 'createRequestRoleIntent(RoleManager.ROLE_SMS)' in ui and 'incoming MMS may be lost' in ui,
    'Runtime permission request checks role': 'if (holdsSmsRole(context)) permissionRequest.launch(smsPermissions)' in ui,
    'Read and send both require default role and grants': repo.count('check(smsReady(context))') >= 3 and 'holdsSmsRole(context) && smsPermissions.all' in repo,
    'Native role available in both builds, lab debug only': 'FLAG_DEBUGGABLE' not in repo.split('fun nativeSmsBuild')[1].split('internal fun smsReady')[0] and 'messagingLabAvailable(context)' in ui and 'FLAG_DEBUGGABLE' in repo,
    'Safe external default messaging handoff': 'pkg == context.packageName' in repo and 'setPackage(pkg)' in repo and 'Continue in messaging app' in ui,
    'SMS delivery protected': manifest.find(".//receiver[@"+a+"name='.messaging.IncomingSmsReceiver']").get(a+'permission') == 'android.permission.BROADCAST_SMS',
    'Sent result receiver private': manifest.find(".//receiver[@"+a+"name='.messaging.SmsSentReceiver']").get(a+'exported') == 'false',
    'MMS warning instead of false support': 'MMS needs attention' in repo and 'MmsNoticeReceiver' in receivers and 'Carrier compatibility varies' in ui,
    'Incoming messages persisted before notification': receivers.index('resolver.insert') < receivers.index('smsNotification(context, thread, sender = address, preview = smsPreview(body), analysisText = body)') if 'resolver.insert' in receivers else receivers.index('contentResolver.insert') < receivers.index('smsNotification(context, thread, sender = address, preview = smsPreview(body), analysisText = body)'),
    'Explicit send and multipart callbacks': 'sendTextMessage' in repo and 'sendMultipartTextMessage' in repo and 'FLAG_IMMUTABLE' in repo,
    'No auto-send from external compose request': 'handleMessageIntent(intent)' in main and 'MessagesScreen(' in main and 'sendNow(' not in main,
    'Contact and keypad text actions wired': 'onDismiss(); onText(phone.number)' in contact and 'openText(dialNumber)' in main,
    'Voicemail retained': 'selectedTab = HomeTab.VOICEMAIL' in main and 'VoicemailScreen(' in main,
    'Provider observer removed on disposal': 'unregisterContentObserver(observer)' in ui,
    'Message preview private with redacted public version': 'setVisibility(NotificationCompat.VISIBILITY_PRIVATE).setPublicVersion(publicVersion)' in repo and '.setContentTitle("RelayLink").setContentText("New message")' in repo,
}
for label, ok in checks.items():
    assert ok, label
    print('PASS:', label)
print(f'{len(checks)} messaging source checks passed')
