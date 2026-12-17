# Odin jitter-buffer experiments
2026-12-16. Existing v3.7-derived receive defaults retained. No accepted new jitter-buffer optimization or claimed internet/gameplay gain.

## Why test
The actual-screen local-stream run reported18.213ms whole-run mean jitterBufferDelay/emittedCount. Pinned WebRTC's video_stream_buffer_controller.cc defines this as time from first packet received to decodable-frame release; includes frame assembly and scheduling, not exclusively intentional receiver queue wait. It excludes decoding/display. Sender startup and packet pacing are possible contributors, not established causes of the18ms value.

## Method actually executed
Eight separate Android instrumentation invocations on physical Odin3, Android15/API35. Fresh app process for every invocation because WebRTC field trials are process-global. Synthetic EGL moving rectangle -> SurfaceTextureHelper texture -> native source adapter -> H264 encoder -> same-device local ICE/RTP -> receiver buffer -> H264 texture decoder -> decoded sink.1280x720,120Hz requested source,60Hz adapter,3.5Mbps sender cap.960generated frames over8seconds with a120ms source pause at4seconds, plus300ms drain. This pause is NOT simulated packet loss, packet jitter or bandwidth congestion. No screen capture, microphone, room signaling, STUN/TURN or remote peer. No capture consent required for the synthetic surface.
First round order baseline/unpaced/zero; second reversed zero/unpaced/baseline. Sender-start cases tested afterwards, not interleaved: exploratory only. Two runs per case, short, no statistical confidence or sustained thermal control. Same-device producer/encoder/decoder share GPU/CPU. No images saved; numeric JSON only.

## Settings and results
Baseline: ForcePlayoutDelay min0/max60ms, ZeroPlayoutDelay pacing4ms/catch-up threshold1.
Unpaced: same max60ms, pacing0ms.
Zero: max0ms, pacing0ms.
Sender-start: baseline receiver policy, explicit2.5Mbps sender start bitrate,150kbps minimum and3.5Mbps maximum. This start setting already exists in production Low Latency mode; not a new app optimization. Earlier local probe omitted the explicit startup rate and therefore was not an exact reproduction of that production sender configuration. It did exercise actual hardware capture/streaming and remains a valid scoped measurement of its documented probe setup.

| Mode | Trial0 mean buffer ms | Trial1 mean buffer ms | Trial0/1 decoded-sink interval p99 ms |
|---|---:|---:|---:|
| Existing policy | 12.431 | 14.539 | 22.237 / 23.975 |
| Pacing removed | 14.676 | 15.181 | 25.796 / 26.225 |
| Forced zero playout | 13.534 | 10.496 | 22.968 / 20.893 |
| Existing sender start applied | 12.887 | 11.454 | 23.894 / 22.777 |

All eight decoded480frames; all final receiver counters framesDropped0/packetsLost0. Decoded count before pause238-239, after pause480. Largest decoded-callback gaps134.58-140.252ms include the intentional120ms source pause and frame cadence; not unexplained network latency. Sink interval quantiles are arrival-spacing measurements, NOT capture-to-decode latency or jitter-buffer percentiles. Buffer means are cumulative RTCStats delay/emitted averages, not per-frame percentiles. Initial mean vs post-pause-window mean must not be confused with source-pause recovery time.
Raw eight reports: jitter-experiments/*.json . Derived summary: JITTER_EXPERIMENT_SUMMARY.csv . Summary was exported BEFORE final regression-suite baseline trial99; paired trial0/1 results preserved separately and unchanged.

## Decision
Do not remove pacing: both observed trials were slower on the reported buffer mean and sink p99 than corresponding baseline trials. Forced-zero result is inconsistent (one slower than paired baseline, one faster); two trials and clean local routing are insufficient to accept a default change. Sender-start exploratory means overlap baseline variation; no causal improvement established. Packet-send-delay counter in sender-start trial0 was0.000872s over527sent packets (~1.65us/packet), not evidence of a large queued sender delay in that run. No controlled previous-probe packet-delay comparison exists.
Do NOT compare these synthetic means directly with the18.213ms actual-MediaProjection run to claim a reduction: input workload, duration, startup and producer are different. Preserve production settings and continue more representative controlled receiver/network/presentation investigations. A zero playout setting does not remove all measured jitterBufferDelay.

## Code/test changes
Added GhostJitterExperimentTest with validated experiment/trial arguments and persistent numeric results. LocalVideoLoopback debug helper now records bounded decoded-sink cadence, supports optional explicit startup bitrate and exports whitelisted packet counts/send-delay totals. No release runtime/default/signaling/controller changes. Experiments run only in isolated debug/test processes.

## Reproduction
Build :app:assembleDebug :app:assembleDebugAndroidTest with workspace toolchain and install only the Ghost app/test APKs. For each case force-stop only com.droidlink.app.ghost, then:
adb shell am instrument -w -e class com.droidlink.app.GhostJitterExperimentTest -e ghostJitterMode baseline -e ghostJitterTrial 0 com.droidlink.app.ghost.test/androidx.test.runner.AndroidJUnitRunner
Modes baseline/unpaced/zero/senderstart; trial must be1-3digits. Read files/ghost-jitter-<mode>-<trial>.json via adb run-as. Never change trials within a running capture session. No permissions or global device settings are bypassed/changed. Default full-suite invocation uses baseline policy; final validation used trial99 to preserve paired reports.

Pinned source:
https://github.com/livekit/libwebrtc/blob/0bbf3dd/video/video_stream_buffer_controller.cc
https://github.com/livekit/libwebrtc/blob/0bbf3dd/video/rtp_video_stream_receiver2.cc
https://github.com/livekit/libwebrtc/blob/0bbf3dd/modules/video_coding/timing/timing.cc
