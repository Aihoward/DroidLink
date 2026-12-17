# Project Ghost development status
Updated 2026-12-16. Branch feat/v4.0-project-ghost; stable base e551bf9a01324ce7100227bbb1ba75ce4ea9754a (v3.7). No pushes, merges or publication.

## Current state
Windows baseline recovered. Pristine v3.7 built and passed 78 unit tests. Current Ghost build passes 81 unit tests and four actual Odin 3 instrumented tests (zero failures/skips). New APK installed and launched on Odin with user authorization. Production com.droidlink.app remains version 3.7/code 44; Ghost is com.droidlink.app.ghost, launcher DroidLink Ghost Test. User authorizes continued testing/updating separate Ghost app. Only one Android device available; no requirement for user to buy another device.

## Changes completed
1. Bounded local-handler percentile window (LatencyWindow.java) and numeric-log exporter, plus scoped estimate log name.
2. Separate debug package and launcher label; release identity unchanged.
3. LatestAnalogUpdate replaces discard-only 10ms rate limiting with one latest pending trailing state. Prevents losing a final stick update in event silence. Original packet schema and rate limit retained; button path unchanged. Cancel pending state on neutral reset, controller changes and cleanup. Three deterministic regression tests added.
4. Odin tests verify real main Handler flush without new input, enumerate physical controller/H264 codecs, and exercise actual temporary native virtual controller creation, button down/up, axis writes, neutral reset and close. Tests do not establish game-side delivery or compatibility. No networking/game session or MediaProjection capture tested.

## Measured local results
ODIN_LOCAL_RESULTS.md explains scopes and limitations; ODIN_LOCAL_METRICS.txt contains only selected measurement log lines from two device runs. Final run synthetic neutral callback (40 trials): median 10.065ms, p95 10.080ms, p99 10.543ms. Backend-call axis writes (100 burst samples): median/p95/p99 2us, excludes InputReader/game/display. Neither is end-to-end latency. No measured remote improvement claimed. First run results retained separately in report.

## Environment and reproduction
Attached worktree: C:/Users/campe/.codex/worktrees/project-ghost/DroidLink.
Pristine stable checkout: C:/Users/campe/Documents/Codex/2026-12-16/new-chat/work/DroidLink (clean, detached v3.7).
Toolchain root: C:/Users/campe/Documents/Codex/2026-12-16/new-chat/work/toolchain. JAVA_HOME points to java/jdk-21.0.13.1+2; ANDROID_HOME to android-sdk; GRADLE_USER_HOME to gradle. Checked-in daemon criteria provisions Java 25 automatically. Gradle wrapper 9.5.0, API package platforms;android-37.0, NDK 27.0.12077973, AGP-selected Build Tools 36.0.0. Initial incomplete-install failures resolved. Downloads were SHA256 verified. No signing keys or backend secrets printed.
Run sequentially: .\gradlew.bat :app:testDebugUnitTest :app:assembleDebug :app:connectedDebugAndroidTest --console=plain . Device tests install only debug/test packages. Do not install baseline debug APK over production. Final APK metadata must show com.droidlink.app.ghost.

## Next work
Complete source audit (historical branch contents not fully audited). Address event-independent analog heartbeat/state reconciliation/send failure and short trigger pulses. Correct ACK estimates (RTT includes host work), scope metrics and UI labels. Audit video buffering/field-trial effectiveness against pinned WebRTC, collect hardware codec timings, evaluate congestion/profile behavior only with evidence. Current native-port matrix is unverified; do not claim support.
Paired remote gameplay measurements, actual input-to-photon trials, loss/TURN/direct routing and sustained thermal regressions remain pending a future peer. One-device tests cannot validate these. No v4 full overhaul completed yet; current APK intentionally retains version 3.7-ghost-dev.

## Modified files for latest milestone
MainActivity.kt, LatestAnalogUpdate.kt, LatestAnalogUpdateTest.kt, ExampleInstrumentedTest.kt, GhostLocalDeviceTest.kt and development/project-ghost reports. Earlier commits contain recovery, instrumentation and separate-package setup. Current worktree contains no unrelated user edits.

## Rollback and security
Revert individual Ghost commits on this isolated branch if needed; never reset unknown user changes. Production is untouched. Separate Ghost app can be removed only if requested; retain local debug signing identity for future updates. Tracked Firebase resources exist but live Firebase/TURN behavior in Ghost remains untested. Mac production signing material has not been recovered or required. Never publish secrets, keys or unrestricted session logs.

## Video investigation milestone (latest, 2026-12-16)
Completed pinned M144 source audit and actual hardware H264 encoder/decoder benchmark on Odin. GhostVideoCodecTest runs 150 synthetic frames per configuration, 30 warmup/120 measured, 720p at requested60Hz, 3.5Mbps, paired reversed CPU/texture decode output. c2.qti.avc.encoder and c2.qti.avc.decoder selected; baseline profile only advertised. Exact results/scope/limitations and references in ODIN_VIDEO_RESULTS.md; selected logs in ODIN_VIDEO_METRICS.txt.
Local texture-output codec round-trip medians ~8.0-8.1ms in documented paired rounds, excludes capture/RTP/jitter/render/display. This supports preserving existing texture path but is NOT a new v3.7-to-v4 speedup. No video tuning/default change accepted. Corrected WebRTCManager logs and BetaDiagnostics comment: max_decode_queue_size is a catch-up threshold, not hard queue cap. No dependency/codec/signaling change.
Final full validation: 81 unit tests, five physical Odin tests, zero failures/errors/skips; assembleDebug succeeded. Updated Ghost app installed/launched, stable v3.7/code44 verified present. Modified GhostVideoCodecTest.kt, WebRTCManager.kt, BetaDiagnostics.kt and development reports. No remote connection, MediaProjection screen recording, game session or physical input-to-photon measurement performed. Continue with texture-input encode, local PeerConnection/jitter, presentation and sustained thermal tests; do not treat this milestone as full video optimization completion. User has authorized tests possible with one Odin and continued separate-Ghost updates.
