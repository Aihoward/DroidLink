# Roadmap

The detailed Friends plan stays in `DROIDLINK_4.1_ROADMAP.md`. This page tracks the whole release.
Do not change its order or scope without the owner.

## 4.1

| Phase | State |
| --- | --- |
| 1. Recover Codex's progress | Done |
| 2. Permanent project memory | Done |
| 3. Friends | Code complete and enabled in release builds. Live Firebase is set up. Open: two-device test. |
| 4. Connection and video stability | Fixes compiled. Seat handling tested on an emulator. Open: proof with real video on two devices. |
| 5. Latency and quality | Not started for 4.1. Measure 4.0 against 4.1 before changing anything. |
| 6. Testing | SDK 37 compile, lint, unit, rules and emulator tests pass. Open: devices. |
| 7. Signed APK | Original key verified; signed `v4.1-rc1` pre-release published. In-place upgrade and physical tests still pending; normal release held for owner approval. |

## Later, not in 4.1

- Background push for invitations (needs a trusted sender)
- Authenticated guest rooms
- Remote avatars

## Next checkpoint

Owner confirmed RC1 hardware testing has not started and asked to keep RC1 unchanged. Follow [the RC1 tester guide](v4.1/TESTER_GUIDE.md), record every pass/fail/not-run result and complete the full manual and performance matrix before release. Do not begin a redesign, latency tuning or another build without evidence from the tests. 4.0 remains Latest.
