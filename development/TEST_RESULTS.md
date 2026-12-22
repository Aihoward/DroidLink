# Test results

## Run by Claude, 22 December 2026

| Check | Result |
| --- | --- |
| Unit tests before changes | 133 of 133 passed |
| Unit tests at `41f7de5` | 143 of 143 passed |

These ran without Gradle or the Android SDK: Kotlin 2.0.21 (the project uses 2.2.10), JUnit 4.13.2, and small
stand-ins for Android classes. They test the policy logic only. `MainActivity`, `WebRTCManager` and
`FirebaseRoomManager` were checked for new errors but **not compiled**.

**Not run in this session:** Gradle build, lint, Firebase rules suite, Android instrumentation, any device test.

## Reported by Codex at `2f51b84`

133 unit tests, 30 Firebase scenarios, 3 Android 14 emulator tests, release compile and lint with 0 errors.
Claude saw the Android result file (3 passed) and repeated the unit tests. The rest was not repeated.

## GitHub CI at `a4abba7`

Passed, using the **API 36 fallback**. This is not a production build check.

## Manual tests still to do

The full list is `DROIDLINK_4.1_MANUAL_TEST_CHECKLIST.md`. Run these first, with two devices, one of them the Odin 3:

- [ ] Joiner turns Wi-Fi off for 5 seconds during play. Video returns without action and keeps the same player number.
- [ ] Repeat with 20 seconds, then switch from Wi-Fi to mobile data.
- [ ] Joiner leaves normally. The host frees the seat within a few seconds.
- [ ] Joiner's app is force-stopped. The seat is freed after about 30 seconds.
- [ ] A new player joins right after someone leaves and gets working video.
- [ ] Host closes the room while the joiner is offline. The room does not reappear.
- [ ] Two freezes more than a minute apart in one session both recover automatically.
- [ ] The indicator never stays on "Measuring" longer than 15 seconds.
- [ ] Audio, buttons and sticks work after each recovery, and no button stays held.
- [ ] Set one device's clock 2 minutes slow. It can still join.
- [ ] 30-minute session, rotation, backgrounding, and players 2 to 4 together.
