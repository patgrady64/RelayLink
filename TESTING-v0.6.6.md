# RelayLink v0.6.6 — Testing checklist
**Personalization & App Identity · build 27 · December 18, 2026**

Install the debug build over your previous RelayLink using the same signing key. Do not uninstall or clear app storage. Native SMS remains a controlled development preview; MMS/group MMS are experimental and RCS is unsupported. Test only with your own Google Voice account, controlled device/SIM and consenting group participants. Keep your ordinary messaging app available.

## 1. Install and About

- [ ] Open the extracted RelayLink project in Android Studio, sync Gradle, Build > Make Project and run on your Galaxy S10+.
- [ ] Settings > About RelayLink displays **Version 0.6.6 · build 27**, PGDevHouse branding and logo. The number comes from the installed app, not a hardcoded display.
- [ ] Tap What's new; release notes for v0.6.6 and recent releases appear. Back returns to About.
- [ ] Tap Developer website; your browser opens https://pgdevhouse.vercel.app/. Verify the destination is correct.
- [ ] Open Privacy information and Open-source licenses. Scroll through the license text and return to About.
- [ ] Tap Copy diagnostic information and paste into an unsent scratch note; version/build, Android version, device and reception metadata appear; no private message body, phone number or photo should be copied.
- [ ] Tap Report a bug, type a throwaway description, switch diagnostics inclusion on/off, and use Copy report. Verify the report changes.
- [ ] Open email: it should prepare a draft to pgdevhouse@gmail.com, not send anything automatically. Cancel the test draft. If no email app is present, Copy report should still work.
- [ ] Confirm existing SMS, MMS/photos, contacts, drafts, pinned chats, favorites, spam/trusted rules and phone history are still present.

## 2. Settings and appearance

- [ ] Settings shows Appearance, Calling, Messaging, Notifications, Protection Center, Privacy and About; each opens the matching page or center.
- [ ] Calling: verify Keep screen on, Search contacts on keypad, Voicemail and Deep Lookup data packs remain accessible. Test direct dialing; long-press Backspace clears the keypad.
- [ ] Messaging: open Messages, and confirm the actual debug SMS role and permissions are still managed normally. Android default app settings opens.
- [ ] Privacy: open Android permissions; use notification privacy, Protection Center and Privacy information links; Back returns to the correct parent.
- [ ] Appearance: check Dark, Light and System. For System mode change Android's light/dark setting and verify RelayLink follows it.
- [ ] Test Blue, Teal, Violet, Amber and Rose accents. Verify tabs, buttons and selection controls use the current accent in both themes.
- [ ] Change outgoing message bubble color to Accent, Neutral, Mint, Lavender and Sky. Live sample and actual outgoing chat bubble should match. Incoming messages stay neutral.
- [ ] Change Small, Normal, Large and Extra large message text sizes. Verify actual SMS/MMS captions, inbox snippets, composer and the preview enlarge/shrink without blocking controls.
- [ ] Switch Compact vs Comfortable. Confirm inbox row and conversation spacing changes; buttons remain easy to tap.
- [ ] Search a message while custom bubbles are active; the actual message target and highlight still stand out. Verify long-press selection/copy.
- [ ] Reopen app; appearance choices persist. Place an ordinary controlled test call; the incoming/ongoing call screen should follow the selected theme and retain readable call controls.
- [ ] Reset appearance. Confirm original dark blue look returns, but messages, contacts, trust rules and notifications are not reset.
- [ ] Temporarily test increased Android font scale if desired; no clipped header or inaccessible controls. Restore normal afterwards.

## 3. Notification preferences

Use an unmuted, trusted or ordinary direct test conversation. Ensure RelayLink is the default debug SMS app, notification permissions are granted, and Android notification categories are allowed.

- [ ] Settings > Notifications > Text messages opens Android's actual message notification category. Make temporary sound/vibration choices; return and verify the summary reflects them. Restore your usual choice.
- [ ] Suspicious message warnings and Spam inbox alerts open their independent Android categories. Changing one should not change ordinary messages.
- [ ] With Show message previews on, receive SMS from Google Voice with RelayLink backgrounded. Verify sender name/number and actual text. Tap opens correct conversation; normal direct reply and mark read work.
- [ ] Turn Show message previews off. An old visible ordinary/warning notification should be dismissed. Receive another SMS: notification must say generic "New message" rather than showing sender or content, and direct reply should not be offered. Tap opens correct conversation. Mark read still works.
- [ ] Restore global previews on. Open a chat > ⋮ > Conversation details > Hide notification previews (or use the chat's menu). Send a test from that sender; notification remains private despite global preview on. Clear the per-chat override and test again.
- [ ] Mute chat: incoming message still persists and unread count changes, but there is no normal notification. Unmute.
- [ ] With app backgrounded, send text + photo; verify normal notification, name and body with previews on; with previews off verify generic notification. Open correct conversation and photo. Check public lock-screen display under Android's privacy setting.
- [ ] Turn Suspicious message alerts off. A warning-only suspicious message still appears in regular Messages and Protection activity; no warning notification. Ordinary messages still notify.
- [ ] Enable automatic filtering in Protection Center (for an unknown, nontrusted test number not in contacts). By default Spam inbox alerts remain off; send the inert payload below and verify Spam review without a normal alert.
- [ ] Turn Spam inbox alerts on. Send another suspicious test. The optional low-priority notification should show only generic Spam inbox review text, no sender/body or direct reply. Tap opens Spam filter. A muted chat must not generate this alert.
- [ ] Disable Spam inbox alerts or mark sender safe; confirm saved messages remain. Reset temporary labels, trust, mute and filtering preferences to your desired state.

Inert test message (do not open the link):
`URGENT final notice: unpaid toll. Pay now at http://toll-check.example`

## 4. Regression checks (previous releases)

The detailed earlier checklist is still bundled as TESTING-v0.6.5.md. Prioritize:
- [ ] Send / receive normal SMS and picture+text both directions to/from Google Voice. Photos and captions survive close/reopen.
- [ ] Use + to attach pictures and send up to four small pictures. Open image; swipe, pinch zoom and save with system file picker. Choose folder and filename; cancel without leaving unwanted file.
- [ ] Turn spam warnings/filtering on/off; verify no unexpected message deletion, safe/trusted sender restoration, contact exemption and group visibility.
- [ ] Explicitly block/unblock only your test number through Android block list. Remove it after test; Android may discard blocked messages.
- [ ] Pin/favorite/archive/restore/mute and search by body, name and attachment. Tap older search hit and verify exact jump; copy a portion of text; copy all; forward; draft preservation.
- [ ] Call and SMS notification tap navigation while Settings/About is open; ensure incoming notification gets to the right conversation. Group MMS only with consenting test participants; verify no unintended group suppression.
- [ ] Contact details email, address and notes; save and reopen. Recents, keypad search switch, long-press delete, default Phone role and voicemail still work.

## Reporting problems
Send the step, expected result, actual result, Android version and the first compiler error if Android Studio cannot build. For SMS/MMS reception problems use About > Copy diagnostic information or Messages > Reception diagnostics. Do not send actual verification codes or sensitive contacts/messages.
