"""Source-level regression checks; Compose/device behavior needs Android testing."""
from pathlib import Path

root = Path(__file__).resolve().parents[1]
s = (root / 'app/src/main/java/com/pgdevhouse/callerlens/MainActivity.kt').read_text()
keypad = s.split('if (selectedTab == HomeTab.KEYPAD) item {', 1)[1].split('if (selectedTab == HomeTab.RECENTS)', 1)[0]
checks = {
    'Search defaults off': 'getBoolean(KEYPAD_SEARCH_KEY, false)' in s,
    'Switch is bound to search state': 'checked = keypadSearchEnabled' in keypad,
    'Switch persists choice': 'putBoolean(KEYPAD_SEARCH_KEY, enabled).apply()' in keypad,
    'Contact loading gated by search or explicit speed dial': 'selectedTab == HomeTab.KEYPAD && (keypadSearchEnabled || speedKey != null)' in s and 'if (needsKeypadContacts && hasPermission' in s,
    'Search matches gated and below dialer': keypad.index('DialerCard(') < keypad.index('if (keypadSearchEnabled && dialNumber.isNotBlank())') < keypad.index('DialSuggestions(') and s.count('DialSuggestions(') == 1,
    'Switch leaves entered number unchanged': 'dialNumber' not in keypad.split('onCheckedChange = { enabled ->', 1)[1].split('},', 1)[0],
    'Call and digit input unchanged': 'onCall = { callNumber(dialNumber) }' in keypad and 'onDigit = { dialNumber += it }' in keypad,
    'Hold-to-clear retained': 'onClearNumber = { dialNumber = "" }' in keypad and 'onLongClick = onClearNumber' in s,
    'Phone keyboard requested': 'KeyboardOptions(keyboardType = KeyboardType.Phone)' in s,
    'Explicit lookup still available': 'PublicNumberSearch(dialNumber)' in keypad,
    'Explicit speed dial still available': 'SpeedDialDialog(key,speedStore,keypadContacts' in s,
}
for name, ok in checks.items():
    assert ok, name
    print('PASS:', name)
print(f'{len(checks)} source checks passed')
