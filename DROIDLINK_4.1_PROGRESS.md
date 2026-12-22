# DroidLink 4.1 · Development handoff

**Phase 1 · repository audit and roadmap**

Local branch `feat/v4.1-friends` in the attached DroidLink worktree. Do not start Phase 2 until the owner approves the roadmap. No production operations, paid infrastructure, publishing or remote Git updates are authorized by this checkpoint.

## 2026-12-22 · Audit milestone

| Item | Record |
| --- | --- |
| Base | [PR #16](https://github.com/Aihoward/DroidLink/pull/16) head `a4abba7ff6f161330c06ad27bba50474d7506c36`, branch `feat/v4.1-recovery-friends`, open against `release/v4.0-stable` at `ba85168`. The source already declares 4.1 / 48. Stable 4.0 / 47 is the upgrade reference. |
| Completed | Inventoried 208 tracked paths, compared against the stable tag, traced identity, social actions, presence, notifications, focus and session teardown, reviewed RTDB rules and ran baseline checks. All existing features predate this branch. |
| Files and data | Added `DROIDLINK_4.1_ARCHITECTURE.md` and this log. No application, build, workflow, schema, rule, Firebase setting or version edits. The emulator used synthetic data only. |
| Decisions proposed | Extend the current repository, link the current UID for recovery, keep guest play independent, enforce protected admission before sharing the join path, defer social alerts while busy. Preserve the PR’s recovery work untouched. |
| Open risks | Previously reported Firebase Auth configuration failure, anonymous credential loss, room ownership and seat authorization, block cleanup, stale invite consumption, timer fan-out, focus and busy state. See the architecture audit. |
| Next at this milestone | Finish the ordered roadmap and cost estimate, validate document references and present the approval decision. |

### Baseline evidence from this audit

* Local macOS, Android Studio JBR 25.0.2, API 37, NDK 27.0.12077973. Ran `./gradlew --console=plain :app:testDebugUnitTest :app:lintRelease :app:compileReleaseKotlin` on unchanged source. Gradle succeeded. JUnit XML across 27 suites reports **128 tests, 0 failed, 0 errors, 0 skipped**. Release Kotlin compilation succeeded. Release lint XML reports **0 errors, 50 warnings, 1 hint**. Use this count for this run. Older Windows notes report 49 warnings.
* Copied the checked-in rules, `firebase.json` and `tools/friend-rules-tests/` to a scratch directory. Installed dependencies there, used Node 24.19.0, Firebase CLI 16.0.1 and RTDB emulator 4.11.2. Ran `firebase emulators:exec --only database --project demo-droidlink "npm test --prefix tools/friend-rules-tests"`. **1 scenario passed, 0 failed**. Compared the rules and test source with the checkout. Negative permission assertions are expected. The suite models synthetic authenticated users and an anonymous room write. It does not exercise real sign-in, server host identity or simultaneous enrollment.
* No APK assembled, signed, installed or published. No device, instrumented, gamepad, multi-device, performance, upgrade, live Auth, production rules, TURN or live service tests. The repository’s `GhostServicesSmokeTest` can create a real room and request credentials. It was deliberately excluded.
