# DroidLink 4.1 · Friends architecture

> **Updated 22 December 2026.** Release builds now enable Friends and keep the TURN relay. A host disconnect no
> longer deletes a private room: only `live` is cleared, and a player whose claim was dropped may retake the seat
> named in `friendSeats`. Where the text below differs, `development/CURRENT_STATUS.md` is current.

**22 December 2026 · Local implementation on `feat/v4.1-friends`**
The [roadmap](DROIDLINK_4.1_ROADMAP.md) and [progress log](DROIDLINK_4.1_PROGRESS.md) track release gates. The original repository audit follows the current design. Line numbers in that audit refer to the old PR head.

## Current design

### Cost and build boundary

`app/build.gradle.kts` retains `com.droidlink.app.stable`, version 4.1 / 48. It adds a coroutine adapter to the existing Auth and RTDB dependencies. `BuildConfig.FRIENDS_LOCAL` is true only in debug. `app/src/debug/res/values/firebase_config.xml` points to the demo project. `LocalFirebaseApplication.kt` redirects Auth to loopback on 9099. `DroidLinkFirebase.kt` retains one Database instance redirected to 9000. Debug permits cleartext only on configured loopback hosts and skips remote TURN credential requests. The debug test topology uses ADB reverse and direct local ICE.

Release uses the original signaling configuration and relay path. It hides Friends, skips social setup and rejects a request to create a protected room. Switching the debug flag in release would violate its emulator-only assumption. A separate explicit staged configuration, verified service rules and approval are needed before enabling any live social connection. See [cost limits](DROIDLINK_4.1_SECURITY_REVIEW.md).

### UI and state

Source paths below are relative to `app/src/main/java/com/droidlink/app/`. `MainActivity` owns the existing menu, `LocalProfileStore`, room manager and a lazy `FriendsRepository`. Compose observes one immutable `FriendState`. `FriendsContent.kt` provides five tabs, dialogs, text input, focus controls and page actions. Friends uses existing colors and initials for remote avatars. Local pictures stay under the original profile directory.

Opening the section without prior consent shows Connect. `start()` reuses the current UID or enrolls a synthetic anonymous account after explicit action. The remembered opt-in restores an existing identity. `link()` upgrades that identity to email/password. Auth handles verification and reset. `signOut()` closes subscriptions, clears transient graph state and preserves the local profile. Public name revisions protect concurrent changes.

### Trust and availability

`FriendsRepository` issues multi-location updates. Generated RTDB rules validate caller identity, immutable endpoints, both proposed mirrors, blocks, recipient settings and rate tickets. All reads are scoped to known keys or bounded owner queries. `FriendPolicy.kt` centralizes local validation, ordering inputs, freshness and state priority. See the [schema](DROIDLINK_4.1_DATABASE_SCHEMA.md) for fields, access and timing.

`surface()` and `setActive()` control roster listeners, alerts and presence. The app listens to names and eligible presence on the current page. Status priority across the five newest connections is quiet, hosting, multiplayer, busy, available, then offline or hidden. Reconnect writes a new connection record. Heartbeats use server time. Local expiry removes stale status without database polling. Social listeners do not call the global offline API during play.

The idle inbox uses separate indexed streams for recent requests or acceptances and invitations. Active sessions suppress alerts and detach incoming invite listeners. Returning to the menu rechecks freshness. Up to 128 reviewed event keys per identity are remembered in app-private preferences. No Android notification service or push token collection was added. [FCM delivery](https://firebase.google.com/docs/cloud-messaging/server-environment) needs a trusted sender. No such sender is provisioned for this feature. A future implementation must honor [Android notification permission](https://developer.android.com/develop/ui/views/notifications/notification-permission), preferences, token retirement and background limits.

### Reusing multiplayer

1. `startHost()` calls `FirebaseRoomManager.createRoom()`. Ordinary codes stay under `rooms`. The opt-in switch selects `FriendRoomAdmission.create()` and an isolated `friendRooms` record. The existing public parent grant makes nesting private records under `rooms` unsafe.
2. The host uses the same screen permission, capture and `publishInitialHostOffers()` path. The picker sends an expiring invite only for an accepted available friend. The server requires an offered, unclaimed seat. Sending claims no slot.
3. `acceptInvite()` and an idle session-generation check enter the existing `startJoin()` with the exact invitation. `claimRemoteSlot()` delegates protected admission and otherwise keeps the guest transaction. `RemotePlayerSlots` chooses P2, P3 or P4. Rules commit the seat, token and consumed invitation together.
4. The same offer listener, host and client ICE callbacks, answer handling, `WebRtcManager`, renderer and controller backends take over. No changes to codec, capture, input injection or game emulator integrations were needed.
5. `cleanupSession()` releases the assignment by token. `recoverJoin()` permits a single bounded replacement for a matching release. A normal exit grants no re-entry. Cold guest transactions retry against the server and a stale release cannot remove a different occupant.

## Historical audit at [a4abba7](https://github.com/Aihoward/DroidLink/tree/a4abba7ff6f161330c06ad27bba50474d7506c36)

The following findings describe the initial source before this branch's changes. The [test report](DROIDLINK_4.1_TEST_REPORT.md) records the new evidence.

| Source | Evidence | Consequence |
| --- | --- | --- |
| Published [v4.0](https://github.com/Aihoward/DroidLink/tree/v4.0) · `ba85168` | 4.0 / 47, stable package, local profiles, RTDB signaling. No Firebase Auth dependency, friend graph or social presence. | Reference for upgrade, gameplay and guest regressions. |
| [Open PR #16](https://github.com/Aihoward/DroidLink/pull/16) · `feat/v4.1-recovery-friends` | Five commits over stable, 30 paths changed. Already 4.1 / 48. Adds Firebase Auth, Friends, social rules and tests alongside capture and recovery changes. | Start here. Preserve inherited changes, measure them separately and avoid duplicate systems. A version string does not establish release readiness. |
| `main` · `d91c448` | Website points to 4.0, app source still 3.7 / 44. An older local Android Studio folder is 2.6 / 29 without Git metadata. | Keep website and legacy source out of this branch. |

The audit covered the 208 tracked files at the PR tip, including a tree-wide inventory and targeted source, manifest, configuration, rules, tests, tooling and workflow review. The 54 files in `development/project-ghost/` include historical measurements. They do not measure Friends. Live Firebase configuration and production rules remain unverified.

### Android, profile and UI

* `settings.gradle.kts` includes one module, `:app`. See `app/build.gradle.kts`, `gradle/libs.versions.toml` and `gradle/wrapper/gradle-wrapper.properties`. The package is `com.droidlink.app.stable`, Kotlin namespace `com.droidlink.app`, min API 29, compile/target 37, NDK 27.0.12077973, Gradle 9.5.0, AGP 9.3.1, JDK 25 daemon, Java 11 source/target, Compose BOM 2026.02.01, Firebase BOM 34.3.0 (Auth and Database) and WebRTC 144.7559.12. The old Ghost variant is gone.
* Kotlin names below resolve under `app/src/main/java/com/droidlink/app/`. `MainActivity.kt:75–144,401–495,567–730` owns Compose state, session callbacks and a lazy `FriendsRepository`. `mode` selects menu, host, client or disconnecting. `mainPage` selects Home, Friends, Stats, About, Profile or Settings inside `MainShell()`. There is no navigation graph. `HostScreen()` and `SessionMenu()` open `FriendInviteDialog()`.
* `LocalProfileStore.kt` persists `droid_link_profile/display_name` and a local PNG at `filesDir/profile/avatar.png`. `ProfilePolicy.normalizeDisplayName()` strips control characters, trims, collapses whitespace and caps at 24 characters with fallback “Player”. `ProfileScreen()` saves locally and calls `updateName()`. Names are mutable and non-unique. Avatars are local only. `droid_link_ui` stores controller profile, presets, onboarding and UI preferences separately. The manifest sets `allowBackup=false`. A profile file cannot restore an account.
* `FriendsRepository.kt:41–90` reuses `FirebaseAuth.currentUser` or calls `signInAnonymously()`. Registration writes the local name, attaches listeners and enables the remembered `friends_enabled` flag. First opening Friends or the picker already calls `start()` from `LaunchedEffect`, even before pressing Connect. The copyable Friend ID is the Firebase UID. There is no username directory, provider linking, recovery or account-switch flow. An ordinary update can retain the Auth session. Losing anonymous credentials can strand the graph. `development/v4.1/STABLE_RELEASE.md` reports a previous `CONFIGURATION_NOT_FOUND` response. This was not retested against production.
* `FriendsScreen()` uses a scrolling column with copy/add by exact ID, incoming and outgoing requests, accept/decline/cancel, remove/block confirmations, unblock, Join/Dismiss and online-first sorting. `NeonBackgroundView.kt`, `StatusCard()`, `NeonButton()`, `NeonTextButton()`, `NavButton()` and `uiFeedback()` supply the dark panels, selected accent and optional feedback. Keep those primitives.
* `dispatchKeyEvent()` and `dispatchGenericMotionEvent()` intercept gameplay events while `clientControlActive` is true. Other events delegate to Android/Compose. The activity back callback handles selected session panels. No explicit Friends focus restoration or page-level Back hierarchy was found. Physical usability remains unverified.
* Social feedback consists of a Friends tab dot for invites, status text and actions inside Friends. There are also short toasts for copy/join events. `ScreenCaptureService.kt` posts the required foreground screen-sharing notification (channel `DroidLinkCapture`, ID 1001). There is no FCM SDK, social notification service, permission declaration in the source manifest or social tap route.

### Room and gameplay path

1. **Host.** `MainActivity.startHost()` (1485) checks audio permission, clears old state and calls `FirebaseRoomManager.createRoom()`. `createRoomAttempt()` transactionally chooses 100000–999999 with up to five attempts. A code exists before capture consent. `listenForRemoteClaims()` tracks joins and exits. The host initializes P2/P3 controllers, creates P4 on demand, obtains TURN, starts MediaProjection through `ScreenCaptureService`, then calls `publishInitialHostOffers()`, `prepareHostSlot()` and `publishHostOffer()`. Additional peers share host media. Capture denial or projection stop triggers cleanup.
2. **Manual join.** `JoinScreen()` passes a six-character string to `startJoin()` (1800). This method calls `cleanupSession(deleteHostRoom = true)`, advances the session generation and creates a fresh UUID per attempt. That UUID identifies only a claim. `claimRemoteSlot()` reads the room including signaling, validates status and age (two hours via `SessionSecurityPolicy.fresh()`) and requires exact `BuildConfig.VERSION_NAME` and protocol 1 via `MultiplayerCompatibility.evaluate()`. Same-version play is required even with compatible transport.
3. **Slots.** `claimAvailableSlot()` runs a transaction on `claims`. `RemotePlayerSlots.authoritativeSlotFor()` retains an existing participant assignment or picks the lowest free P2, P3, P4. P1 stays local. A full room fails without renumbering. Claim registration installs disconnect removal, then writes room status “connected” before WebRTC connects. Normal `releaseRemoteSlot()` checks the UUID. A preflight room read and the claim transaction are separate operations.
4. **Transport.** `listenForOffer()` → `prepareJoinPeer()` → `saveAnswer()` and per-side ICE reuse `WebRTCManager.kt` (class `WebRtcManager`), `TurnServerManager.fetchIceServers()`, `AudioStreamingManager.kt` and a video renderer. Ordered controls and unordered analog DataChannels feed the existing controller mapping, `ControllerBackendSelector` and `app/src/main/jni/droidlink_native.c`. The separate `DroidLinkClient.kt` and `DroidLinkServer.kt` classes have no callers in this path.
5. **Lifecycle.** `JoinSessionState.kt` distinguishes first connection and reconnection. `recoverJoin()` can clean up and re-enter `startJoin()` with a new UUID. `cleanupHostRemoteSlot()` rebuilds only the vacated peer. `refreshHostSessionState()` can set `sessionActive=false` in a live empty lobby. `cleanupSession()` also runs on startup of a new attempt and destruction. Neither flag nor cleanup alone signals a return to the menu.

### Firebase audit at the PR tip

`app/src/main/res/values/firebase_config.xml` configures the default Firebase app. Both repositories use that default RTDB instance. `firebase.json` refers to `database.rules.json`. There is no checked-in trusted social backend, Firestore data layer, Cloud Storage upload flow or deployed-state snapshot.

| Existing path | Access and behavior in the checked-in files | Risk or missing guarantee |
| --- | --- | --- |
| `rooms/{code}` | Rules 5–10 allow reads and writes at any six-digit key. Fields include status, createdAt (server time), maxRemotePlayers, appVersion and protocolVersion. | No authenticated host binding, private membership or host disconnect lease. Room existence is insufficient proof of readiness or ownership. |
| `rooms/{code}/claims/{slot}` | joinerId, claimedAt (device clock), appVersion, protocolVersion, displayName. `slots/{slot}` holds offer, answer, hostCandidates and clientCandidates. | Broad parent grants cover descendants. The client allocator handles cooperative races but cannot enforce identity, seat caps or signaling ownership on the server. |
| `friendProfiles/{uid}` | Rules 11–23 allow owner writes of displayName and any authenticated exact ID read. Listing the parent is denied. | No blocked-reader or discoverability condition. Registering from a second device could replace a name. |
| `friendRequests/{sender}_{recipient}` | Rules 24–47 index sender and recipient. Two equality queries return the caller’s records. A shared pending record becomes accepted through recipient action. Either endpoint can delete. Creation checks both profiles, reverse edge, self and blocks. | Directional keys complicate crossed sends. Underscore is also a valid ID character. No overall cap, durable operation ID or paginated result limit. |
| `friendBlocks/{uid}/{other}` | Owner-only list and writes. `block()` writes first, then removes observed edges and inbound invite separately. | An interrupted cleanup can leave stale edges or outgoing invites. Unblocking must never restore a previous friendship. |
| `friendPresence/{uid}` | Single owner-written timestamp, owner or accepted unblocked reader. Clock offset, `.info/connected`, `onDisconnect()`, 20 s refresh, 90 s freshness. Pause clears it except for a host with a code. | Multiple devices can erase one another. Online does not imply available. `refresh()` reads every peer name and each accepted peer’s timestamp on the timer and on data changes. `setActive(false)` leaves observers attached. |
| `friendInvites/{recipient}/{sender}` | Recipient reads inbox, sender reads own entry. Creation requires an accepted edge, no block and an existing room. Stored code and server timestamp, 30 s overwrite guard while present. `FriendPolicy.fresh()` hides entries older than 120 s. | No authoritative expiry on acceptance, host identity, room generation or lasting throttle after deletion. `acceptInvite()` matches and deletes the record transactionally **before** the menu check and seat claim. A busy, full or failed join can consume it. |

### Test and delivery infrastructure

The app declares JUnit 4.13.2, AndroidX JUnit, Espresso and Compose UI test dependencies. The 27 JVM test files cover policy, profiles, slots, version compatibility, input, media and recovery. `FriendPolicyTest.kt` has three tests for ID checks, expiry and relationship membership. The eight instrumentation files include local video and controller loopback experiments and an opt-in live service suite. There is no automated end-to-end Friends UI journey. `tools/friend-rules-tests/social.test.mjs` contains one Node scenario with synthetic identities. It intentionally accepts an invite to a room created by an unauthenticated client.

`.github/workflows/v41-beta-check.yml` runs the Android checks and local rules tests. `.github/workflows/release-apk.yml` verifies source on tags. Signing and publishing remain outside that job. `.github/workflows/pages.yml` deploys the website separately. Follow `development/v4.1/STABLE_RELEASE.md` for package and certificate checks, and treat earlier Ghost build notes in `development/v4.1/TEST_PLAN.md` as historical.
