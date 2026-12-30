from pathlib import Path
import xml.etree.ElementTree as ET

root = Path(__file__).resolve().parents[1]
base = root / 'app/src/main/java/com/pgdevhouse/callerlens'
settings = (base / 'DialSpaceSettings.kt').read_text()
main = (base / 'MainActivity.kt').read_text()
repo = (base / 'messaging/SmsRepository.kt').read_text()
home = settings.split('SettingsSection.HOME -> {')[1].split('SettingsSection.APPEARANCE ->')[0]
calling = settings.split('SettingsSection.CALLING -> {')[1].split('SettingsSection.MESSAGING ->')[0]
messaging = settings.split('SettingsSection.MESSAGING -> {')[1].split('SettingsSection.NOTIFICATIONS ->')[0]
debug = ET.parse(root / 'app/src/debug/AndroidManifest.xml').getroot()
release = ET.parse(root / 'app/src/main/AndroidManifest.xml').getroot()
a = '{http://schemas.android.com/apk/res/android}'
sms_permissions = {'android.permission.' + p for p in ('READ_SMS','SEND_SMS','RECEIVE_SMS','RECEIVE_MMS','RECEIVE_WAP_PUSH')}
permissions = lambda manifest: {el.get(a+'name') for el in manifest.findall('uses-permission')}
checks = {
    'Both roles appear directly on Settings home, above other settings': 'Text("Default apps"' in home and home.index('DefaultAppRow(Icons.Default.Phone') < home.index('SettingsSection.APPEARANCE') and 'SmsDefaultSetting(nativeSmsAvailable, smsRoleAvailable, defaultSms, smsAccessReady' in home,
    'Both role controls remain available from their dedicated subpages': 'DefaultAppRow(Icons.Default.Phone' in calling and 'SmsDefaultSetting(nativeSmsAvailable, smsRoleAvailable, defaultSms, smsAccessReady' in messaging,
    'Phone uses Android role request and checks role availability': 'roleManager.isRoleAvailable(RoleManager.ROLE_DIALER) && !roleManager.isRoleHeld(RoleManager.ROLE_DIALER)' in main and 'roleLauncher.launch(roleManager.createRequestRoleIntent(RoleManager.ROLE_DIALER))' in main,
    'SMS requests Android role explicitly after confirmation': 'if (smsWarning)' in settings and 'smsRoleLauncher.launch(roleManager.createRequestRoleIntent(RoleManager.ROLE_SMS))' in settings and 'Continue to Android' in settings,
    'SMS warning still describes lost MMS and unsupported RCS': 'incoming MMS may be lost' in settings and 'RCS is unsupported' in settings,
    'Cancelled SMS warning never launches role chooser': 'onDismissRequest = { smsWarning = false }' in settings and 'dismissButton = { TextButton(onClick = { smsWarning = false })' in settings,
    'SMS role and permissions refreshed on result and resume': 'val smsRoleLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {\n        refreshSmsAccess()' in settings and 'val smsPermissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {\n        refreshSmsAccess()' in settings and 'if (event == Lifecycle.Event.ON_RESUME) refreshSmsAccess()' in settings,
    'UI uses actual Android role state rather than assuming approval': 'defaultSms = holdsSmsRole(context)' in settings and 'smsAccessReady = smsReady(context)' in settings and 'defaultDialer = holdsDialerRole(context)' in main,
    'Actual default state has a check and non-default has a set button': 'if (isDefault)' in settings and 'Icons.Default.CheckCircle' in settings and 'Text("Set default")' in settings,
    'Permissions can be requested separately only while role held': 'if (isDefault && !ready)' in settings and 'if (holdsSmsRole(context)) smsPermissionLauncher.launch(smsPermissions)' in settings,
    'Phone and SMS roles unavailable are represented without requesting them': 'if (phoneRoleAvailable && !defaultDialer) onDefaultPhone else null' in settings and 'if (nativeAvailable && roleAvailable && !isDefault) onMakeDefault else null' in settings,
    'Both variants support messaging with explicit Android SMS role': 'isRoleHeld(RoleManager.ROLE_SMS)' in repo and 'holdsSmsRole(context) && smsPermissions.all' in repo and sms_permissions <= permissions(release) and not (permissions(debug) & sms_permissions),
    'Android defaults management is available for reversing a choice': 'Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS' in settings and 'Manage Android defaults' in home,
    'Role observer removed when leaving settings': 'onDispose { lifecycle.lifecycle.removeObserver(observer) }' in settings,
}
for label, ok in checks.items():
    assert ok, label
    print('PASS:', label)
print(f'{len(checks)} default-app settings source checks passed')
