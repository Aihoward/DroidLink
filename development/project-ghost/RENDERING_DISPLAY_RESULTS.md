# Rendering/display measurements: Odin
Development checkpoint2026-12-16. Details below cover visible SurfaceViewRenderer and compositor timing, not physical input-to-photon. No screen-capture prompt or recording required: all visual input is generated synthetic texture.

## Measured renderer path
Debug RenderProbeActivity uses the pinned SurfaceViewRenderer as production does: shared EGL context, hardware scaler enabled, FPS reduction disabled, aspect-fit, no mirror. Synthetic1280x720 texture input,330frames at requested60Hz, first30warmup,300retained samples. One input frame at a time, waiting for completion: deliberately excludes overloaded renderer queue behavior. A scale-zero FrameListener adds no bitmap readback but adds test callback/registration overhead. Pinned default EglRenderer calls it after synchronous eglSwapBuffers; it measures local submission to post-swap callback, NOT display visibility. Per-run ~1second mode-settle period before frames.

## Paired display comparison
Window default/60Hz/120Hz, then reversed120/60/default. Only benchmark-window preferences changed; global refresh/power settings untouched. App reported requested actual mode60 or120 and Choreographer callbacks corroborated ~16.67ms or8.33ms cadence. Source stream remained60FPS. Six runs completed all330callbacks.

| Mode | Trial | Render-submit median / p99 ms | SF desired-to-present median / p99 ms |
|---|---:|---:|---:|
| Default (120Hz observed) | 0 | 0.125 / 5.427 | 11.360 / 18.514 |
| Default (120Hz observed) | 1 | 0.122 / 4.760 | 11.822 / 18.507 |
| 60Hz request | 0 | 0.117 / 0.244 | 26.009 / 28.511 |
| 60Hz request | 1 | 0.113 / 0.179 | 25.927 / 28.310 |
| 120Hz request | 0 | 0.128 / 4.415 | 11.408 / 18.524 |
| 120Hz request | 1 | 0.125 / 5.006 | 11.682 / 18.465 |

Higher refresh had a slower post-swap callback tail in these serialized tests but earlier compositor presentation. Choosing by swap-return timing alone would favor the wrong mode for this measured presentation metric. At120Hz, SF desired-to-present median was~14-15ms lower than60Hz. Default was already120Hz in this workload; do NOT claim the same gain over default3.7 or a universal gameplay gain.

SF data collected with dumpsys SurfaceFlinger --latency against this debug activity's live SurfaceView BLAST layer.127valid records per run, approximately the last2seconds, not all330frames. First header reports nominal display period; three columns are desiredPresentTime/actualPresentTime/frameReadyTime in nanoseconds. Ignore zero/pending/invalid timestamps. Derived CSV:RENDER_DISPLAY_SUMMARY.csv. Raw report/SF records:render-experiments/ . These are system presentation-fence statistics; not optical panel scanout or first-photon measurements. Desired-present is the compositor's timestamp, not the physical input or remote capture timestamp. Do not add independent percentiles to make an end-to-end estimate.

AOSP schema checked against:
https://android.googlesource.com/platform/frameworks/native/+/refs/heads/android15-release/services/surfaceflinger/FrameTracker.cpp?format=TEXT
Pinned callback semantics:
https://github.com/livekit/libwebrtc/blob/0bbf3dd/sdk/android/api/org/webrtc/EglRenderer.java
https://github.com/livekit/libwebrtc/blob/0bbf3dd/sdk/android/api/org/webrtc/EglThread.java

## Accepted app change
LowLatencyDisplayPolicy and ScopedClientDisplayPreference request a supported120Hz-class mode only for the existing Low Latency client video screen. Preserve physical resolution, do not downshift a current mode faster than120Hz, leave Auto/Balanced and unsupported displays to Android.120Hz class is intentionally the measured range;90Hz not advertised/tested on this Odin and not selected by this policy. Hint is scoped to the video window, not global system settings, and restores the previous preferredDisplayModeId on leaving video or changing preset. Android retains authority over actual mode/power limits and may ignore hint or briefly transition.
Production VideoScreen DisposableEffect applies/restores the preference on profile/lifecycle changes. No frame queue, extra media-thread hop, codec/buffer/signaling/controller change. Short probe through the actual preference helper observed120Hz, requestedWindowModeId1, previous0/restored0; all330callbacks completed. That first policy report's modeSupported flag referred only to direct numeric-request selection and was false despite the successful policy request; corrected for subsequent runs. Requested/restored IDs and reported refresh are authoritative for that initial run.

Five new JVM tests cover profile gating, same-resolution selection, unsupported/different-resolution/90Hz cases, faster-current-mode preservation and invalid modes. An Android instrumentation test launches the visible probe and checks330callbacks plus previous/restored window mode equality.

## Integrated visible rendering
Debug LocalVideoLoopback accepts an optional direct decoded VideoSink; RenderProbeActivity stream mode attaches the actual SurfaceViewRenderer. Synthetic EGL texture -> native adapter60Hz -> hardware-preferred H264 -> local RTP/jitter -> texture decoder -> visible renderer. No MediaProjection/internet/remote game.30second source plus500ms drain run completed1800encoded/decoded frames, zero receiver drops/loss. Actual c2.qti.avc.encoder/decoder. Encoder total25.287s/1800~14.048ms; decoder3.303s/1800~1.835ms; jitter mean21.153644s/1800~11.752ms. These differ from actual-screen probe workload; single-device producer/encode/decode/render contend for GPU/CPU. Do not label differences as a3.7 regression or buffer gain. Final stats FPS31/32 includes deliberate500ms source-stop/drain and is not steady-run throughput; interval counters are authoritative. SurfaceFlinger confirms actual presentation events but no per-input optical latency.

Two-minute result and final suite validation appended after collection. Thermal start/end status are Android coarse status only; not a thermal/battery endurance certification. No new screen-capture session was requested while user away.

## Two-minute integrated stream
A later120second generated-source run plus~495ms drain completed7200encoded/decoded frames,0reported receiver drops/packet loss,NACK0/PLI0.240sourceHz was NOT used here:synthetic source120Hz, native adapter60Hz, window/display reported120Hz. Android thermal status started0/ended0 (none); no physical temperature, battery endurance or game thermal claim. Runtime policy preferred120Hz on this stream window. Counters sampled every5seconds.
Whole-run encode mean5.827ms,decode2.072ms,jitter-buffer11.376ms. Interval jitter means10.772-11.561ms (derived RENDER_STREAM_120S_INTERVALS.csv), no growing buffered delay indicated over this particular2minutes. Final FPS30/31 again includes500ms drain. The30second encoder mean14.048ms and later120second5.827ms differ despite no encoder optimization; workload/system state not thermally randomized or paired, so do not attribute this difference to the display preference or a3.7-v4 gain. Raw stream-2.json/SF records retained. All7200decoded frames were submitted to the visible renderer sink; that is not a count of7200distinct physically displayed frames. SF records only cover last127retained presentations.

## Renderer overload/recovery
Burst mode directly submitted320x180synthetic I420 frames to the actual visible renderer. Forced120ms GL-thread stall using a scale-zero callback,160frame burst at requested240FPS, then500ms drain and one final white sentinel.162submitted frames total. JavaI420Buffer release callbacks tracked live refcounted buffer objects:peak3,drained0. One small GPU readback of the final synthetic sentinel returned255,255,255; no screenshot/private pixels or bitmap file was saved. Report burst-0.json error=null. This validates bounded retained-frame pressure and recovery in this case. Not a heap-residency measurement, all-frame delivery test, texture-decoder overload test or physical latency quantile. Intermediate frames may be intentionally replaced by the existing renderer.

## Final validation/deployment
86JVM tests (five new display-policy cases),11actual Android tests including visible preference/render/restore lifecycle test; complete suite rerun on final build. Separate manual visible experiments:6paired-mode runs,policy helper probe,30s and120s integrated streams,renderer stall/burst recovery. Production preference uses120Hz-class same-resolution display modes only in Low Latency client VideoScreen, restores previous ID and leaves other profiles/defaults unchanged. Existing settings now describe this display preference. No automatic change to user's selected preset or global settings. Full end-to-end remote/gameplay comparison still pending; no production merge/publication. Final APK installed only to Ghost after connected-test cleanup; stable3.7 retained.

## Codec fixture failure and final resolution
An additional final full-suite run caught148/150outputs in the older standalone asynchronous codec fixture, although prior full suite and7200-frame integrated stream passed. Isolated codec rerun passed. Pinned AndroidVideoDecoder can drop a texture output while prior texture metadata awaits callback; fixed-deadline fixture input can catch up in bursts after scheduler pauses. This identifies a fixture/contract risk, not proof of a specific causal regression in the display preference.
Direct codec-latency fixture now keeps one input in flight, avoids catch-up bursts, still requires150/150 outputs and120post-warmup matched timing samples, and reports actual submitted FPS. This isolates codec latency; throughput/stall behavior remains covered by independent sustained RTP/renderer tests. Older codec data are from the old pacing method and must not be pooled with new fixture data as equivalent. Final full suite after correction passed86unit/11Odin tests,0failures/errors/skips. Ghost explicitly reinstalled and MainActivity launched after UTP cleanup; stable3.7 verified present, no active MediaProjection. No additional source change after these successful final checks.
