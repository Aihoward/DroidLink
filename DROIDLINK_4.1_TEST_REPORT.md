# DroidLink 4.1 · Local validation report

**22 December 2026 · `feat/v4.1-friends` · implementation `2f51b84`**
Scope includes code based on [PR #16](https://github.com/Aihoward/DroidLink/pull/16). Production and device release gates remain open.

## Results

| Check | Observed outcome | Evidence |
| --- | --- | --- |
| Baseline at `a4abba7` | 128 JVM tests passed, one original rules scenario passed, release Kotlin compiled, lint 50 warnings, one hint, zero errors | Original audit in [progress](DROIDLINK_4.1_PROGRESS.md) |
| Current JVM suite | **133 passed** across 27 suites, zero skipped, errors or failures | `app/build/test-results/testDebugUnitTest/TEST-*.xml` |
| Release Kotlin | **Passed** | `:app:compileReleaseKotlin` and generated `FRIENDS_LOCAL=false` |
| Release lint | **0 errors, 51 warnings, 1 hint** | `app/build/reports/lint-results-release.xml`. Includes dependency, KTX, resource and naming warnings. One newer-version notice covers the added coroutine adapter. |
| Node suite | **30 passed**, zero failed, skipped or canceled | `tools/friend-rules-tests/social.test.mjs` with local Auth and RTDB, generated rule comparison and offline migration fixtures |
| Android instrumentation | **3 passed**, zero skipped, errors or failures | `app/build/outputs/androidTest-results/connected/debug/`. Dedicated Android 14 virtual device with both local Firebase emulators. |
| Signed in-place update | **Blocked** | Stable signing variables unavailable. Release Friends disabled. No beta, distribution, tag or production rollout. |

## Coverage and limits

**FriendsSmokeTest** used Compose clicks and key events. It connected an anonymous test user, entered a handle, rotated to landscape, selected tabs with D-pad right and center, canceled the sign-out confirmation and recreated MainActivity. The same Friend ID returned. This does not simulate a hardware controller, full process death, data clear or uninstall.

**FriendsRoomTest** used two Android Firebase SDK identities on one AVD. The visitor found the host by ID and sent a request. After acceptance, disconnecting only the visitor cleared online status and reconnecting restored it. The host stored synthetic SDP. The visitor had no alert during a busy state, received one on return, claimed P2, used one deliberate recovery, obtained a new token, then released both the claim and seat pointer. A separate test used a generated guest code, assigned P2–P4, rejected overflow, released P3, reassigned P3 and retained the replacement during stale cleanup. The checks exercised room management without a real video or input stream.

**Node** covered crossed sends, mirrored writes, recipient roles, duplicates, declines, cancellation, removal, block races, visibility, renamed profiles, exact handles and lookup, rate limits, anonymous linking, verification, sign-out and sign-in on a fresh SDK client. It also covered invalid and stale invites, protected signal access, full rooms, P2/P3 and a race for P4, replay, recovery expiry, a stale host heartbeat, 1,000 fixture links, query limits and a synthetic legacy migration. The fixture checks result sizes. It provides no claim about production throughput.

**JVM** includes pre-existing controller, profile, session, compatibility, quality and recovery policy checks. Added coverage includes handle and UID rules, status aggregation, clock skew and a no-relay local build guard.

## Failures corrected during development

* Original tests exposed one-directional keys and unsafe graph transitions. Both mirrors are now checked at commit.
* Re-resolving the database after `useEmulator` lost the configured endpoint. The Android repositories now use a retained instance.
* Landscape focus and account state carried between tests were corrected. The combined set was rerun.
* Fresh timestamps sometimes arrived slightly ahead of the device. The client admits up to 750 ms future skew and preserves maximum age. Server admission still uses server time.
* A guest slot transaction initially saw an empty local cache and aborted. The server can now retry against the current record and a mismatched owner still cannot release a replacement.
* Recovery originally failed on an absent timestamp in the rule expression. Presence of the marker is now checked before the comparison. Ordinary exit and expired grants fail re-entry.

## Reproduce

Use the Android SDK 37 build configuration, NDK 27.0.12077973 and JDK 25. This run used macOS, Node 24.19.0, Firebase CLI 16.0.1, Database emulator 4.11.2 and an isolated Android 14 arm64 AVD.

```sh
./gradlew --offline --console=plain :app:testDebugUnitTest :app:compileReleaseKotlin :app:lintRelease
npm ci --prefix tools/friend-rules-tests
npx --yes firebase-tools@16.0.1 emulators:exec --only database,auth --project demo-droidlink "npm test --prefix tools/friend-rules-tests"
```

Gradle offline mode requires cached dependencies. The Node suite ran from an isolated copy of the candidate rules, configuration and tests. For the device run use only the two named classes with `adb reverse` as documented in `tools/friend-rules-tests/README.md`. No live Ghost service probes ran. The temporary emulator was shut down after testing.

## Still unverified

No physical Odin, Retroid or phone, live Auth provider or server connectivity, real multiplayer invite over WebRTC, video, audio, gamepad injection, gaming emulator compatibility, NAT traversal, commercial relay, battery profile, extended memory measurements, production migration or signed upgrade was tested. See the [manual checklist](DROIDLINK_4.1_MANUAL_TEST_CHECKLIST.md).
