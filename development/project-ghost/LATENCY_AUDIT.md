# Initial latency audit (incomplete)
## Observed active path
Android controller KeyEvent/MotionEvent -> MainActivity mapping and text packet creation -> WebRtcManager.sendControlMessage -> SCTP DataChannels -> WebRtcManager observer -> MainActivity.handleControlMessage -> per-session lock -> ControllerBackend JNI -> Linux uinput -> Android InputReader/game -> MediaProjection/WebRTC capture -> hardware-preferred codec factories -> WebRTC RTP -> decoder -> VideoTrack -> SurfaceViewRenderer -> display.
DroidLinkClient/DroidLinkServer contain a separate legacy path; confirm reachability before changing it. ScreenCaptureService establishes MediaProjection foreground service, not the full encoder implementation.

## Confirmed policies and investigation targets
* Digital channel ordered/reliable; analog unordered/maxRetransmits=0. Splitting these is already implemented.
* Analog interval 10ms (~100Hz ceiling), heartbeat 250ms, buffered-byte threshold 1024. Do not replace with 240Hz without comparison.
* Separate digital/analog sequence histories reject duplicates/older updates. Latest pending analog message is retained under backpressure. Callback race and release recovery deserve focused tests.
* Handler is invoked directly by DataChannel observer. Per-session and backend locks serialize some work. Quantify contention before thread changes.
* Text serialization uses split/arrays/UTF-8; allocations exist, impact unknown.
* Native backend issues multiple nonblocking evdev writes plus SYN_REPORT. False return and partial-write recovery require audit.
* H264 preference, direct decoded-track to renderer path, and WebRTC low-playout field trials already exist. Field trial names/configuration do not prove effectiveness on pinned WebRTC version.
* Stats collected every 5 seconds; encoder/decoder/jitter interval averages exist. They cannot yield per-frame p99.
* Detailed per-button log calls may have overhead; measure with identical logging conditions before removing diagnostics.
* ACK RTT uses sender-local monotonic clock correctly. RTT/2 assumes symmetric routing and includes remote processing; current estimate adds injection after RTT already includes it. It is not gameplay motion-to-photon latency.
* Analog stale-age estimate uses capture+reported RTT/2, not actual packet residence. Investigate correctness before using it to discard essential state.

## Latency budget
| Stage | Current evidence | Milliseconds |
|---|---|---|
| Android capture/serialization | Existing local elapsed timings; need scoped percentiles | Unknown |
| Network controller transit | RTT measurable; one-way unknown without clock model | Unknown |
| Host parser/lock/injection/ACK | New local window, not executed on device | Unknown |
| Game scheduling/render | External measurement required | Unknown |
| MediaProjection/capture | Some RTCStats fields may be absent | Unknown |
| Encode | RTCStats interval average | Unknown |
| Video transit/jitter buffer | RTCStats counters; route via selected ICE pair | Unknown |
| Decode/render/display | Decode counters; display scanout unavailable internally | Unknown |
No total can be justified yet. Never sum overlapping stats or equate RTT with gameplay latency.

## References inspected
https://github.com/moonlight-stream/moonlight-android/blob/master/app/src/main/java/com/limelight/binding/input/ControllerHandler.java
https://docs.lizardbyte.dev/projects/sunshine/latest/md_docs_2configuration.html
Use these to investigate input mapping and encoder/logging tradeoffs; no code copied. Parsec/Steam reference review, audio, lifecycle, power/thermal behavior and complete code coverage remain outstanding.

Additional diagnostic references: https://support.parsec.app/hc/en-us/articles/32381603663636-Stream-Overlay-Stats-and-Logging and https://help.steampowered.com/en/faqs/view/3E3D-BE6B-787D-A5D2 . Both expose stage/network diagnostics as troubleshooting aids; use scoped values in DroidLink and retain unknown values rather than presenting a fabricated total.

Confirmed controller bug: final AXIS event could be discarded within 10ms throttle without any scheduled flush. LatestAnalogUpdate now retains latest state with one trailing callback; original event time and existing transport preserved. Real Odin handler regression and JNI smoke tests recorded in ODIN_LOCAL_RESULTS.md. Event-independent heartbeat and reconnection state remain open.

Video milestone: pinned-source audit confirms max_decode_queue_size=1 is a catch-up threshold, not a hard cap; diagnostics corrected. Hardware H264 codec tests performed on Odin, including texture decode; detailed scope/results in ODIN_VIDEO_RESULTS.md. Existing direct texture path supported by local comparison; no default tuning justified yet.

Capture and local RTP tests completed on Odin: CAPTURE_BUFFERING_RESULTS.md. SurfaceTextureHelper recovered latest state after held texture; frame submission reordered before optional diagnostic work. Actual MediaProjection and full display path remain unmeasured.

Rendering/display:direct SurfaceViewRenderer preserved. SFpresentation measurements support scoped120Hz preference in LowLatency viewing when available;defaultalready120inbenchmark. Reversible per-windowhint,notglobalsetting. Retainedframepressure bounded3in synthetic120msstall/240FPSburst;notheapresidencyproof. Detailed measurements,limits andcodecfixturefailurehistory in RENDERING_DISPLAY_RESULTS.md.
