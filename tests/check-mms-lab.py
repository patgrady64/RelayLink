from pathlib import Path
import xml.etree.ElementTree as ET
root=Path(__file__).resolve().parents[1]
base=root/'app/src/main/java/com/pgdevhouse/callerlens'
lab=(base/'MessagingLab.kt').read_text(); ui=(base/'MessagesScreen.kt').read_text(); transport=(base/'messaging/MmsTransport.kt').read_text()
a='{http://schemas.android.com/apk/res/android}'
debug=ET.parse(root/'app/src/debug/AndroidManifest.xml').getroot(); main=ET.parse(root/'app/src/main/AndroidManifest.xml').getroot()
provider=main.find('.//provider'); result=main.find(f".//receiver[@{a}name='.messaging.MmsTestResultReceiver']")
checks={
'Lab opens without SMS role': 'inInbox && nativeSmsBuild(context)' in ui and 'lab = true' in ui and 'MessagingLab(onClose' in ui,
'Simulation does not call transport': 'sendTestMms' not in lab[lab.index('Button(enabled = canSend,'):lab.index('HorizontalDivider()')],
'Lab data kept in memory': 'mutableStateOf(emptyList<LabBubble>())' in lab and 'history = (history + LabBubble' in lab,
'Actual carrier send explicit confirmation': 'if (confirm) AlertDialog' in lab and 'Send real MMS' in lab and lab.count('sendTestMms(')==1,
'Role checked at transport boundary': 'check(nativeSmsBuild(context) && smsReady(context))' in transport,
'Carrier send uses platform transport': 'manager.sendMultimediaMessage' in transport,
'Attachment read bounded': 'out.size() + n <= MMS_MAX_BYTES' in transport,
'Result receiver not exported': result is not None and result.get(a+'exported')=='false',
'Provider private with URI grants': provider.get(a+'exported')=='false' and provider.get(a+'grantUriPermissions')=='true',
'Provider shared, lab gated separately': debug.find('.//provider') is None and 'if (lab && messagingLabAvailable(context))' in ui,
'Only scoped cache directory exported': ET.parse(root/'app/src/main/res/xml/mms_test_paths.xml').getroot().find('cache-path').get('path')=='mms-test/',
'Incoming MMS limitation explicit': 'carrier interoperability and full MMS delivery reports are unfinished' in lab and 'incoming MMS may be lost' in ui,
'Carrier success not treated as delivery': 'not a delivery receipt' in transport,
'Failure retains draft': 'if (!failNext) { body = ""; media = null }' in lab,
}
for name, ok in checks.items():
    assert ok, name
    print('PASS:',name)
print(f'{len(checks)} MMS lab source checks passed')
