# DroidLink 4.1 beta — recovery and friends

Base: 4.0 Stable (not the main branch's legacy 3.7 source). Stable application ID and release signing configuration are unchanged. The beta version is 4.1-beta; two test devices must use the same build variant.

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
4. Build and install the same variant on both devices. Do not overwrite a production stable install with a different signing key.

## Commands

    ./gradlew :app:testDebugUnitTest :app:assembleDebug

Install with the existing development workflow. Network and physical Android devices are required to validate streaming.

## Physical device checklist

- Compare 4.0/4.1 on the Odin 3 plus a second Android device over LAN and normal WAN/relay, playing a fast-moving game for 30 minutes per preset. Record decoded FPS, packet loss, RTT, jitter, bitrate, and time to recover.
- While playing, briefly interrupt Wi-Fi, switch networks, throttle bandwidth, and restore it. Verify the other players and the host capture continue. The joiner should recover or show a useful retry, never remain on a frozen Measuring indefinitely.
- Confirm static menus and idle controllers do not trigger repeated rejoin. Confirm game input works, player slots stay isolated, and no held input survives a disconnect.
- Verify missing first frame, stalled decode, stats loss, and manual Recover Video. Test timeout, cancel during recovery, host ending session, and a full room.
- Open Friends on two installs, copy a Friend ID, send/accept/decline, cancel, remove and block/unblock. Test offline/error UI, self-add, duplicate request, blocked invite and stale invite. Restart and update the app: friends should remain. Ensure unrelated anonymous users cannot list social profiles, read private presence/invites, or accept other users' requests.
- Invite a friend from a host lobby and the active host session menu. Accept (the existing join flow handles version mismatch, room not found or full). Verify invite expiry and ordinary room-code joining even if social sign-in is unavailable.
- Confirm controller navigation and small-screen layout.

## Status

Source and unit tests added. Firebase emulator rules integration test passed in GitHub Actions. Android compilation and physical-device testing remain release gates. The development environment could not download the Gradle distribution. See beta CI checks for current results; do not publish a release or production database rules until all gates pass.
