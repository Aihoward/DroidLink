# Optimization report
No runtime optimization accepted. Existing low-latency policies must be benchmarked before changing defaults. Local bounded handler timing and a more accurate ACK log field name are instrumentation work, not evidence of reduced latency. Android integration and measurement overhead pending.

First accepted controller correction: replace discard-only analog limiter with one trailing latest-state callback at existing 10ms boundary. Evidence: source-confirmed missing final neutral and deterministic regression tests; real Odin delivery test passed. This removes an unbounded event-silence failure mode, not evidence of lower general network or video latency. See ODIN_LOCAL_RESULTS.md.

Video checkpoint: actual Odin H264 encode/decode paired CPU/texture-output benchmarks and pinned dependency audit completed. Preserved existing texture path/default settings. Corrected misleading hard-queue-limit diagnostics. No claimed new video speedup. See ODIN_VIDEO_RESULTS.md.

Capture callback forwards before optional logging/UI diagnostics; automated Odin test verifies ordering/failure isolation. New source-forward timing sampled1/30. No numerical real-screen speedup claimed. Existing capture coalescing/local native source adaptation validated; no new FIFO or arbitrary buffer-default change.

Receiver-buffer experiment decision:retain existingdefaults. Removed pacing worse in both observedpairs; forcedzero varied and untestedunderpacketloss. No safe jitter optimizationaccepted. Earlier18ms statisticincludesframeassembly; syntheticcase meansarenotrealcaptureA/Bgains. See JITTER_BUFFER_EXPERIMENTS.md.
