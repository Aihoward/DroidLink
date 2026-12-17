# Odin 3: first controller-path fix

2026-12-16. Development branch feat/v4.0-project-ghost. This report covers a local controller scheduling fix, not a full v4 latency overhaul.

## Actual issue and change
MainActivity previously returned immediately when an analog MotionEvent arrived within 10ms of the last permitted update. No trailing callback existed. A final neutral event could therefore disappear indefinitely until another event arrived. The event-driven 250ms heartbeat did not resolve event silence. This is a source-confirmed failure mode; the particular internet gameplay symptom has not been attributed to it.

LatestAnalogUpdate now retains one latest pending analog state and schedules one trailing callback at the existing rate-limit boundary. The first state remains immediate. No growing input queue is introduced. Original event time is retained for capture-delay accounting. Pending states are cancelled on controller reset/change/session cleanup. Existing KEY/DPAD transport and analog packet format remain unchanged. Analog filtering threshold and network transport settings remain unchanged.

This intentionally coalesces intermediate analog movement at the same configured interval; it does not promise every analog sample. Digital button presses/releases remain on their original immediate reliable path. Timer callbacks may be delayed by main-thread load. Independent loss-recovery heartbeats, send-failure reconciliation and short analog-trigger pulse behavior still need further audit.

## Physical-device validation actually performed
Odin 3, Android 15 / API 35, arm64-v8a, USB/ADB. Four instrumented tests passed, none skipped: app context/package, real main-handler final-neutral delivery, controller/H264 capability enumeration, native virtual-device API smoke test. No network peer, screen capture or game session was started.

First run synthetic scheduling test, 40 trials: p50 10064us; p95 10080us; p99 10942us. These are local callback delays for a synthetic neutral offered immediately after a first state, using the actual Android main Handler; they include the intentional 10ms rate limit. Not physical input-to-screen latency. The regression's old behavior has no bounded trailing callback; no fabricated v3.7 latency percentile is reported.

First run native backend test, 100 synthetic axis calls: p50 1us; p95 2us; p99 11us. Scope includes backend call and successful JNI writes; excludes Android InputReader/game dispatch, game response and display. Samples are a short warm synthetic burst, not a sustained gameplay benchmark. A temporary Player 4 virtual device was closed in finally. Successful calls do not prove game recognition or release timing.

Enumeration found one eligible controller, two advertised hardware H264 encoders and six advertised hardware H264 decoders. Counts include codec aliases; no encoding/decoding throughput or low-latency capability claim follows. /dev/uinput existed with writable mode; successful app-UID test is stronger evidence than shell listing alone. No security settings or permissions were bypassed.

## Remaining scope
Measure full capture/encode/decode/render pipeline, validate actual codec selection, implement trustworthy scoped export, inspect analog state reconciliation and controller ACK accounting, and evaluate profiles only with evidence. Remote gameplay, emulator compatibility, native-port multiplayer and network-loss behavior remain untested. Stable v3.7 package is preserved.

Final verification after reset-cancellation integration: 81 local unit tests and all four device tests pass. Second device run scheduler median/p95/p99 = 10065/10080/10543us (40 samples); native backend-call median/p95/p99 = 2/2/2us (100 samples). Selected raw log lines are saved in ODIN_LOCAL_METRICS.txt. Updated Ghost APK installed and launched; stable v3.7 verified still present.
