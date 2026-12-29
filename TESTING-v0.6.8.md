# RelayLink v0.6.8 — Recent call texting and conversation history

## Local verification
- Run all source checks: `for test in tests/check-*.py; do python3 "$test" || exit 1; done`.
- Run added message logic checks when Kotlin is available: `bash tests/run-message-model.sh`.
- Build: `./gradlew :app:assembleDebug`.
- In the delivery environment, all Python source/palette checks passed; Kotlin CLI was absent and Gradle 9.5.0 could not download (network/host resolution failure). Device behavior and Android compilation were not verified.

## On-device regression checklist (test phone/test SIM for native SMS)
1. Have an existing SMS conversation with a number that appears in Recents. Tap the message bubble, not the handset. Verify Messages opens the existing thread and shows prior inbound and outbound messages with the latest at the bottom.
2. Repeat from Caller insights, Contacts > Text and Keypad > Text this number. Repeat after an app cold start, or when the SMS/MMS provider is slow. The composer should indicate lookup in progress, and should not permit an early send.
3. Enter the same number in an alternate valid national/international format. Verify the same thread is selected, not a matching suffix from another number. Verify archived or spam-review threads still open with their organization/warnings.
4. Tap the message bubble for a previously unmessaged number. Verify the new-message screen contains the correct recipient. No message is sent until Send is explicitly tapped.
5. From Messages > New message, type a known number. Verify earlier messages appear in the inline list. Tap Open existing conversation or keyboard Done to see the full thread, including MMS media. Add another recipient instead and verify the direct-history preview disappears and group composition stays available.
6. Leave an unsent draft in a conversation. Reopen from a shortcut; verify it returns. Open an SMS deep link with prefilled text while a draft exists; both texts should be retained for review before sending. In the composer, attached photos should stay attached when opening the matching thread.
7. Verify numbers that appear only inside group MMS do not open a group conversation for a one-to-one request. Confirm existing group thread and exact recipient-set verification still work.
8. Verify Call back and Add to contacts still work. Private/unknown calls must not have a message bubble.
9. With another SMS app as default, verify each text shortcut opens the indicated recipient in that app, without requesting extra permissions or changing the default role. Test the app's behavior for existing and new threads.
10. Repeat notification taps, Spam review, message search, and Chrome web-link opening to verify previous functionality.
