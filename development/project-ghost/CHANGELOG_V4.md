# v4 development changelog
Unreleased, incomplete. Created isolated feat/v4.0-project-ghost branch from exact v3.7 source. Added bounded local controller-handler percentile instrumentation with standalone JVM correctness checks. Clarified ACK estimate log field. Added initial audit, recovery notes and benchmark procedure. No profile/codec/transport defaults changed. No published APK, device measurements or verified recomp support.

Debug test APK now installs separately as DroidLink Ghost Test (com.droidlink.app.ghost). Installed and launched on Odin 3 with user permission; original v3.7 verified present. All 78 unit tests pass. Remote gameplay tests pending.

Retain and flush final analog state after the rate-limit window; cancel pending state on reset/change/cleanup. Added scheduler regression tests and Odin instrumented tests. Local results in ODIN_LOCAL_RESULTS.md.

Added physical hardware H264 codec benchmark for CPU and texture decode output. Corrected diagnostics: decode queue setting is a catch-up threshold, not a hard cap. 81 unit tests and 5 Odin tests pass. No video defaults changed; no new video speedup claimed.

Forward capture frames before optional telemetry; isolate diagnostic exceptions; add bounded sampled source-forward durations and fix first FPS window count. Added actual Odin surface/backpressure/local-RTP tests. 81 JVM and8 device tests pass; Ghost updated separately.

Verified debug consented screen-capture probe on Odin: persistent numeric report, automatic30s stop, native source adapts ~122rawfps to~60fps. No screen pixels retained; encoder/network/display not included.

Verified real screen capture through Qualcomm H264 encoder, same-device RTP/jitter buffer and Qualcomm H264 decoder. Numeric report saved/exported;~60fps for30s, no reported receiver drops/loss. No new video tuning/default change.

Added isolated jitter/pacing/sender-start experiments with savednumericresults and decodedcadencediagnostics. No receiverdefaultchange;81unit/10Odin tests pass.

Low Latency client video now requests a supported same-resolution120Hz-class window mode and restores prior preference on exit/profile change. Auto/Balanced/globalsettings unchanged; existing settings describe behavior. Added visible rendering, SFpresentation comparisons,120s local visible-stream and render-stall probes. Final86unit/11Odin tests pass; standalone codec latency fixture keeps150/150assertion with single-inflight/no-catchup pacing. No codec/jitter defaults changed.

Controller heartbeat: joiner resends latest analog state every 250ms when idle, exact neutral always sends, host keeps held D-pad through analog packets, receiver drops only known >300ms capture backlog. Added tools/Ghost-BuildInstall.cmd. 96 unit / 12 Odin tests pass. Ghost APK rebuilt; install pending Odin ADB connection.

Digital resync: joiner resends RESET plus currently held buttons, D-pad and sticks after a failed button send or a control-channel reopen, so lost releases cannot stick. Short trigger taps are no longer erased by the 10ms analog limiter. 106 unit / 12 Odin tests pass; Ghost reinstalled.

Added single-device controller loopback test over real DataChannels: lost-release resync and fast trigger taps verified on Odin. Fixed missed OPEN callback when a recreated channel opens before its observer is attached. 107 unit / 14 Odin tests pass.

Corrected controller ACK timing (inject time no longer counted 1.5x; host now receives network-only RTT) and renamed the partial video component sum so it is not presented as frame age. 110 unit / 14 Odin tests pass.

Join fix: a failed first connection attempt no longer shows the in-game screen as 'reconnecting' and now times out cleanly instead of waiting forever. 111 unit / 14 Odin tests pass.

Host cleanup: declining screen capture or a screen-share failure now deletes the room instead of leaving it joinable. Added opt-in live Firebase/TURN smoke test; passed on Odin for the Ghost package.

4.0 beta RC: version 4.0-beta (code 45), Low Latency shown as Competitive, release notes drafted. 112 unit / 16 Odin tests and live smoke pass. Not published.
