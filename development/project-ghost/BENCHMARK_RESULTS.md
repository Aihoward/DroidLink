# Benchmark results
No v3.7/v4 gameplay benchmark samples exist. No median/p95/p99 latency improvement is claimed. LatencyWindow synthetic correctness checks passed; they are not performance measurements. Android app tests/build pending.

For every run record commit, APK SHA256, device models/OS, refresh rate, game/version/scene, controller profile, capture resolution/FPS, bitrate/audio, route, thermal start/end, power mode, network conditioner config/seed, duration and logging state. Store individual raw scoped samples and sample count, not only percentiles.

Build validation completed: 78 Android local JVM unit tests passed on each source; standalone bounded-window/export correctness checks passed. These are correctness/build results, not gameplay benchmarks.

Latest controller correction: 81 unit tests and four Odin tests pass. Actual scoped local samples in ODIN_LOCAL_RESULTS.md and ODIN_LOCAL_METRICS.txt; no remote comparison or input-to-screen result.

Video checkpoint: 81 unit tests + 5 actual Odin tests passed. Hardware H264 synthetic CPU/texture-output paired timings and scoped raw results: ODIN_VIDEO_RESULTS.md / ODIN_VIDEO_METRICS.txt. Not a stable-vs-Ghost remote comparison.

Capture/buffering: see CAPTURE_BUFFERING_RESULTS.md and ODIN_BUFFER_METRICS.txt. Final local jitter-buffer mean6.473ms; no remote/full-pipeline comparison. 81 unit and8 device tests pass.

Actual user-consented MediaProjection completed:1280x720 for30008ms,3657raw/1800adaptedframes;122sampled source-forward median5us/p9931us. Detailed scope/raw JSON: ODIN_SCREEN_CAPTURE_RESULTS.md and ODIN_SCREEN_CAPTURE_REPORT.json. Capture intervals are cadence, not frame age.

Actual captured-texture hardware encode/local-RTP/decoder run verified:30.010s at1280x720,~60fps,1800encoded/1799decoded,0receiver drops/loss. Whole-run means encode6.592ms/decode2.021ms/jitter-buffer18.213ms. Raw report/interval CSV and scopes: ODIN_SCREEN_STREAM_RESULTS.md. Not physical gameplay or3.7-v4 improvement.

Jitter experiments:8isolated Odin runs,all480decoded/0receiver drops-loss; no consistent gain from removing pacing/forcingzero. Raw data and scopes in JITTER_BUFFER_EXPERIMENTS.md. Full validation81unit+10device tests pass.

Rendering/display:6paired visible mode tests,~26ms SFdesired-to-present median at60Hz vs11-12ms at120Hz (defaultalready120). Accepted scoped LowLatency120Hz windowpreference; no universal/end-to-end gain claim. Two-minute synthetic encode/RTP/decode/visible-render stream7200decoded/0receiverdrops-loss; thermal0/0. Stresspeak3livebuffers,drained0,latestsentinelverified. Final86unit/11Odin tests pass after codec-latency fixture correction. Raw reports and scopes:RENDERING_DISPLAY_RESULTS.md.
