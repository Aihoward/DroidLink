# DroidLink 4.1 · The Friends Update

**22 December 2026 · Local implementation validated · Release held**

Work continues on `feat/v4.1-friends` from [PR #16](https://github.com/Aihoward/DroidLink/pull/16) at `a4abba7`. The user authorized development at $0. The project console showed Spark. The current design replaces the initial paid-runtime proposal with Firebase Auth, Realtime Database rules and local emulators. No plan change, production operation or publication is part of this work.

The [architecture](DROIDLINK_4.1_ARCHITECTURE.md) includes the original audit. The [handoff](DROIDLINK_4.1_PROGRESS.md) lists checkpoints. Main Android paths below start at `app/src/main/java/com/droidlink/app/`. Corresponding tests live in `app/src/test/` and `app/src/androidTest/`.

## 1 · Repository audit — complete

Compared stable 4.0 / 47, the earlier 4.1 / 48 PR and the website branch. Identified existing Auth, anonymous IDs, profile files, guest signaling, role assignment, controller focus, alert risks and delivery scripts. Established a 128-test JVM baseline. Retain the one stable package, original key, profile store and existing media pipeline.

## 2 · Identity and relationships — local checks passed

`FriendsRepository.start()`, `register()`, `link()`, `signIn()` and `signOut()` reuse Auth. `FriendPolicy` normalizes exact lookups. `tools/friend-rules-tests/rules.mjs` generates the rules for mirrored `friendLinks`, blocks, handles, profiles, preferences and rate tickets. Dependencies are the existing Firebase BOM 34.3.0 and `kotlinx-coroutines-play-services` 1.9.0.

**Acceptance.** Identity survives supported account transitions, including on another device. A display-name change cannot re-key the graph. Duplicates, self-adds, crossed sends, unauthorized acceptance and delayed removal cannot corrupt both views. Synthetic linking, second SDK sign-in and Android recreation passed. Check real provider configuration and two physical devices separately.

## 3 · Friends UI — virtual checks passed

`MainActivity.MainShell()` opens `FriendsContent.kt`. The Friends, Requests, Add, Blocked and Account tabs support confirmations, loading, empty states, statuses and bounded paging. Available users appear first on each page. Local avatar files stay private.

**Acceptance.** Test every operation on a phone, Odin and Retroid with touch and a controller. Basic Compose navigation, landscape focus, key activation and dialog cancellation passed virtually. Physical focus retention after reordering, long text and controller-only editing remain open.

## 4 · Invitations — local admission checks passed

`FirebaseRoomManager` routes protected rooms to `FriendRoomAdmission`. `MainActivity.startHost()` and `startJoin()` keep the same signaling and peer pipeline. `friendRooms`, `friendInvites` and `friendSeats` isolate access from legacy code-based grants. The host chooses invitation-only hosting explicitly.

**Acceptance.** Reject stale, reused, full, blocked and incompatible entry. Preserve ordinary P2–P4 joining. Ensure one winner on a simultaneous last-seat race. Confirm protected P2–P4 real streaming with multiple devices, host death, same-account reconnects and failed signaling after claim.

## 5 · Presence — local checks passed

`FriendsRepository.syncPresence()` registers per-connection cleanup, renews every minute and expires locally at 150 seconds. `syncPeers()` scopes names and presence to the current page. `FriendPolicy.availability()` orders multiple devices. No game title is inferred.

**Acceptance.** Idle background, lost connectivity and return must update the right UID without stopping a room. Controlled SDK loss and return passed. Verify force-stop, network handoff, simultaneous real devices and extended hosting.

## 6 · Alerts — in-app implementation

`syncInbox()` and `updateAlerts()` combine bounded, indexed streams with preferences and local review history. Invitations include accept and decline. Active sessions detach the incoming feed. No extra OS permission, FCM sender or paid backend was added.

**Acceptance.** No unsolicited transition during gameplay. Respect quiet mode and per-category preferences. Check cross-device review behavior and notification backlog. Background push remains deferred pending a trusted sender and explicit scope.

## 7 · Privacy and scale — local review complete, operational questions open

See the [schema](DROIDLINK_4.1_DATABASE_SCHEMA.md) and [security review and capacity model](DROIDLINK_4.1_SECURITY_REVIEW.md). The generated candidate uses server-time rate limits, default-denied private paths and query limits. `tools/friend-rules-tests/migration.mjs` previews old directional records offline.

**Acceptance.** Confirm actual legacy shape and live rule differences before authorizing any migration. Investigate orphan cleanup, multi-account abuse, quotas shared with guest signaling and profile deletion. The model exceeds Spark at 10,000 daily users. Keep trial size within measured remaining capacity. No automatic upgrade.

## 8 · Validation — automated pass, physical checks open

The [test report](DROIDLINK_4.1_TEST_REPORT.md) records 133 JVM tests, 30 Node scenarios, 3 Android 14 virtual tests, release Kotlin compilation and lint. `.github/workflows/v41-beta-check.yml` specifies local Firebase emulator checks. No hosted CI result is assumed.

**Acceptance.** Complete the [manual test checklist](DROIDLINK_4.1_MANUAL_TEST_CHECKLIST.md) against a stable baseline. Include real media, controller and game emulator behavior, four-player recovery, power, memory, network and data retention. Log unresolved defects and repeat exact-candidate tests.

## 9 · Release preparation — draft only

[Draft release notes](DROIDLINK_4.1_RELEASE_NOTES.md) are ready. `app/build.gradle.kts` already declares 4.1 / 48. Release Friends stays off. Stable signing inputs are absent in this environment.

1. Rehearse controlled access using a separately approved staging configuration with no paid dependencies. Verify the reported Auth setup issue, backup, rollback and shared budget. Keep local debug isolated.
2. After the gates pass, use the established `:app:assembleRelease` process and `development/v4.1/STABLE_RELEASE.md` certificate checks with the original key. Verify package, certificate, version, checksum and in-place retention. Do not distribute a debug alternative.
3. Production backend changes and APK publication each require explicit approval. Keep all changes local until then. Rollback must stop new social admissions and drain existing sessions while leaving guest play and user profile files intact.

**Next executable check.** On disposable physical Android hardware, run the local account, navigation and direct LAN portion of the checklist with both emulators. There is no live-service prerequisite for that portion.
