# Capture and buffering checkpoint: Odin 3
2026-12-16. Branch feat/v4.0-project-ghost. Android 15/API35, pinned WebRTC 144.7559.12. Actual single-device tests; no claim of internet/gameplay latency improvement.

## Production change
ForwardFirstCapturerObserver forwards captured frames synchronously into the existing VideoSource observer before optional logging, FPS diagnostics and UI diagnostic updates. Previously that optional work preceded forwarding on diagnostic frames. Frames are neither retained nor copied by this wrapper and no additional queue/thread is introduced. Diagnostic exceptions are reported after forwarding and do not prevent submission or the following frame. Delegate exceptions still propagate. Lifecycle callbacks continue to reach the original observer.
One in 30 forwards is timed with System.nanoTime in a fixed 512-sample window. CAPTURE_FORWARD_US logs sampled local forward-call p50/p95/p99 every existing five-second FPS report. This excludes encoder execution, network and display; sampled percentiles do not represent all frames or game latency. Fixed initial raw capture-FPS window so the first frame starts the interval instead of counting as an extra elapsed interval.
Measurable justification: actual-device regression test proves delegate delivery precedes diagnostics and continues after two simulated diagnostic exceptions, with identical VideoFrame object. No numerical real-screen latency gain is established; optional work is moved off that frame's pre-submission path, while it can still occupy the capture thread afterwards.

## Tests performed
81 local JVM tests and 8 actual Odin instrumented tests pass; zero failures/errors/skips on final run. New GhostBufferingTest covers:
1. Real EGL producer surface -> SurfaceTextureHelper, same type of helper used by screen capture. First delivered texture deliberately retained for 120ms. Produced 31 frames; helper delivered 3 frames and reached the newest final timestamp. This exercises existing latest-texture coalescing under a stall, not MediaProjection. Small callback count means percentile estimates are not robust and must not be generalized.
2. Two actual PeerConnections on the same Odin with local ICE candidates and in-memory SDP exchange. No Firebase/STUN/TURN, rooms, microphone or screen sharing. Hardware-preferred codec factories and H264 preference match app policy. Synthetic 640x360 CPU I420 source offered 360 frames at requested120Hz, source adapter target60Hz, then 500ms drain. Final run: 171 decoded sink frames; RTCStats framesDecoded=171, framesDropped=1; jitterBufferDelay/emittedCount mean 6.4730465ms. This cumulative short-run jitter statistic is not p95/p99, a hard bound or physical input-to-screen latency. Intentional source adaptation drops differ from receiver framesDropped. Frame counts alone do not prove a bounded native queue.
3. Forwarding order, unchanged frame identity, telemetry failure isolation, lifecycle forwarding and one-in-30 timing sample behavior on Android.

Initial filtered buffering test run reported 171 decoded frames and 6.0137093ms mean jitter-buffer delay. Raw selected log lines from retained logcat are in ODIN_BUFFER_METRICS.txt. Values depend on short-run scheduling and startup.

## Test harness correction
First combined suite stalled in the new local-peer test. Candidate exchange held a Java lock across native WebRTC calls, creating a lock-order risk. Removed native calls from that critical section, stopped only Ghost's process, and reran. Final combined eight-test suite passed. This was test-harness code, not a production signaling overhaul. Keep native calls outside callback-shared locks.

## Findings and limits
Existing SurfaceTextureHelper coalesces updates while a texture is retained; adding another application capture FIFO is not justified. Existing source adaptation and receive settings support this local test without changing buffer constants. No new cap, playout delay, bitrate, codec or adaptation default introduced. Actual MediaProjection, texture-input encoder and renderer/display path have not been tested together. No private screen contents were captured. Real screen capture requires Android's explicit share-screen consent, which was not requested during these tests.
Three-second local ICE trials do not exercise network loss/jitter, TURN, internet routing, game performance, thermal stability or sustained frame buildup. Next: actual consented MediaProjection timing, controlled longer bursts/stalls, live source-forward samples, texture-input encode and presentation timing. Preserve working pipeline until these measurements justify further tuning.

## Reproduction and rollback
Use the isolated toolchain environment in DEVELOPMENT_STATUS.md. Run .\gradlew.bat :app:testDebugUnitTest :app:assembleDebug :app:connectedDebugAndroidTest --console=plain . Filter GhostBufferingTest for faster local investigation. Only Ghost debug/test packages are installed. Current Ghost APK installed/launched successfully; original package com.droidlink.app remains v3.7/code44. Revert this milestone's commit to restore diagnostic ordering; don't reset/delete unknown edits or touch production.

Pinned-source references reviewed:
https://github.com/livekit/libwebrtc/blob/0bbf3dd/sdk/android/api/org/webrtc/SurfaceTextureHelper.java
https://github.com/livekit/libwebrtc/blob/0bbf3dd/sdk/android/api/org/webrtc/VideoSource.java
