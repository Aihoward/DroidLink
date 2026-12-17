# Testing guide
## Build
Set JAVA_HOME to the isolated Temurin JDK; ANDROID_HOME to work/toolchain/android-sdk; GRADLE_USER_HOME to work/toolchain/gradle (all under this chat directory). Run .\gradlew.bat :app:testDebugUnitTest :app:assembleDebug --console=plain in pristine stable checkout first, then Ghost worktree. Install SDK platforms;android-37.0, build-tools;37.0.0 and ndk;27.0.12077973 completely before building. Check native source.properties exists. Never change dependency versions merely to hide an incomplete SDK installation.
For standalone utility checks: javac -d build/ghost-check app/src/main/java/com/droidlink/app/LatencyWindow.java tools/LatencyWindowCheck.java; java -cp build/ghost-check LatencyWindowCheck.

## Physical benchmark (pending)
Connect Odin 3 with USB debugging and authorize its ADB prompt. Obtain explicit permission before installing any development APK. Preserve existing app data/signing compatibility. Two Android devices are needed for end-to-end sessions.
Use randomized paired v3.7/Ghost runs, same game replay/scene and network settings, warm-up 2min, measured 10min minimum, at least three paired repetitions; add 30-60min thermal runs. Compare local handler quantiles separately from video interval means. Record profiler overhead with diagnostics enabled/disabled.
Use a controlled Linux router/AP with tc netem on both directions. For desired RTT 20/40/60/100ms apply half the added RTT per direction, subtracting measured baseline where practical. Include excellent LAN, jitter with documented distribution/seed, 1/3/5% loss, bandwidth saturation, verified direct and TURN paths. Report whether loss applies each direction or combined. Verify conditioner with probes and selected ICE candidate pair. Windows host-only shaping may not affect Android-to-Android P2P traffic.
Film button actuation/contact indicator and remote game's first visible response together at >=240fps with fixed exposure. Collect >=100 trials; report quantization (~4.17ms/frame at 240fps), actuator ambiguity and confidence interval. Phone screen recordings cannot establish physical input-to-photon latency.
Regress create/join, direct/TURN, video/audio, P2/3/4, controller reconnect, network loss, pause/resume, host/client disconnect, neutral states, short taps, chords, triggers and thermal runs. Test emulators before any default changes. External controller actuation/photodiode equipment improves precision where available.

Export selected numeric summaries: .\tools\Export-GhostHandler.ps1 -LogPath <local-logcat.txt> -OutputPath <handler.csv>. This excludes arbitrary raw log text/credentials. Windows overlap and include mixed control-message types; do not aggregate their quantiles as if individual trials. Separate host/client captures and identify run metadata externally.

Toolchain correction: gradle/gradle-daemon-jvm.properties pins daemon Java 25; wrapper provisioned Temurin 25.0.3 automatically. JAVA_HOME 21 is the launcher and standalone-check JDK. AGP selected Build Tools 36.0.0 automatically in addition to installed 37.0.0. Run Android builds sequentially to avoid shared SDK/cache contention.

Single-Odin video benchmark: run GhostVideoCodecTest via instrumentation class filter (ODIN_VIDEO_RESULTS.md). 720p/60 requested synthetic I420 -> hardware H264 -> CPU/texture output. This does not require a peer or capture consent, and does not establish RTP/jitter/render/gameplay latency.

GhostBufferingTest runs same-device local ICE/SDP with no signaling backend and a synthetic EGL capture surface. Does not capture the screen or bypass MediaProjection consent. Use CAPTURE_BUFFERING_RESULTS.md for scopes and test-harness lock-order notes.
