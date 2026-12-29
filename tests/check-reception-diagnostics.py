from pathlib import Path
import xml.etree.ElementTree as ET
root=Path(__file__).resolve().parents[1]
b=root/'app/src/main/java/com/pgdevhouse/callerlens'
r=(b/'messaging/SmsReceivers.kt').read_text(); d=(b/'messaging/ReceptionDiagnostics.kt').read_text(); ui=(b/'ReceptionDiagnosticsDialog.kt').read_text(); screen=(b/'MessagesScreen.kt').read_text(); m=(b/'messaging/IncomingMmsLab.kt').read_text()
a='{http://schemas.android.com/apk/res/android}'
debug=ET.parse(root/'app/src/debug/AndroidManifest.xml').getroot(); main=ET.parse(root/'app/src/main/AndroidManifest.xml').getroot()
probe=debug.find(f'.//receiver[@{a}name=".messaging.SmsReceptionProbe"]')
receiver=r.split('class SmsSentReceiver')[0]
checks={
'Probe debug-only and system permission protected': probe is not None and probe.get(a+'permission')=='android.permission.BROADCAST_SMS' and main.find(f'.//receiver[@{a}name=".messaging.SmsReceptionProbe"]') is None,
'Probe listens for secondary SMS broadcast': probe.find('.//action').get(a+'name')=='android.provider.Telephony.SMS_RECEIVED' and 'SMS_RECEIVED_ACTION' in d,
'Probe never inserts or notifies': 'contentResolver.insert' not in d and 'smsNotification(' not in d,
'Default receiver records delivery before role guard': receiver.index('"SMS_DELIVER"') < receiver.index('if (!holdsSmsRole'),
'Provider assigns thread before optional lookup': 'getOrCreateThreadId' not in receiver and receiver.index('contentResolver.insert') < receiver.index('contentResolver.query'),
'Provider insert errors visible': 'Failed at $stage (${e.javaClass.simpleName})' in receiver,
'No message bodies or addresses in diagnostic call arguments': all('address' not in line and 'body' not in line and 'e.message' not in line for line in r.splitlines() if 'ReceptionDiagnostics.record(' in line),
'Explicit inbox refresh': 'Text("Refresh inbox")' in screen and 'onClick = { inboxMenu = false; refreshAccess() }' in screen,
'Copy and reset available': 'Copy diagnostics' in ui and 'Reset counters' in ui and 'delay(1000)' in ui,
'Role and permissions visible': 'Default SMS package:' in d and 'smsPermissions.forEach' in d,
'MMS push and stages recorded': '"MMS push"' in r and 'Original notice retained · decoding notification' in m and 'ReceptionDiagnostics.record(context, "MMS stage", value)' in m,
'Preview limitation remains': 'incoming MMS may be lost' in screen,
}
for label,ok in checks.items():
    assert ok,label
    print('PASS:',label)
print(f'{len(checks)} reception diagnostics source checks passed')
