"""Source-level checks for the Android components and recovery boundaries."""
from pathlib import Path
import xml.etree.ElementTree as ET

root = Path(__file__).resolve().parents[1] / 'app/src'
app = root / 'main/java/com/pgdevhouse/callerlens'
msg = app / 'messaging'
incoming = (msg / 'IncomingMmsLab.kt').read_text()
repo = (msg / 'SmsRepository.kt').read_text()
ui = (app / 'MessagesScreen.kt').read_text()
transport = (msg / 'MmsTransport.kt').read_text()
native = (msg / 'NativeMms.kt').read_text()
dialog = (app / 'MmsRecoveryDialog.kt').read_text()
manifest = ET.parse(root / 'main/AndroidManifest.xml').getroot()
debug = ET.parse(root / 'debug/AndroidManifest.xml').getroot()
a = '{http://schemas.android.com/apk/res/android}'
def schemes(tag, action):
    return {d.get(a+'scheme') for f in manifest.findall('.//'+tag+'/intent-filter')
            if action in {x.get(a+'name') for x in f.findall('action')}
            for d in f.findall('data')}
all_schemes = {'sms', 'smsto', 'mms', 'mmsto'}
retry = incoming.split('internal fun recoverMms')[1].split('private data class Received')[0]
checks = {
    'All four compose schemes in the main manifest': schemes('activity','android.intent.action.SENDTO') == all_schemes,
    'All four quick-response schemes in the main manifest': schemes('service','android.intent.action.RESPOND_VIA_MESSAGE') == all_schemes,
    'Secondary SMS probe restricted to debug': manifest.find(f".//receiver[@{a}name='.messaging.SmsReceptionProbe']") is None and debug.find(f".//receiver[@{a}name='.messaging.SmsReceptionProbe']") is not None,
    'Retry requires access and rejects stale records': all(x in retry for x in ['check(smsReady(context))', 'require(safeId(id))', '$id.deleted', '$id.native']),
    'The saved message path has no carrier download': 'importDownload(' in retry.split('} else {')[0] and 'startDownload(' not in retry.split('} else {')[0],
    'Retry binds the original notice and SIM': 'startDownload(context, id, sub, notice.readBytes())' in retry and 'require(captureKey(raw, sub) == id)' in incoming,
    'No recipient send primitive in recovery': all(x not in incoming+dialog for x in ['sendTestMms(', 'sendMultimediaMessage(', 'sendTextMessage(', 'sendNow(']),
    'Concurrent and stale attempts are guarded': 'check(!active(marker))' in incoming and 'token != marker.takeIf' in incoming and 'synchronized(transferLock)' in incoming,
    'Recovery cannot revive discarded messages': all(x in incoming for x in ['"$id.deleted" in files', '"$id.native" in files', 'id in visible']),
    'Recovery available in normal inbox': 'MmsRecoveryDialog(issues' in ui and 'Retry download' in dialog and 'Recheck saved MMS' in dialog,
    'Carrier limit evaluated before dispatch': transport.index('MMS_CONFIG_MAX_MESSAGE_SIZE') < transport.index('manager.sendMultimediaMessage('),
    'Text and picture failures reported separately': 'sendFailure(context, thread, "SMS"' in repo and 'sendFailure(context, intent.getLongExtra(MESSAGE_THREAD, -1), "MMS"' in transport,
    'Metadata batch scoped by message IDs and has single fallback': 'mid IN ($placeholders)' in native and 'require(mid in ids)' in native and 'byMessage[id] ?: runCatching { references(id) }' in native,
}
for name, passed in checks.items():
    assert passed, name
    print('PASS:', name)
