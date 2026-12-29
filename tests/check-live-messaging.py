from pathlib import Path
import xml.etree.ElementTree as ET
root=Path(__file__).resolve().parents[1]
base=root/'app/src/main/java/com/pgdevhouse/callerlens'
lab=(base/'MessagingLab.kt').read_text(); recv=(base/'messaging/IncomingMmsLab.kt').read_text(); sms=(base/'messaging/SmsReceivers.kt').read_text(); codec=(base/'messaging/MmsIncomingCodec.kt').read_text(); ui=(base/'MessagesScreen.kt').read_text()
a='{http://schemas.android.com/apk/res/android}'; debug=ET.parse(root/'app/src/debug/AndroidManifest.xml').getroot(); main=ET.parse(root/'app/src/main/AndroidManifest.xml').getroot()
checks={
'Live SMS confirmation required': 'if (confirmSms) AlertDialog' in lab and lab.count('SmsRepository(context).send(number, text)')==1,
'Live SMS separate from simulation': 'SmsRepository' not in lab[lab.index('Button(enabled = canSend,'):lab.index('HorizontalDivider()')],
'Incoming broadcast protected': main.find(f".//receiver[@{a}name='.messaging.MmsNoticeReceiver']").get(a+'permission')=='android.permission.BROADCAST_WAP_PUSH',
'Incoming result receiver private in shared manifest': main.find(f".//receiver[@{a}name='.messaging.IncomingMmsResultReceiver']").get(a+'exported')=='false' and debug.find(f".//receiver[@{a}name='.messaging.IncomingMmsResultReceiver']") is None,
'Role checked at download boundary': 'check(nativeSmsBuild(context) && smsReady(context))' in recv,
'Carrier handles download': 'manager.downloadMultimediaMessage' in recv,
'Original notice retained before decoding': recv.index('writeBytes(raw)')<recv.index('decodeMmsNotice(raw)'),
'Bounded raw download and parse': '5L*1024*1024' in recv and 'count in 1..40' in codec,
'Native storage remains conditional': 'saved to Android’s MMS provider when possible' in lab and 'incoming MMS may be lost' in ui,
'Incoming archive private': 'context.noBackupFilesDir' in recv,
'Async callbacks always finished': 'finally { pending.finish() }' in recv and 'captureIncomingMms(context, intent)' in sms,
'User can restore normal SMS app': 'restore normal SMS app' in lab,
}
for label, ok in checks.items():
    assert ok,label
    print('PASS:',label)
print(f'{len(checks)} live messaging source checks passed')
