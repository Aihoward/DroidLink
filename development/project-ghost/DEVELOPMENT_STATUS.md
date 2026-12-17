# Project Ghost development status
Updated 2026-12-16. Branch: feat/v4.0-project-ghost. No push, merge, release, or device installation authorized/performed.

## Recovery
No matching checkout found beneath Documents, Desktop, Downloads, source, AndroidStudioProjects or existing Codex worktrees. Official repository cloned into the chat work directory. New attached Git worktree created under C:/Users/campe/.codex/worktrees/project-ghost/DroidLink.
Stable annotated tag v3.7 peels to e551bf9a01324ce7100227bbb1ba75ce4ea9754a. main was 85350c8 at recovery; subsequent commits are website changes. Remote branches and local tags enumerated; historical branch contents are not yet fully audited.
Toolchain is isolated under C:/Users/campe/Documents/Codex/2026-12-16/new-chat/work/toolchain. Temurin JDK 21 and Android command-line tools downloaded with SHA256 verification. Gradle wrapper checksum enforced by wrapper. ADB installed; devices list empty.

## Changes
Added LatencyWindow.java and standalone tools/LatencyWindowCheck.java. MainActivity records local handler microseconds in a fixed 512-sample window and logs nearest-rank p50/p95/p99 alongside existing sampled logs. Recording does not allocate; snapshot copies/sorts only on report. Handler covers parsing, locks, backend dispatch and ACK submission, including non-input control messages. It excludes network, game and display. Rename ACK log field from e2eMs to estimatedControlPathMs; existing diagnostic model still contains estimates and needs UI labeling review.
Standalone JVM checks pass (empty, negative, zero, quantiles, rollover, invalid capacity, concurrent snapshots). Android integration and overhead have NOT been validated. No runtime tuning performed.

## Resume
Finish SDK/NDK installation, rerun pristine v3.7 build from work/DroidLink and branch build. Initial attempts overlapped NDK installation and failed CXX1101 (missing source.properties); do not treat as source failure. SDK package is platforms;android-37.0, not platforms;android-37. Unmodified application tests have not yet passed.
Then complete whole-codebase audit, instrument separate injection/capture/send scopes, export structured diagnostics, establish device baseline, and compare one change at a time. Phases 3-9 remain pending. No measured latency results or working v4 APK yet.

## Private configuration
Tracked Firebase resource configuration exists; values deliberately not printed. Confirm backend ownership and TURN credential service access before sessions. No production signing key recovered or required for local compilation. Keep any Mac signing material private; debug APK cannot update stable signing identity in place. Do not uninstall stable to work around signing.

## Rollback
All work is isolated from main. Review git diff and commits. Revert individual Ghost commits on this branch to return to stable behavior; retain this worktree and never reset/delete user edits. No remote refs changed.

Toolchain correction: gradle/gradle-daemon-jvm.properties pins daemon Java 25; wrapper provisioned Temurin 25.0.3 automatically. JAVA_HOME 21 is the launcher and standalone-check JDK. AGP selected Build Tools 36.0.0 automatically in addition to installed 37.0.0. Run Android builds sequentially to avoid shared SDK/cache contention.

## Completed build milestone
Pristine v3.7 checkout is clean and passed :app:testDebugUnitTest :app:assembleDebug (78 tests, zero failures). Ghost branch passed identical tasks (78 tests, zero failures/errors). Standalone LatencyWindow and numeric-exporter checks passed. Both debug APKs built locally. Initial NDK installation failures resolved. Android integration compiles, but device execution, overhead measurement, gameplay regressions and compatibility remain untested. APK still identifies as 3.7: this is an instrumentation checkpoint toward v4, not the completed overhaul. No installation, publication or latency improvement claim.
Next: connect and authorize Odin 3 and a second Android peer; obtain installation permission for these concrete APKs, collect paired baseline trials before tuning. Continue remaining independent audit/research and instrumentation coverage recorded above. Export script added at tools/Export-GhostHandler.ps1.

## Side-by-side device installation milestone
User explicitly authorized separate installation on 2026-12-16. Debug variant now uses applicationId com.droidlink.app.ghost, version 3.7-ghost-dev and launcher label DroidLink Ghost Test; release identity unchanged. Modified app/build.gradle.kts and added app/src/debug/res/values/strings.xml. Based on Android build-variant guidance: https://developer.android.com/build/build-variants . Build and all 78 unit tests passed after packaging changes. Verified output metadata package before adb install.
Installed successfully on connected Odin3 (Android 15 / API 35), launched MainActivity successfully via adb am start -W, process present immediately after launch. Both com.droidlink.app (3.7) and com.droidlink.app.ghost (3.7-ghost-dev) remain installed. Did not clear/uninstall/replace original app. Startup timing is an activity launch check, not a gameplay latency measurement.
Only one physical Android device available. Network sessions, remote gameplay latency, video/controller end-to-end behavior and separate-package Firebase/TURN runtime behavior remain untested. User wants latency improvement, not an obligation to obtain a second device. Continue independent code audit and locally verifiable improvements; paired gameplay validation remains pending a future peer session. No measured latency upgrade delivered yet. Installation authorization applies to this separate test package, not replacement of production.
Rollback: uninstall com.droidlink.app.ghost only if requested; keep original com.droidlink.app and its data. Future test APKs should retain the same Ghost package and local debug signing identity.
