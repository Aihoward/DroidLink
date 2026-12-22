# DroidLink 4.1 · The Friends Update

**Phase 1 complete · Pending owner approval · 22 December 2026**

**Recommendation** — Finish the Friends implementation already in [PR #16](https://github.com/Aihoward/DroidLink/pull/16). Preserve the existing Host and Join buttons, six-digit guest rooms, profile, controller path and WebRTC session. Make account recovery, private admission and quiet gameplay the release gates.

The local development branch is `feat/v4.1-friends`, based on PR head `a4abba7` (4.1 / 48). [Stable 4.0](https://github.com/Aihoward/DroidLink/tree/v4.0) (`ba85168`, code 47) is the upgrade and gameplay reference. The audit and local checks are recorded in [Architecture](DROIDLINK_4.1_ARCHITECTURE.md) and [Progress](DROIDLINK_4.1_PROGRESS.md).

## Decisions requested

| Decision | Recommended default | Why |
| --- | --- | --- |
| Identity | Keep current Friend IDs. Add optional exact @handle lookup and verified email/password linking in Firebase Auth. | Preserve existing UIDs and relationships across name edits. Only linked accounts can reliably recover after sign-out or changing devices. |
| Access | Keep guest codes. Add a protected option to the existing host flow, with server-authorized invitations and the same P2–P4 transport. | The current six-digit room grants allow unauthenticated writes. A private invite cannot safely authorize access there. Choose privacy before hosting. |
| Backend | Prototype a thin command service locally against Auth, RTDB and Functions emulators. Keep RTDB for signaling and social data. | Enforce quotas, hidden lookups, atomic relationship transitions and authorized seats. No new production infrastructure in this step. |
| Experience | In-app alerts first. Default to quiet from host/join initiation until an idle menu. Expose profile initials, availability and confirmed session state. | Keep gameplay, focus and screen capture uninterrupted. Local avatar files remain private. |

**Approval scope** — Approval starts Phase 2 locally. Production changes, billing, external publication and any push rollout remain separate decisions. No voice, chat, feed, matchmaking, ranking, achievements, leaderboard, controller rewrite or streaming work is scheduled.

## Implementation sequence

Kotlin paths below are relative to `app/src/main/java/com/droidlink/app/`. Paths beginning with `app/`, `tools/`, `development/` or `.github/` are repository-relative. New files are labeled proposed. Each numbered checkpoint gets a focused commit, targeted tests and a progress entry with changed files and data, results, risks, branch, checkpoint and exact next step.

### 1 · Audit and baseline — complete

Reviewed all tracked areas and compared the active PR with stable. The PR already supports exact ID requests, accept/decline/cancel, remove/block/unblock, online timestamps and expiring in-app invites. The existing Android and emulator checks pass locally. The PR’s earlier Auth configuration failure and physical gameplay remain unverified. **Stop here for approval.**

### 2 · Durable identities and relationships

**2A · Start with failing contract tests.** Extend `tools/friend-rules-tests/social.test.mjs`, `tools/friend-rules-tests/package.json` and `app/src/test/java/com/droidlink/app/FriendPolicyTest.kt`. Pin test dependencies. Use a demo project and synthetic users. Direct the development build to local Auth, Database and Functions emulators before any client initialization. Keep staging resource overrides out of Git. Add a default-off Friends switch at repository initialization and UI entry points, with no remote-config dependency. When off there must be zero social sign-in attempts, observers or leases. Keep room signaling live.

**2B · Link and recover.** Extend `FriendsRepository.start()`, `register()`, `updateName()`, `close()`, `FriendPolicy.kt` and `MainActivity.ProfileScreen()`. Reuse `LocalProfileStore.kt`, `ProfilePolicy` and Firebase Auth in `app/build.gradle.kts`. Provide explicit enrollment, link, verification, sign-in, recovery and sign-out. Handle credential conflicts without UID replacement. Test Auth failure and user switches before enabling automatic reconnect.

**2C · Protect the graph.** Add proposed `functions/src/social.ts` and local emulator configuration in `firebase.json`. Use the existing Firebase BOM with the proposed `firebase-functions` Android dependency and server-side Functions/Admin SDKs only for the approved prototype. Implement exact ID/handle lookup and a revision-checked command per transition. Extend `database.rules.json` and route `addFriend()`, `accept()`, `remove()`, `block()` and `unblock()` through it. Replace directional `friendRequests` with one canonical `social/pairs` record and atomic owner-only indexes under `social/lists`. Preserve `friendProfiles` and migrate `friendBlocks`. Deny direct client edits to authoritative records.

**Pass when** two users can complete every transition across restarts, rename, linked sign-out/in and second-device sign-in. Self, nonexistent, duplicate, blocked, stale or third-party actions fail. Opposite simultaneous sends create one pending relationship. A concurrent accept/block settles blocked with no live invite. Unblock restores no prior access. Service failure leaves ordinary hosting and joining available.

**Service prerequisite.** Before staging, verify the existing Android app registration and resource values in `app/src/main/res/values/firebase_config.xml` against the intended isolated project. Confirm approved Auth providers, anonymous account retention, email recovery and rules/index versions there. The PR’s recorded `CONFIGURATION_NOT_FOUND` must be resolved before live Friends can be called functional.

### 3 · Friends interface and handheld navigation

Keep `MainActivity.MainShell()`, `NavButton()`, `FriendsScreen()`, `HostScreen()`, `SessionMenu()` and `FriendInviteDialog()`. Extract only the growing social content into proposed `FriendsContent.kt`. Use stable-key lazy lists and compact landscape layouts. Show available, online/busy and offline/unknown groups, requests in both directions, Add by ID or handle, blocked management, profile actions and invites. Include confirmation, retry, offline, loading and empty states. Preserve accents, text contrast, touch targets and optional feedback.

Use Compose focus groups, visible selection, focus restoration by UID, scrolling into view and explicit dialog → page → Home Back handling. Test D-pad, A/confirm, B/Back, keyboard and touch. Keep gameplay dispatch and native input unchanged. Use fixture statuses until Phase 5. Offer an Invite action on host-visible friend details. Outside a room, guide the user to Host without silently starting a session.

**Pass when** every action is reachable without touch and without focus jumping on reorder, remove, dialog dismissal or rotation. Test short landscape and phone portrait at enlarged text sizes. Gameplay controls must never activate a hidden menu or receive a menu selection.

### 4 · Invitations and safe admission

**4A · Protect the existing room flow.** Extend `FirebaseRoomManager.createRoom()`, `claimRemoteSlot()`, `releaseRemoteSlot()`, `slotRef()`, `listenForRemoteClaims()` and `deleteRoom()` to carry an explicit room reference. Add proposed `functions/src/admission.ts` plus protected rules for `protectedRooms`, `social/codes` and `social/active`. Validate the proposed leading-zero protected code range against supported clients. Keep `rooms/{code}` for ordinary guest use. Never allow private admission to fall through to public signaling.

**4B · Reuse the same join path.** Replace delete-first `FriendsRepository.acceptInvite()` with a recipient-bound operation. Extend `invite()` and `dismissInvite()` with server expiry, sender cancellation and versioned IDs. Tie `social/invites` to a live host instance. Add a quiet/busy guard before any new actions. Reuse `startHost()`, `publishHostOffer()`, `startJoin()`, `prepareJoinPeer()`, `recoverJoin()` and `cleanupSession()`. Separate the shared post-claim callback from claim acquisition. Keep `RemotePlayerSlots.authoritativeSlotFor()`, `MultiplayerCompatibility.evaluate()` and `SessionSecurityPolicy` as the behavioral reference.

**Pass when** the host can invite from the lobby or active menu and a recipient can join without typing. Sending reserves nothing. Acceptance awards exactly one eligible P2–P4 seat. Race two invitees for the last seat, race a manual admission, double-tap and retry after response loss. Reject inactive or wrong hosts, incompatible builds, full or closed rooms, reused codes, expired, withdrawn, declined or blocked invites and busy users. Failed negotiation releases only its claim. Every case preserves any existing session and other players.

### 5 · Availability and listener budget

Extend `FriendsRepository.observe()`, `setActive()`, `heartbeat()`, `render()` and `close()`. Replace the 20-second `refreshTask` loop with scoped listeners, local expiry timers and connection-specific `friendPresence` leases. Feed `onPause()`, `onResume()`, host lease transitions, `transitionJoinState()`, explicit menu return and teardown into one state reducer. Reuse `.info/connected`, `.info/serverTimeOffset`, server timestamps and disconnect cleanup. Track registrations by UID, route and generation.

**Pass when** backgrounding an idle device, killing the process, losing Wi-Fi, reconnecting or logging out clears only its connection. A second device remains visible. Empty hosts, reconnecting guests and hidden users are never labeled available. No roster timer, repeated profile fetch or unbounded observer growth occurs during play. Host picker subscriptions end when dismissed.

### 6 · Notifications without interruptions

Add proposed `SocialAlertPolicy.kt` to evaluate lifecycle, session generation, DND, event ID, expiry and per-category preferences. Use a bounded `social/inbox` with actionable incoming requests, acceptance notices, Accept/Decline invites and quiet canceled/expired history. At idle, tapping opens the item in Friends. Revalidate before acting. Coalesce during startup, permission prompts, host waits, gameplay, recovery, background hosting and cleanup. Keep `ScreenCaptureService.kt` independent.

Evaluate `firebase-messaging`, a non-exported `FirebaseMessagingService`, separate channel, token invalidation, data-only delivery and `POST_NOTIFICATIONS` in `app/src/main/AndroidManifest.xml` only if background delivery is approved. No automatic tray payloads or automatic joins. See [delivery constraints](DROIDLINK_4.1_ARCHITECTURE.md#presence-performance-and-alerts).

**Pass when** each event appears once, disabled categories stay silent, no social banner or focus change occurs while busy, and only one current summary appears on return. Test an old tap, denied permission, expired invite, account switch and a new session started during inbox refresh.

### 7 · Privacy, scale and migration

Enforce privacy in Phases 2–6 and independently review here. Use default-deny rules on new paths, private settings, accepted-only presence, bilateral block checks, owner-only bounded queries and role-specific signaling. Inspect every listener’s attach, disposal and permission-denied behavior. Avoid room codes, auth tokens, SDP, handles and UIDs in logs. Review existing room-code logging before reuse for protected paths.

Proposed starting limits for emulator load tests are 10 exact lookups/minute, 20 requests/day and 10 invites/minute per UID, 30 seconds between invites to one recipient, one live invitation per room/recipient, one protected seat per UID and 25 rows per page. Persist counters across deletion, cap pending requests and connections, and test account churn and network-level abuse controls. Tune from measurements. Distinguish consent settings from local alert preferences.

**Migration order** — Determine whether pre-release social records actually exist with approved access. Use synthetic snapshots first. Back up before any authorized live change. Freeze old social writes for cutover, keep code rooms open, validate profile ownership, import by UID, prefer blocks over edges, quarantine contradictory pairs and expire old invites/presence. Reconcile both owners’ counts and permissions after two identical dry runs. Never auto-enroll 4.0 users. Do not replace unknown live rules with a repository copy. Disable old broad social writes before accepting new records.

**Pass when** emulator allow/deny, concurrency, replay, cleanup, migration and load tests pass, no stale unblocked access returns, and measured traffic fits an approved budget. Complete `DROIDLINK_4.1_DATABASE_SCHEMA.md` and `DROIDLINK_4.1_SECURITY_REVIEW.md`.

### 8 · Automated and physical validation

* Run `./gradlew :app:testDebugUnitTest :app:lintRelease :app:compileReleaseKotlin` on API 37. Extend `ProfilePolicyTest`, `FriendPolicyTest`, `JoinSessionStateTest`, `MultiplayerCompatibilityTest`, `RemotePlayerSlotsTest`, `SessionSecurityPolicyTest` and recovery coverage under `app/src/test/java/com/droidlink/app/`. Add repository lifecycle and alert reducer tests.
* Run the existing Node suite from `tools/friend-rules-tests/` on `demo-droidlink`. Add Auth, Functions and RTDB emulator integration for the new paths. Repeat conflicting operations with reversed event order. Verify all winners, rejected writes, stale listeners and residual records. `.github/workflows/v41-beta-check.yml` targets PRs into stable and pushes to the original feature branch. This local branch does not trigger that push job. The workflow’s API 36 fallback is a source check only.
* Add Compose tests under `app/src/androidTest/java/com/droidlink/app/`. Existing `GhostControllerLoopbackTest`, buffering, display, codec and device probes are useful regression tools. Keep `GhostServicesSmokeTest` off unless separately authorized for its target backend. Use a dedicated test device for debug builds because the package now matches Stable.
* Compare signed 4.0, 4.1 with Friends off and 4.1 with Friends on under matched conditions. Cover phones, Odin 3, Retroid, touch and physical gamepads, 2/3/4 players, slot reuse, Dolphin/GameCube and PC/Winlator, audio/video presets, Wi-Fi, WAN/TURN, app switching, projection stop, reconnect, controller resets and manual room codes. Burst invites during play. Compare frame times, drops, input timing, audio stalls, disconnects, heap, battery and database traffic. Separate inherited recovery effects from Friends overhead.

**Pass when** no reproducible social interruption, unauthorized admission, profile loss, slot cross-talk or gameplay regression remains. Record exact devices, builds, networks, results and untested cases in `DROIDLINK_4.1_TEST_REPORT.md` and `DROIDLINK_4.1_MANUAL_TEST_CHECKLIST.md`. Do not infer device results from JVM tests.

### 9 · Private beta and release preparation

Confirm the existing `4.1` / `48` declaration against any intervening releases. Keep `com.droidlink.app.stable` and the 4.0 signing certificate. Prepare one local, unpublished release-variant beta candidate using `:app:assembleRelease` and `tools/Verify-StableApk.ps1` or equivalent `aapt` and `apksigner` checks. Follow `development/v4.1/STABLE_RELEASE.md`. Verify in-place update, profile, picture, settings, linked UID, non-debuggable manifest and absence of probe activities. Reserve a higher code if a subsequent build requires one. Never substitute a debug key or uninstall to bypass a mismatch.

**Pass when** critical defects are closed, service compatibility is proven in authorized staging, the APK and checksum are verified, and `DROIDLINK_4.1_RELEASE_NOTES.md` covers account recovery, guest limitations, same-version play and known issues. No public tag, push, website update, APK publication or production deployment without separate approval.

## Capacity and operating-cost estimate

**Illustrative workload.** Count daily active Friends users, one device each, 30 foreground minutes, two roster visits, 20 accepted friends and 5% peak concurrency. The existing 20-second refresh alone can schedule about **3,600 point reads per user per day** (90 cycles × 20 friends × two lookups), before change-triggered refreshes. This is a count of attempted lookups. Actual network traffic needs measurement.

For the proposed design, budget per user per day as follows.

* 100 logical read results — 2 visits × (20 status snapshots + 3 list/inbox snapshots), 14 deltas and 40 service-side reads across 10 commands. A snapshot can contain multiple records.
* 80 changed paths — 30 presence renewals, 10 lifecycle/cleanup changes and 40 command-related writes including limits, indexes and inbox events. One multi-location request can change several paths.
* 16 KiB steady retained data per account for profiles, settings, amortized pair records, private rows and bounded history. Assume the retained account count equals DAU for this illustration. Scale storage by total retained accounts in production.
* 64 KiB downloaded per day per user as a test budget including overhead, two in-app events per day and **zero FCM sends**. A future one-device push per event would add up to the event column before suppression and retries. Use 30 days and decimal MB/GB for totals.

| DAU | Peak connections | Reads/day | Path writes/day | Commands/day | In-app events/day | Stored MB | Download GB/month |
| ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: |
| 100 | 5 | 10,000 | 8,000 | 1,000 | 200 | 1.64 | 0.20 |
| 1,000 | 50 | 100,000 | 80,000 | 10,000 | 2,000 | 16.38 | 1.97 |
| 10,000 | 500 | 1,000,000 | 800,000 | 100,000 | 20,000 | 163.84 | 19.66 |

[RTDB billing](https://firebase.google.com/docs/database/usage/billing) depends on storage and outbound bytes including connection overhead. This model excludes existing room signaling, video, TURN, retries, abuse, Auth charges and compute costs. At twice the download budget the largest case is 39.32 GB/month. Test 100-friend accounts, multiple devices, reconnect bursts and churn. Instrument connections, actual bytes, denied operations and p95 command time before quoting a bill.

Under the [published Spark limits](https://firebase.google.com/pricing), 500 concurrent clients and 19.66 GB/month would exceed 100 connections and 10 GB/month. All current signaling shares the database. The current project plan and headroom are unknown. [Cloud Functions deployment requires Blaze](https://firebase.google.com/docs/functions/get-started) even for smaller deployments. Local emulation needs no plan change. If billing is declined, evaluate an already authorized trusted runtime for the same contract. No such runtime is established by this repository. Do not move authorization into the app or ship private invitations without it.

## Rollback and approval boundary

Keep existing profile files, preferences and legacy signaling intact. Disable new social enrollment and protected starts independently of running gameplay. Drain existing protected sessions before retiring their access rules. Revoke outstanding invitations and stop sending notifications. Keep private data closed and preserve backups. Never restore permissive draft rules over new data. A feature-off Android build must still host and join guest rooms when social Auth, lookup or commands fail.

**Immediate next step after approval** — Begin 2A locally with three synthetic identities and contract tests for crossed requests, block versus accept, and unauthorized writes. Keep release, billing and deployment work on hold.
