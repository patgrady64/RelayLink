# RelayLink v0.6.10 — Direct conversation shortcuts

## On-device checks (test phone or test SIM for native SMS)
1. From Recents > All calls, tap the text bubble beside a number with SMS history. Verify that the header is the contact/number and the full existing conversation appears directly, without the New message screen or recipient entry fields.
2. Repeat from Caller insights, Contacts list, contact details, and Keypad. Verify formatting variations of the same phone number open the same direct thread. A number in a group conversation must not open that group.
3. Tap the text shortcut for a number with no history. Verify the normal conversation header, no message bubbles, "No messages yet", and the usual message field and attachment button at the bottom. Do not send anything; return to the inbox and verify no new empty conversation or message was created.
4. Send the first test text to that number. Verify the same conversation view shows the outgoing message and the thread appears in the inbox. Alternatively, receive the first text while the empty conversation is open and verify the incoming message appears without reopening the screen.
5. Repeat after opening New message in Messages and navigating to Recents/Contacts. Verify that tapping a shortcut does not flash the old composer. New message in the inbox should still show its editable recipient and group-composition fields when explicitly tapped.
6. With one saved textable contact number, tap its new message bubble and verify direct opening. With several numbers, verify a chooser with labeled phone numbers; cancel, retry, and select one. Verify only the chosen number's conversation opens. A contact without a textable number must have no text bubble.
7. Verify slow provider loads show progress rather than a false empty history, read failures are retryable, and an SMS role/permission gap offers setup or explicit opening of the default messaging app. Grant access and verify history loads on the same fixed-recipient view.
8. Existing conversation drafts, unread marks, media, spam warnings, message actions, phone shortcut, Android default-app settings, and Chrome links should continue to work. Verify back returns to the inbox for both existing and empty threads.

## Validation
- All 361 existing and new Python source/palette checks passed across 18 suites.
- Run them with `for test in tests/check-*.py; do python3 "$test" || exit 1; done`.
- Full Android compilation and phone behavior remain unverified in this environment because the Gradle distribution download is inaccessible.
