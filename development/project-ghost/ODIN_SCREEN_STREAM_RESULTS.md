# Actual screen capture through local streaming: Odin results
2026-12-16. Actual user-consented entire-screen MediaProjection, Ghost debug package, Odin3 Android15/API35. JSON validated captureStarted=true, reason=automatic timeout, duration30010ms, nonzero decoded count. Android projection and capture foreground service confirmed stopped afterwards. Stable com.droidlink.app remains3.7/code44. No new runtime optimization in this results-only milestone.

## Observed path
Actual screen -> ScreenCapturerAndroid/SurfaceTextureHelper -> existing native VideoSource adapter -> H264 encoder -> two same-device PeerConnections/local ICE/RTP -> jitter buffer -> H264 decoder -> decoded texture sink count. Actual implementations: c2.qti.avc.encoder and c2.qti.avc.decoder. Both RTCStats mime types video/H264. No STUN/TURN/Firebase/audio/remote peer/controller/game/renderer/display measurement. No images or video recorded. Pattern workload is a moving rectangle/text, not a complex game scene.

## Saved results
Duration30010ms,1280x720, requested60fps, max bitrate3.5Mbps. Raw captured frames3656 (~121.83fps); native-adapted frames1800; encoded/sent/received frames1800; decoded sink frames1799 (~59.95fps). RTCStats framesPerSecond reported60 at the final sender and receiver samples. One frame between received and decoded at the immediate end snapshot is not recorded as loss/drop and may be in flight; no post-stop drained-frame test was performed.

| Measurement | Whole-run mean |
|---|---:|
| Encoder processing (totalEncodeTime/framesEncoded) | 6.592ms |
| Decoder processing (totalDecodeTime/framesDecoded) | 2.021ms |
| Receiver jitter buffer (jitterBufferDelay/emittedCount) | 18.213ms |
| Receiver processing (totalProcessingDelay/framesDecoded; overlapping scope) | 23.663ms |

These are RTCStats means, not per-frame median/p95/p99. Do NOT sum receiver processing with jitter/decode: scopes overlap. Do not present any sum as input-to-photon or internet latency. Five-second cumulative snapshots were differenced for the interval CSV. First interval includes startup; snapshots are sequential sender/receiver queries, not atomic aligned captures. Rates are approximate.

| Interval end seconds | Encode mean ms | Decode mean ms | Jitter-buffer mean ms |
|---:|---:|---:|---:|
| 5.010 | 6.703 | 2.131 | 16.667 |
| 10.010 | 6.517 | 2.013 | 20.090 |
| 15.010 | 6.647 | 1.977 | 18.957 |
| 20.010 | 6.607 | 1.993 | 18.595 |
| 25.011 | 6.553 | 2.027 | 17.881 |
| 30.010 | 6.523 | 1.983 | 17.073 |

See ODIN_SCREEN_STREAM_INTERVALS.csv for exact rounded derived intervals; raw values in ODIN_SCREEN_STREAM_REPORT.json are authoritative. Buffer means fluctuated rather than rising throughout this short run; this is not proof of sustained stability or an instantaneous queue bound.

Final receiver counters: packetsLost0, framesDropped0, NACK0, PLI0; one encoded/decoded keyframe. Sender qualityLimitationReason=none. Actual average RTP payload-counter bitrate~595898bps (~0.596Mbps), substantially below configured3.5Mbps ceiling due to simple content; no bandwidth-congestion test. Network jitter statistic0 is consistent with this local test, not an internet result.

Raw capture interarrival: last2048 intervals median8309us, p958594us, p998643us. Source-forward calls sampled one in30:122samples, median17us, p9534us, p99152us. These measure capture cadence and synchronous native source handoff under this workload, not capture age, encode execution or whole video latency. Unlike codec-only tests, actual encoder input was captured texture.

## Practical finding
Actual capture+hardware encode+local RTP+jitter+hardware decode ran near60fps on one Odin. The measured jitter-buffer mean is larger than each measured encode/decode mean and is a useful next investigation target. Do not zero the buffer based on a clean same-device trial: loss/jitter recovery, pacing, frame dependency and internet behavior remain untested. Compare profiles/receiver policies under controlled identical workloads before accepting a tuning change.

## Limits and next work
No physical input-to-screen or compositor/presentation timing, remote internet peer, paired3.7 comparison, complex game or thermal endurance test. Both codec ends share one SoC and may contend for resources.30seconds does not meet sustained-session testing. No further capture consent is needed merely to read this saved report; new MediaProjection sessions require fresh approval. Next useful experiments: longer controlled workload, bursts and stalls, receiver scheduling comparison and presentation timing, with measured justification and existing controller accuracy preserved.

## Reproduction
Debug CaptureProbeActivity requests Android full-display consent, connects local peers before starting capture and auto-stops after30seconds. files/ghost-capture-stage.txt should transition capturing-for-30-seconds -> finished-report-saved. Read app-private numeric files/ghost-stream-report.json via adb run-as. Verify report timestamp/mode/captureStarted and counters before claiming completion. This run was still capturing on the first read; five seconds later final report appeared. It completed normally without forced termination. No images retained/exported.
