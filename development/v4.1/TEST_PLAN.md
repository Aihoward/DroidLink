# DroidLink 4.1 — recovery and friends update

> **Local Friends branch update · 22 December 2026**
> This file records the earlier PR plan. Use the [current roadmap](../../DROIDLINK_4.1_ROADMAP.md) and [test report](../../DROIDLINK_4.1_TEST_REPORT.md) for this branch. Debug uses isolated Firebase emulators and release hides Friends. Keep the original stable signing requirements. Do not use the historical setup or publishing steps to change live services or distribute an APK.

Base: 4.0 Stable (not the main branch's legacy 3.7 source). This is a normal 4.1 update to `com.droidlink.app.stable`, code 48, using the existing 4.0 Stable signing certificate. Both devices must use the same signed stable update. Ghost/separate-package variants and their build/install/publish paths are retired. See `STABLE_RELEASE.md` for signing and publication requirements.

## Changes and release gates

- The WebRTC stats collector now retries failed/late reports and discards callbacks from obsolete requests/peers. A connected link with incomplete measurements is not labelled excellent or stuck on measuring indefinitely.
- Auto and Balanced start with a lower bitrate and adapt per remote sender, with faster escalation under severe pressure. Low Latency and Sharper Video remain selectable.
- A confirmed decode stall, renderer delivery stall during active input, or missing first frame initiates one automatic rejoin of the same room. An interrupted connection first uses the existing ICE recovery window. If recovery fails, the joiner releases resources and shows retry instead of silently waiting. A manual Recover Video action is available in the session menu. The rejoin may change player slot; is not a guarantee against every freeze.
- Friends uses opt-in anonymous Firebase Auth, exact copyable IDs, request/accept/decline, removal, blocking, accepted-friend presence, and expiring in-app invitations to existing host rooms. Existing display names remain local plus a social name sync; existing room-code matchmaking does not require social sign-in.
- Anonymous identity survives ordinary app updates, not uninstall/clear-data or migration across stable/Ghost. No cloud avatar, account recovery, push notifications, rich game presence, or custom privacy settings yet.

## Before testing the friends service

1. In a **staging Firebase project** configured for the app, enable Authentication → Anonymous provider. Firebase setup must have a valid API key. For local staging, supply the staging Android Firebase resource values in place of the local app/src/main/res/values/firebase_config.xml values (do not commit that config). Both room signaling and friends use the same configured default database. Never include private credentials in Git.
2. Run the rules tests against the local Firebase Realtime Database emulator before deploying anything (see tools/friend-rules-tests/README.md). The new rules isolate and protect social paths; the existing unauthenticated six-digit room rules are deliberately unchanged.
3. Deploy the reviewed database.rules.json to staging only. Verify 4.0 room code behavior remains unchanged.
4. Build the release with the original stable signing key, verify its certificate, then update both devices in place. Never substitute a debug key or uninstall/clear the stable app.

## Commands

    ./gradlew :app:testDebugUnitTest :app:lintRelease :app:compileReleaseKotlin

After signing credentials are configured, use `:app:assembleRelease` and verify the APK with `tools/Verify-StableApk.ps1`. Network and physical Android devices are required to validate streaming. Do not assemble/publish a separate test app.

## Physical device checklist

- Scrcpy regression: host on the Odin main display and mirror display 0 to the PC. Disconnect/reconnect only the PC mirror while a second Android device joins over Wi-Fi. Check video/audio/controller continuity. Repeat with virtual-display mirroring using `--no-vd-destroy-content`; record whether Android moves/restarts the game. Do not treat a removed game/display as a network failure.
- Rotate or resize the captured region: capture must retain the correct aspect ratio/even dimensions and existing sender tracks. End screen sharing with Android's own stop control: the host must close the dead room, release controllers, and explain that hosting requires fresh consent. Verify deliberate session cleanup does not report a spurious capture failure.
- Compare quality under healthy high-RTT WAN against low-bandwidth/loss/encoder overload: distance alone must not trigger automatic quality reduction. Confirm the resolution-first sender setting does not cause excessive FPS loss or delay under dual scrcpy/DroidLink encoding; compare against the published 4.0 build before accepting performance claims.

- Compare 4.0/4.1 on the Odin 3 plus a second Android device over LAN and normal WAN/relay, playing a fast-moving game for 30 minutes per preset. Record decoded FPS, packet loss, RTT, jitter, bitrate, and time to recover.
- While playing, briefly interrupt Wi-Fi, switch networks, throttle bandwidth, and restore it. Verify the other players and the host capture continue. The joiner should recover or show a useful retry, never remain on a frozen Measuring indefinitely.
- Confirm static menus and idle controllers do not trigger repeated rejoin. Confirm game input works, player slots stay isolated, and no held input survives a disconnect.
- Verify missing first frame, stalled decode, stats loss, and manual Recover Video. Test timeout, cancel during recovery, host ending session, and a full room.
- Open Friends on two installs, copy a Friend ID, send/accept/decline, cancel, remove and block/unblock. Test offline/error UI, self-add, duplicate request, blocked invite and stale invite. Restart and update the app: friends should remain. Ensure unrelated anonymous users cannot list social profiles, read private presence/invites, or accept other users' requests.
- Invite a friend from a host lobby and the active host session menu. Accept (the existing join flow handles version mismatch, room not found or full). Verify invite expiry and ordinary room-code joining even if social sign-in is unavailable.
- Confirm controller navigation and small-screen layout.

## Status

Local Windows follow-up (2026-12-21): `:app:testDebugUnitTest :app:lintGhost :app:assembleGhost` passed using the configured API 37 toolchain. 128 JVM tests, zero failures/errors; Ghost lint zero errors, 49 warnings, one hint. Signed non-debuggable Ghost APK verified as com.droidlink.app.ghost, 4.1-beta/code 48. Added projection-stop room cleanup, captured-region resize handling, resolution-first sender preference, a full-resolution 30 FPS Low Latency fallback, and removal of absolute RTT as a standalone quality-degradation trigger. No device installation, two-device scrcpy regression, latency measurement, new friends-service validation, or production deployment was performed in this follow-up. Owner requested a test build for later. The older environment limitations below describe the earlier checkpoint.

Source and unit tests added. Firebase emulator rules integration test passed in GitHub Actions. Android compilation and physical-device testing remain release gates. The development environment could not download the Gradle distribution. See beta CI checks for current results; do not publish a release or production database rules until all gates pass.
