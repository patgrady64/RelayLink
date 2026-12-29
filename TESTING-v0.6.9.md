# RelayLink v0.6.9 — Default app settings

## On-device checklist
1. Open Settings in the debug build. Verify Default apps is visible at the top with separate Phone and SMS controls, including when both roles are already granted.
2. Tap Phone's Set default. Cancel Android's chooser, then check the status is unchanged. Retry and choose RelayLink; verify the checkmark and default status appear.
3. Tap SMS's Set default on a test phone or test SIM. Verify the development-preview warning explains MMS and RCS limitations. Cancel it and verify the role stays unchanged. Repeat, continue to Android, and select RelayLink.
4. If the SMS role was granted without all of the permissions, verify Allow SMS permissions appears. Deny/retry and grant, checking the indicator and Messages screen both reflect current access.
5. Verify Calling and Messaging settings have the same status/actions. Use Manage Android defaults to choose another app for either role, then return and confirm the role status changes.
6. In a release build, verify the native SMS request is unavailable; Android's default apps page can still be opened. No restricted SMS permissions or handlers have been added to release.
7. Verify a Recents text bubble opens an existing conversation if RelayLink has the SMS role and permissions, or delegates to the current default messenger otherwise.
8. Verify phone permissions, full-screen call setup, calling preferences, message appearance, and existing SMS/MMS organization are unaffected.

## Local verification
Run all Python source checks with `for test in tests/check-*.py; do python3 "$test" || exit 1; done`.
Build with `./gradlew :app:assembleDebug`. The Gradle distribution host is inaccessible in the delivery environment, so the actual build and device role chooser behavior remain unverified.
