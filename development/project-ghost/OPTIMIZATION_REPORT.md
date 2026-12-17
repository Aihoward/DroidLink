# Optimization report
Current checkpoint2026-12-16; isolated Project Ghost branch, no public release.

Accepted, scoped changes:
- Retain/flush final analog state after existing10ms limiter. Source-confirmed lost-final-event failure; deterministic regression and actual Odin scheduling checks passed. Digital button path preserved.
- Forward capture to native VideoSource before optional diagnostics; isolate telemetry exceptions and sample local handoff. Android order/failure tests and actual consented capture run completed. No claimed numerical full-screen/game latency gain.
- Existing Low Latency client video requests a supported same-resolution120Hz-class window mode and restores previous preference. Six paired/reversed visible renderer experiments found SFdesired-to-present medians~26ms at60Hz vs11-12ms at120Hz. Default test mode was already120Hz: gain is conditional on otherwise running60Hz, not a universal3.7 upgrade. Android may ignore preference. Other profiles/global settings unchanged.90Hz not selected without measurement.

Evidence: RENDERING_DISPLAY_RESULTS.md, RENDER_DISPLAY_SUMMARY.csv and raw render-experiments data. Two-minute synthetic local H264 stream through visible renderer completed7200encoded/decoded frames with0reported receiver drops/loss, thermalstatus0start/end. Renderer120ms-stall/240FPS-burst retained at most3refcounted buffer objects and drained to0; final synthetic frame verified. Counts do not prove all7200unique physical presentations or sustained game stability. No bitmap/video files saved.

Rejected/unaccepted experiments: removing decode pacing and forcingzero playout did not consistently beat existing receiver policy in eight short local trials. Kept codec/jitter/buffer/controller transport defaults; no signaling overhaul. Whole-run jitter statistic includes first-packet/frame assembly to decode release, not pure intentional wait. Sender startup setting already exists in production; testing it did not establish a new gain.

Final checks:86unit tests and11actual Odin tests passed, plus manual visible/capture/stream probes with explicit scopes. Standalone codec fixture was corrected to single-input/no-catchup latency isolation after intermittent148/150output failure; retains150/150assertion. Separate throughput/stall tests preserved. See current DEVELOPMENT_STATUS.md for exact reproduction and failure history.

No measured internet/game input-to-screen improvement, paired full3.7-v4 comparison, external scanout measurement, long gaming/thermal/power regression or verified recomp compatibility yet. Never sum independent/overlapping timing scopes into a fabricated total.
