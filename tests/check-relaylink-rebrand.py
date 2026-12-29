"""Check the public identity and the legacy IDs required for in-place upgrades."""
from pathlib import Path
import xml.etree.ElementTree as ET
import re

root = Path(__file__).resolve().parents[1]
app = root / "app"
main = app / "src/main"
source = main / "java/com/pgdevhouse/callerlens"
android = "{http://schemas.android.com/apk/res/android}"
manifest = ET.parse(main / "AndroidManifest.xml").getroot()
resources = {item.attrib["name"]: item.text for item in ET.parse(main / "res/values/strings.xml").getroot()}
assert resources["app_name"] == "RelayLink"
assert resources["app_tagline"] == "Your conversations, unified."
assert manifest.find("application").attrib[android + "label"] == "@string/app_name"
assert 'rootProject.name = "RelayLink"' in (root / "settings.gradle.kts").read_text()
build = (app / "build.gradle.kts").read_text()
assert 'applicationId = "com.pgdevhouse.callerlens"' in build
assert 'namespace = "com.pgdevhouse.callerlens"' in build
assert 'versionCode = 34' in build and 'versionName = "0.6.13"' in build
assert any(s.attrib[android+"name"] == ".telecom.CallerLensInCallService"
           for s in manifest.findall("application/service"))
assert "class CallerLensInCallService : RelayLinkInCallService()" in (source / "telecom/RelayLinkInCallService.kt").read_text()
for name in ("MainActivity.kt", "RelayLinkSettings.kt"):
    assert "R.string.app_name" in (source / name).read_text()
    assert "R.string.app_tagline" in (source / name).read_text()
for path in source.rglob("*.kt"):
    # The old registered service class is retained as a compatibility bridge only.
    content = path.read_text().replace("CallerLensInCallService", "").replace("CALLERLENS-PACK-1", "")
    assert not re.search(r"CallerLens|CALLERLENS|ic_caller_lens|See beyond the ring", content), path
assert "caller_lens_settings" in (source / "data/PersonalizationStore.kt").read_text()
assert "caller_lens_sms" in (source / "messaging/SmsRepository.kt").read_text()
assert "CALLERLENS-PACK-1" in (source / "data/DeepLookup.kt").read_text()
print("RelayLink branding and in-place update identifiers verified.")
