# RelayLink v0.6.5 — Device testing checklist

**Build 26 · December 18, 2026 · Intelligent Spam Protection**

Use the same Google Voice test number you already have, and a controlled test SIM/device. RelayLink native SMS is still a debug-only development preview; carrier MMS/group MMS are experimental, and RCS is not supported. Keep your normal SMS app installed. Do not uninstall RelayLink or clear app data just to update. Install over the old project with the same signing key. Carrier messaging fees may apply.

## 1. Build and baseline

- [ ] Android Studio: open the extracted RelayLink folder, let Gradle sync, and Build > Make Project. Run on your phone. If there is a compile error, send the first error with file, line, and column.
- [ ] Settings/About or Reception diagnostics reports **0.6.5 (build 26)**. Check default Phone and SMS roles and SMS/contacts/notification permissions.
- [ ] Existing contacts, call history, SMS, photos, pinned/favorite/archive/mute preferences and drafts are still present.
- [ ] Send a normal test SMS from RelayLink to Google Voice. Reply with "Hello from Google Voice." It appears in regular Messages and generates an ordinary notification when RelayLink is in the background.
- [ ] Keep mobile data available for MMS. Do not make changes to important real conversations during tests.

## 2. v0.6.5 — Protection Center and spam warnings

Test with your own Google Voice number, with no existing Android block, no manual spam label, no trust rule and no saved contact for that number **for the automatic filtering tests**. Temporarily remove only a test contact if needed; restore it later. If Google Voice or your carrier prevents a test message from arriving, inspect Reception diagnostics first; do not assume the app received it.

- [ ] Settings > Protection Center opens. Also open it from Messages > three-dot menu. Protection / Senders / Activity tabs all work.
- [ ] Automatic warnings are on by default; filtering is OFF by default. **Balanced** sensitivity is selected.
- [ ] From Google Voice, send this inert example (do not open any link): `URGENT final notice: unpaid toll. Pay now at http://toll-check.example`
- [ ] It remains in normal Messages in warning-only mode; notification says "Possible spam" and includes actual preview. Open the conversation and verify visible risk label and reasons (link, pressure, payment, impersonation). Activity records a Warning without copying message text.
- [ ] Send a plain HTTPS link or ordinary chat: it is not flagged just because a link exists.
- [ ] Change sensitivity to Conservative, Balanced, Sensitive; return to Balanced. Close/reopen app and confirm preference persists. A borderline example `You won! https://example.com` should flag only in Sensitive, not Conservative or Balanced.
- [ ] Turn warnings off, send test scam again; notification and conversation appear normally. Turn warnings back on.
- [ ] Enable **Filter suspicious messages**, leaving Balanced selected. Send the inert toll example again from the unknown test number. No normal message notification should appear; Messages > Spam shows the conversation, with the exact message and reason still saved. Normal All/Unread/Favorites/Archived/search should not show that quarantined conversation.
- [ ] While still in Spam, send a normal message from the same test number. It clears the automatic review flag and reappears in its normal organization location (Archived if already archived). The prior suspicious message still exists.
- [ ] Send the toll example again to cause review, then send a fictional verification code: `Your verification code is 654321. Do not share it.` The new message is not auto-filtered. Verify normal notification and history. Never send a real code for testing.
- [ ] Quarantine again; open Spam, tap Review > **Mark safe & trust sender**. Conversation returns to its prior folder. Send the toll example again: the trusted sender bypasses automatic warnings and filtering.
- [ ] In Protection Center > Senders, remove trust; send the sample again with filtering on. It can be reviewed again.
- [ ] Turn filtering off; automated reviews immediately return to normal. Turning it on again must not re-quarantine old messages without a new suspicious receipt.
- [ ] Add the test number to contacts and send the toll example with filtering on. It can warn but must not be automatically moved or muted. If contact permission is absent, automatic review must fail open too.
- [ ] From a direct conversation's ⋮ menu, select Spam & blocking > Mark as spam. Its existing and future direct messages are retained in Spam regardless of the automatic setting. Send a normal test message: no ordinary notification is expected for an explicitly marked spam sender.
- [ ] Use Review > Mark safe & trust sender. Check restoration, prior archive/pin/favorite/mute flags, and ability to receive future notifications (unmute if muted).
- [ ] In Protection Center > Activity, verify date/sender/action/reasons; clear history and confirm messages, trusted senders and blocked numbers remain.

## 3. v0.6.5 — Shared calls and Android blocking

Explicit OS blocking is different from Spam review. **Android can discard future calls and messages from a blocked number before RelayLink receives them. They may not be recoverable in Spam.** Use only your own test number; unblock at the end. Never test an emergency number.

- [ ] With test Google Voice number marked spam (not system-blocked), place a test call from it to the phone if your setup allows. Incoming screen/notification shows "Marked spam" but still allows answering; activity records a call warning once.
- [ ] Mark the sender safe, try again; no marked-spam warning. Existing local caller identity/name and call history remain intact.
- [ ] Protection Center > Senders > manage test number > Block in Android. Read the confirmation; confirm and see the number listed as blocked. Test incoming call and SMS from your own Google Voice number. Android/carrier controls disposition; a discarded message should not appear as a saved spam review.
- [ ] Unblock in the center; verify the number is removed. Send a new normal test SMS and call again. (An old spam label/mute/trust rule is separate; clear it if necessary.)
- [ ] If you place a controlled group MMS, mark one actual sender spam via their message actions. Group remains in normal inbox and other participants remain visible. The marked sender's own message can show a warning; group notification is not suppressed by spam rules. Remove test rule after.
- [ ] System blocks need default Phone or SMS role. If you test switching roles, confirm unavailable controls don't falsely report success. Restore your usual configuration afterwards.

## 4. v0.6.4 — Conversation organization, navigation and Save As

- [ ] Pin/unpin chats; pinned chats stay above recent unpinned chats. Add/remove favorites and check Favorites filter.
- [ ] Archive/restore a test chat; verify retained history and archive filter. Open a new message from an archived conversation; it stays archived until restore.
- [ ] Mute a test conversation, send incoming text, confirm it is saved/unread but no notification. Unmute and verify notification returns.
- [ ] Swipe on normal inbox to mark read and archive; no deletion. Select several disposable test conversations, check bulk mark read/archive/restore. Cancel a bulk delete and verify nothing changed; optionally confirm only on throwaway test chats.
- [ ] Search by name, formatted number, exact body word and attachment type/photo filename. Tap an older search result and verify it jumps to that actual message, not the newest one; matching text highlights. This checks the earlier compile/navigation hotfix.
- [ ] In a conversation, tap Search and use previous/next match arrows. Close search; normal message selection remains possible.
- [ ] Open Conversation details; verify pin/favorite/mute/archive values and participant names. Open Shared media and tap a photo.
- [ ] Open a photo > Save icon. Android file explorer must appear, allow destination and filename choice (e.g. Downloads and a fresh filename), then confirm. Check actual photo in the chosen folder in My Files/Files.
- [ ] Cancel a second Save As; no new file should be created, photo viewer remains available. Save as a different filename. Share photo separately.
- [ ] Close/reopen RelayLink; settings, messages, photos and drafts stay saved.

## 5. v0.6.3 — Native MMS, group messaging and notifications

- [ ] Send SMS and long multipart SMS to Google Voice, verify actual receiver content and Sent/Delivered status (Delivered requires carrier delivery reports; may be unavailable).
- [ ] Send photo only and text + photo from RelayLink. Receive photo only and text + photo from Google Voice. Verify actual receipt, captions, correct sender, regular conversation history and no duplicate MMS after reopening.
- [ ] Attach 2–4 small pictures with +, remove one, send remaining; verify previews and compression. Too many/too large attachments should be rejected gracefully.
- [ ] Tap a photo; swipe between attached photos, pinch zoom, close viewer. Save As regression above.
- [ ] Background RelayLink and send incoming SMS/MMS. Notification includes content and contact name if saved; lock-screen privacy follows Android settings. Tap it -> correct conversation.
- [ ] Reply using notification action if present; verify Google Voice receives it. Mark read from notification -> unread badge clears. No duplicate or accidental send.
- [ ] Optional group: with consenting test participants, Messages > menu > Group messaging setup, enter your actual cellular number (not Google Voice). Send group MMS; verify one group thread, member names, individual sender labels, and reply to all. No guessed routing; unresolved group stays in Lab.
- [ ] Where native MMS is unsupported by the device/provider, watch for private fallback diagnostics and report them rather than assuming normal native storage.

## 6. v0.6.2–v0.6.0 — Management, names, selection and notifications

- [ ] Type a draft, switch conversations, return to draft. No message sends until explicit Send.
- [ ] Long-press text, use handles to copy only a portion; paste into an unsent draft. Use message ⋮ > Copy entire message and verify full text.
- [ ] Forward a disposable SMS/photo to your own test number; original stays unchanged. Message details displays sender/date/type. Retry an intentionally failed disposable message only if you can create one without interfering with important service.
- [ ] Use Select multiple on disposable messages, cancel deletion first; optionally delete selected test messages only. Confirm other messages remain.
- [ ] Add or rename your Google Voice contact; Messages list, conversation header and notification use contact name. Remove temporary contact rule if desired; number shows for unknown contacts.
- [ ] Send incoming text while app backgrounded; notification body is actual text, not just “Open RelayLink.”

## 7. Earlier call/contact and SMS basics

- [ ] Keypad: tap digits with contact search off: no search panel. Turn search on: correct contact suggestions. Tap backspace to delete one digit, long-press to clear all.
- [ ] Create/edit a disposable contact with number, email, address and notes; reopen to confirm values. Tap contact Call/Text and verify correct number. Cancel unsent compose.
- [ ] Recents and call insights show caller names, history, call outcomes; answer/end/mute/speaker test call; no crash.
- [ ] Messages > Lab / Reception diagnostics still open. Test simulations do not actually send. Actual SMS/MMS delivery diagnostics track successful controlled messages.
- [ ] Dark/light themes, Android Back, keyboard opening/closing, app restart, and rotation if enabled: check no clipped controls, stuck modal or missing conversation.
- [ ] End testing: unblock Google Voice, undo temporary spam/trust/mute rules, restore your test contact if needed. Return your usual SMS app to default on ordinary-use devices.

## When reporting results

Send the checklist section/step, expected vs actual result, version, phone/Android version, and any screenshot or first compiler error. For missing incoming messages, open Reception diagnostics and copy its output (avoid sharing personal contact details or real verification codes). For a missing photo, include SMS vs MMS, whether carrier data was on and whether there is a Lab capture. Do not share actual private message contents.
