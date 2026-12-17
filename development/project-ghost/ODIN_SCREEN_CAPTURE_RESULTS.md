# Actual consented screen-capture results
2026-12-16. Physical Odin3, Android15/API35, isolated Ghost debug package. User manually approved entire-screen sharing using Android's permission dialog. No screen pixels saved or sent. Numeric report exported as ODIN_SCREEN_CAPTURE_REPORT.json.

## Verified results
Automatically stopped after30008ms. Requested capture1280x720, source-adapter target60fps.
- Raw captured frames:3657, approximately121.87fps over report duration.
- Frames delivered to adapted local video-track sink:1800, approximately59.98fps.
- Raw capture interarrival window:2048 latest intervals; median8295us (8.295ms), p958610us (8.610ms), p998675us (8.675ms).
- Local VideoSource forward-call durations:122 samples, one in30 forwards; median5us, p9520us, p9931us. Does not include optional diagnostics after forwarding or downstream asynchronous encoding.
- Android dumpsys media_projection reported null afterwards; Ghost ScreenCaptureService absent. Original stable package remains v3.7/code44.

This validates actual MediaProjection -> SurfaceTextureHelper -> ForwardFirstCapturerObserver -> native VideoSource adaptation -> local track sink on the Odin. It shows the existing adapter reduces a high-refresh capture stream to roughly60fps instead of submitting all raw frames downstream. It does not establish capture efficiency, all-frame latency percentiles, no queue buildup under encoder load, or an end-to-end performance gain over3.7.

## Scope
Probe displayed a moving synthetic pattern during real full-display MediaProjection capture. No encoder, PeerConnection, RTP/network, renderer/display response or game workload was connected in this test. Capture intervals are callback arrival spacing, not capture age or input-to-screen latency. The122 forward samples measure synchronous local source-call duration only; don't add these to codec benchmark medians/percentiles to claim total latency. Rates include capture startup and use a common approximate30s observation window. Latest2048 interarrival samples do not cover the whole run. No v3.7 paired real-capture baseline or thermal stress test was performed.

## Consent-path repair
Earlier user-reported attempts could not be verified: no durable report and live Android UI still displayed Share or record an app. Log rotation was initially suggested but not established. Debug probe was corrected to request MediaProjectionConfig.createConfigForDefaultDisplay() (API34+) with mandatory manual Android approval and to persist numeric stage/report files. Successful run was observed transitioning from capturing-for-30-seconds to finished-report-saved. Report reason=automatic timeout and captured count>0 validated before exporting.

App-private stage: files/ghost-capture-stage.txt . Report: files/ghost-capture-report.json . Read via adb shell run-as com.droidlink.app.ghost cat ... ; no consent token or images included. This makes results survive rolling log loss. Probe is debug-only; no production UI or signaling change.

## Next measurements
Actual captured textures through hardware encoder, then local RTP/jitter/decoded texture and presentation measurements under one-device contention. Need to distinguish native queueing from sync callback return times. Preserve current buffer defaults pending controlled comparisons. Any new MediaProjection session requires fresh manual approval.
