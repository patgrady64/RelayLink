# RelayLink v0.6.11 — MMS conversation identity recovery

## On-device regression checklist (debug build on a test phone or SIM)
1. Use an existing one-to-one conversation containing ordinary SMS. Receive an MMS whose recipient/address records arrive late. Verify the thread keeps the correct contact/number, newest preview, and old messages; Recents and Contacts open the same thread without New message.
2. Tap an MMS-only thread whose individual address records are incomplete but whose Android thread has a complete canonical recipient set. Verify its photo/text and correct conversation identity appear. If the device does not expose the canonical address endpoint, verify it does not guess from sender alone.
3. Open a thread during MMS delivery. Verify delayed metadata updates automatically or via Retry recipient lookup. Confirm previous content remains visible during a transient refresh failure while access is still granted.
4. Test formatted variants of the same number, including national and full international formats. Verify matching uses complete canonical phone identity, never suffixes. A different conversation must not be merged.
5. Test a group MMS with fully verified participants. Verify group identity and full history remain intact and that direct text shortcuts for a member do not open the group. Test missing/ambiguous group recipients and conflicting older addresses; verify replies remain disabled until the whole set resolves.
6. Check a conversation with no messages, and an SMS-only conversation. Verify no empty provider thread is created by opening Recents or Contacts. Send and receive an ordinary test text after a successful history load.
7. Verify notification quick replies still reject changed recipient sets and require the actual provider thread ID. Verify previous MMS galleries, drafts, spam warnings, Chrome links, and default-app settings.
8. Revoke SMS permissions and return to the app. Verify history is cleared/unavailable and sending is disabled. Grant access again to re-load the same fixed recipient.

## Local checks
- All 377 Python source/palette checks passed across 19 suites.
- Run them with `for test in tests/check-*.py; do python3 "$test" || exit 1; done`.
- Additional pure Kotlin cases are in `tests/MessageModelTest.kt`; run `bash tests/run-message-model.sh` with Kotlin installed. The delivery environment lacks kotlinc.
- Build with `./gradlew :app:assembleDebug`. The Gradle distribution download failed here; build and actual device behavior remain unverified.

Android's canonical address endpoint is best-effort. A genuinely incomplete or conflicting recipient set is intentionally not replaced with a guessed number. It may continue to appear unresolved until Android provides sufficient information.
