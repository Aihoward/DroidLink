# Odin video latency investigation
2026-12-16. Physical Odin 3, Android 15/API 35. Existing WebRTC SDK 144.7559.12 unchanged. Development checkpoint: benchmark and diagnostic correction; no accepted video speedup/default tuning yet.

## Executed benchmark
GhostVideoCodecTest directly runs the pinned WebRTC HardwareVideoEncoderFactory and HardwareVideoDecoderFactory on the device. Synthetic changing luma stripes, I420 input, H264, 1280x720, requested submission cadence 60Hz, configured bitrate 3.5Mbps, 150 frames per run. First 30 frames warm up codecs; 120 matched timing samples retained. Two paired rounds reverse CPU/texture decoder-output order. All 150 frames decoded in every recorded run. Only constrained-baseline profile 42e01f was advertised by this factory on this device; no high-profile comparison was possible.
Actual implementation names: c2.qti.avc.encoder and c2.qti.avc.decoder. Timing uses same-device monotonic clocks and per-frame timestamps; no cross-device subtraction.

| Run | Decoder output | Encode median/p95/p99 ms | Decode median/p95/p99 ms | Submission-to-decoded callback median/p95/p99 ms |
|---|---|---|---|---|
| 0 | CPU I420 | 5.852 / 6.201 / 6.455 | 2.549 / 2.772 / 3.685 | 8.431 / 9.020 / 9.522 |
| 0 | Texture | 5.966 / 6.208 / 6.641 | 2.040 / 2.227 / 2.326 | 8.025 / 8.393 / 8.860 |
| 1 | Texture | 6.032 / 6.296 / 6.447 | 2.081 / 2.320 / 2.512 | 8.136 / 8.573 / 8.738 |
| 1 | CPU I420 | 6.046 / 6.337 / 6.597 | 2.682 / 3.034 / 3.275 | 8.789 / 9.325 / 9.633 |

Raw selected log lines: ODIN_VIDEO_METRICS.txt (initial paired comparison; later full-suite verification logs may be appended). Do not pool window quantiles or sum encode and decode percentiles. Texture decode median was 0.509ms and 0.601ms lower in these short paired rounds. This is a comparison of output paths, not a v3.7-to-Ghost improvement: the application already uses texture decoding and direct SurfaceViewRenderer.

## Scope and limitations
The encode measurement includes WebRTC codec input handling/copies and asynchronous codec output delivery. The decode measurement includes the decode worker hop, codec execution and callback delivery; texture mode includes SurfaceTexture callback handling. Combined timing runs from submission after synthetic luma generation to decoded callback. Excludes physical controller, game, MediaProjection, actual capture-to-encoder copies, RTP, jitter buffering, network, audio synchronization, SurfaceViewRenderer, compositor and display scanout. Encoder input here is CPU I420, not the app's captured texture path. This benchmark does not exercise actual PeerConnection codec negotiation/fallback.
Neither a display latency measurement nor a sustained game/thermal/load test. Simple striped content and short repeated runs are not representative of all games. Requested 60Hz pacing is not a measured streaming/rendered FPS assertion. No end-to-end improvement or profile optimum follows.

## Pinned-source audit
SDK release https://github.com/webrtc-sdk/android/releases/tag/v144.7559.12 maps to livekit/libwebrtc revision 0bbf3dd. Inspected exact pinned files, not current upstream defaults:
- https://github.com/livekit/libwebrtc/blob/0bbf3dd/video/video_stream_buffer_controller.cc : max_decode_queue_size determines a catch-up condition (CurrentSize greater than threshold); it is not a hard queue cap or a frame-dropping guarantee.
- https://github.com/livekit/libwebrtc/blob/0bbf3dd/modules/video_coding/timing/timing.cc : WebRTC-ZeroPlayoutDelay/min_pacing is recognized; catch-up can bypass pacing. Existing min=0/max=60ms settings qualify for its low-latency rendering path if actually applied at runtime. No proof of exact observed jitter delay from this direct codec test.
- https://github.com/livekit/libwebrtc/blob/0bbf3dd/sdk/android/api/org/webrtc/EglRenderer.java : latest pending frame replaces the previous pending frame. One render runnable may still be posted per incoming frame; no unbounded retained-video-frame queue identified here.
- https://github.com/livekit/libwebrtc/blob/0bbf3dd/sdk/android/src/java/org/webrtc/AndroidVideoDecoder.java : MediaFormat low-latency flag is not set by this implementation. Current public factory API does not expose that setting. Avoid private API reflection or an unbenchmarked codec rewrite.
- https://github.com/livekit/libwebrtc/blob/0bbf3dd/sdk/android/src/java/org/webrtc/HardwareVideoEncoder.java : existing encoder queue control and MediaCodec handling retained.
The shipped arm64 library contains both ForcePlayoutDelay and ZeroPlayoutDelay trial strings, corroborating availability rather than proving runtime effect.

## Changes and next experiments
Added repeatable hardware codec test, corrected receive queue diagnostics/comments to say catch-up threshold and hardQueueCap=false. No decoder factory/profile/bitrate/playout defaults changed because this evidence does not justify those changes. Existing controller fix remains.
Next useful tests: texture-input encoder path, complete local PeerConnection/RTP loopback with jitter stats, real surface swap/presentation timing, controlled decode bursts and thermal runs. MediaProjection tests need Android capture consent; never bypass it. Real internet latency and game input-to-screen comparison still require a peer or external physical procedure.

## Reproduction
Set workspace toolchain environment per DEVELOPMENT_STATUS.md. Run .\gradlew.bat :app:connectedDebugAndroidTest '-Pandroid.testInstrumentationRunnerArguments.class=com.droidlink.app.GhostVideoCodecTest' --console=plain . Capture selected results with adb logcat -d -s GhostVideoTest:I '*:S'. No Firebase, TURN, room creation, screen capture or microphone is used by this test. It installs only the authorized Ghost debug/test package.
