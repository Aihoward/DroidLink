# Project Ghost development status
Updated2026-12-16. Current branch: feat/v4.0-project-ghost. Isolated worktree: C:/Users/campe/.codex/worktrees/project-ghost/DroidLink. No remote push, merge, publication or release.

## Current deliverable
Ghost debug APK is installed and MainActivity launched successfully on the user's Odin3 (Android15/API35). App identity com.droidlink.app.ghost, launcher DroidLink Ghost Test, version3.7-ghost-dev. Stable com.droidlink.app remains3.7/code44 and was never replaced/uninstalled/cleared. User authorized separate Ghost installations and testing; do not replace production. No active MediaProjection or pending capture prompt. User asked to continue autonomously while away; rendering tests required no user action.
Final verification:86JVM unit tests and11actual Odin instrumented tests,0failures/errors/skips. Debug build succeeded. Actual separate manual render/display probes and a120second synthetic local stream also completed. This is an incomplete development checkpoint toward4.0, not a complete remote-latency overhaul.

## Accepted changes
- LatestAnalogUpdate retains one final pending analog state at existing10ms interval and flushes without waiting for another MotionEvent. Clears on reset/controller change/cleanup. Digital transport unchanged.
- Bounded LatencyWindow records scoped handler percentiles; Export-GhostHandler.ps1 exports selected numeric windows. ACK log field renamed to avoid e2e claim; original estimate arithmetic/UI labels still need review.
- ForwardFirstCapturerObserver submits captured frames to native VideoSource before optional diagnostic work; diagnostic exceptions do not prevent forwarding. Samples local forward duration1in30. Initial raw-capture FPS window corrected. No extra media queue/copy/thread.
- LowLatencyDisplayPolicy + ScopedClientDisplayPreference: existing Low Latency client VideoScreen requests supported same-resolution120Hz-class mode, does not downshift a faster current mode, skips Auto/Balanced and unsupported modes. Restores previous per-window preferredDisplayModeId on disposal/profile change. Android controls actual mode; global settings and user's selected preset unchanged. Existing settings explain preference. Other display rates such as90Hz not selected without measurement. Code milestone63ade82.
- Receive diagnostics corrected: max_decode_queue_size=1 is catch-up threshold, not hard cap. Experimental jitter settings did not justify default change.

## Controller heartbeat checkpoint (2026-12-16, finalized by Claude)
Codex left this work built and tested but uncommitted; Claude reviewed and committed it.
- AnalogStateHeartbeat: joiner resends the latest known analog state every ANALOG_HEARTBEAT_MS=250ms with a fresh local send time, so an idle stick cannot be left stale/stuck if a realtime analog packet is lost. Main-thread confined, one pending tick, restarts after every real transmit, stops on reset/cleanup/inactive control/no slot. Started (neutral) by the first KEY/DPAD so digital-only sessions also get a heartbeat; never overwrites known analog state.
- AnalogChangePolicy: exact return to neutral always sends; sub-0.01 nonzero noise still filtered.
- ControllerAxisDpadPolicy (host, protocol v3): analog snapshots no longer clear a held D-pad; reliable DPAD state is reapplied to axes 6/7 before injection.
- Receiver drop rule: only known sender capture backlog >300ms drops nonneutral analog; RTT/2 estimate no longer discards fresh state; neutral always applied.
Verification: 96 JVM unit tests 0 failures (work/ghost-heartbeat-final.log); 12/12 Odin instrumented tests with this source (work/ghost-stress-build.log), including real main-handler heartbeat start/stop. APK outputs/ProjectGhost/DroidLink-Ghost-heartbeat-debug.apk (SHA256 e26253e5b865ce2ff2cbb5ef64190e9221f319cef61c6c382f6ad9aa005e91cb) built but NOT yet installed: Odin was not on ADB. Install with tools/Ghost-BuildInstall.cmd once the Odin is connected and authorized. No two-device remote gameplay test of the heartbeat yet.

## Recovered environment
Official repo https://github.com/Aihoward/DroidLink cloned after no checkout found in normal project folders. Stable annotated tag v3.7 peels to e551bf9a01324ce7100227bbb1ba75ce4ea9754a. Pristine detached checkout at C:/Users/campe/Documents/Codex/2026-12-16/new-chat/work/DroidLink; built successfully with78original tests. Historical branches/tags enumerated; all historical branch contents not fully audited.
Isolated toolchain: C:/Users/campe/Documents/Codex/2026-12-16/new-chat/work/toolchain. JAVA_HOME=java/jdk-21.0.13.1+2, ANDROID_HOME=android-sdk, GRADLE_USER_HOME=gradle. Checked-in daemon criteria provisions Java25. Gradle9.5.0, AGP9.3.1, API package platforms;android-37.0, NDK27.0.12077973, AGP-selected Build Tools36.0.0, WebRTC144.7559.12. Downloads verified by checksums. Initial SDK install/path failures resolved. No signing keys or backend secrets exposed; production Mac signing material not recovered/needed for debug builds.

## Measured evidence and limits
See reports in this directory, raw JSON/CSVs and paired render-experiments data:
- ODIN_LOCAL_RESULTS.md: controller scheduling/JNI smoke tests; no game recognition claim.
- ODIN_VIDEO_RESULTS.md: direct hardware codec CPU/texture output comparison; no network/display.
- CAPTURE_BUFFERING_RESULTS.md: native capture-surface coalescing/local RTP/telemetry order.
- ODIN_SCREEN_CAPTURE_RESULTS.md + JSON: user-consented actual1280x720 MediaProjection30s,~122raw->60adapted fps; no codec/network/display in that run.
- ODIN_SCREEN_STREAM_RESULTS.md + JSON: actual capture->Qualcomm H264->local RTP/buffer->Qualcomm decode30s,1800encoded/1799decoded,0receiver drops/loss. Meanencode6.592ms/decode2.021ms/jitter18.213ms. Jitter includes first-packet/frame assembly to decode release. Not pure queue wait. Old probe did not set explicit startup bitrate, so not exact production Low Latency profile replication.
- JITTER_BUFFER_EXPERIMENTS.md:8fresh-process synthetic trials; removing pacing/forcingzero inconsistent or worse. No accepted buffer/default change.120ms source pause is not packet-loss/network-jitter simulation.
- RENDERING_DISPLAY_RESULTS.md:6paired visible renderer runs. All330callbacks; measured SFdesired-to-present median~26ms at60Hz vs11-12ms at120Hz. Default already120Hz in this workload, so no universal15ms or3.7 gain.127SFrecords/run, last~2s; not optical scanout/input-to-photon.
- Synthetic120s local H264 encode/decode->visible renderer:7200encoded/decoded,0receiver drops/loss,thermal0start/end. Interval buffer means10.772-11.561ms. Not MediaProjection/remote game/long endurance. Codec end timestamps and sink submission do not count unique physically displayed frames.
- Renderer overload:120ms GL-thread stall +240FPS burst,162synthetic inputs. Peak3refcounted buffer objects,drained0,final white sentinel rendered. Not actual heap-residency/texture-decoder overload test.
Never sum independent percentiles or overlapping receiver-processing/jitter/decode means. No physical input-to-screen, internet, TURN, network-loss conditioning, paired full3.7-v4 gameplay, recomp compatibility or sustained game thermal result exists.

## Test-harness corrections retained
Manual capture initially remained in Android single-app picker; first completion/log-loss explanation was not established. Fixed debug probe to request full-display consent and persist numeric stage/report; later actual runs independently verified. New capture sessions always require fresh manual consent; never automate approval.
Local peer test once stalled with Java lock held across native ICE calls; moved native calls outside callback-shared lock, reruns passed.
One late full-suite rerun received148/150outputs in standalone asynchronous codec benchmark; isolated rerun passed. Pinned decoder can intentionally discard texture output while previous texture callback pending, and fixed deadline input could bunch up after scheduling pauses. Direct codec latency benchmark now uses single in-flight input and no catch-up bursts, retains150/150 and120post-warmup sample assertions, reports actual submitted FPS. This is latency isolation, not a throughput test; independent real-time RTP/stall tests remain. Final full suite86/11 passed after correction. Do not aggregate new isolated pacing data with older fixed-deadline benchmark data as identical trials.

## Reproduction and deployment
Set toolchain environment above. Run sequentially:
.\gradlew.bat :app:testDebugUnitTest :app:assembleDebug :app:connectedDebugAndroidTest '-Pandroid.testInstrumentationRunnerArguments.ghostJitterTrial=99' --console=plain
Connected-test cleanup can remove Ghost/debug data: export reports before running it, then explicitly reinstall final Ghost APK and launch MainActivity. Check APK output metadata applicationId=com.droidlink.app.ghost before installing. Never install baseline debug APK over stable. Rendering debug activity modes/default/60/120/policy/stream/burst do not request capture. Stream accepts durationSeconds30..120. Details in RENDERING_DISPLAY_RESULTS.md. .kotlin/ generated cache ignored.
User-facing APK/reports mirrored to chat outputs/ProjectGhost. Source debug APK: app/build/outputs/apk/debug/app-debug.apk. Saved reports in repository are authoritative after test cleanup; don't assume old app-private files survive.

## Remaining work
Complete code/history audit, controller send-failure handling and short-trigger pulse review (heartbeat done, see above); two-device check that heartbeat fixes stuck-stick cases; correct ACK estimate arithmetic/labels; controlled receiver/network/congestion comparisons; actual capture through presentation timing under controlled load; physical input-to-photon measurement; longer gaming/thermal/power regressions; native-port compatibility verified against actual upstream builds. Signaling/Firebase/TURN runtime on Ghost untested. No need for user to buy a second device to continue independent work, but real remote-gameplay comparison needs a peer/external procedure. Keep unsupported game leads out of verified matrix.

## Rollback/security
Small local commits only; revert individual Ghost commits to back out changes. Never reset unknown edits. Preserve debug signing identity and separate package for updates. Remove only Ghost if user requests rollback; stable app/data untouched. Do not publish secrets, signing material, unrestricted RTCStats, consent tokens or session logs. Numeric exports whitelist fields and contain no images/SDP/ICE addresses. Capture and rendering probes are debug-only; no production UI redesign/signaling rewrite.
