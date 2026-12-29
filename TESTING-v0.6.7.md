# RelayLink v0.6.7 — Message Web Links (build 28)

Update over v0.6.6 using the same debug signing key. Rebuild the project in Android Studio; do not uninstall or clear app data. Native SMS remains a debug-only preview; native/group MMS remains experimental.

## Device checklist
- With Chrome installed and another browser as Android's default, open a test conversation containing:
  - `https://example.com/path?a=1&b=2#section`
  - `http://example.com`
  - `www.example.com`
  - `example.com`
  - A message containing two links on separate lines or in a single sentence.
  - `Visit (https://example.com/page).`
- Verify supported web links are individually underlined and tappable, the exact intended address opens in Chrome, and surrounding text is unchanged. Verify bare domains use HTTPS. Use Android Back to return to RelayLink.
- Test incoming and outgoing SMS, an MMS photo caption, and group MMS text. Verify images still open as before.
- Long-press ordinary text and a web link, select a range and copy. Tap the message action menu and Copy entire message. Confirm copied text is unchanged.
- Search for part of a link in a conversation; confirm highlighting remains visible and the link is tappable. Check light and dark themes, custom outgoing bubbles, and all text sizes.
- Test bulk message selection: links should not launch during multi-select mode. Tap the inbox search result to open the matching message, not Chrome.
- Check an email-only message and an unsupported scheme such as `rtsp://example.com/video`; they should not become web link actions.
- If Chrome is disabled/uninstalled, verify a normal Android URL handler opens the link instead. If none exists, verify that RelayLink shows a brief message and does not crash.
- Verify no page opens without tapping a link.

## Validation
Source assertions and XML parsing are run during packaging. Full compilation could not start: the Gradle 9.5.0 distribution was not cached, and the environment could not download it. The Compose link gestures, platform-specific URL matching and real Chrome launch require on-device verification. There is no rebuilt APK in this source archive.
