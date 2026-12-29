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
| 5. Latency and quality | First improvements made at the owner's request and measured in the latency lab. Open: real devices. |
| 6. Testing | SDK 37 compile, lint, unit, rules and emulator tests pass. Open: devices. |
| 7. Signed APK | Original key verified; signed `v4.1-rc1` pre-release published. In-place upgrade and physical tests still pending; normal release held for owner approval. |

## 4.2 voice chat

| Phase | State |
| --- | --- |
| 1. Inspection and design | Done |
| 2. Core voice | Done, emulator tested |
| 3. Sound processing | Done, tested on synthetic sound |
| 4. Interface | Done, screen tests on an emulator |
| 5. Optimization | Cost to the game measured in the lab. Open: delay, heat and battery on devices |
| 6. Verification | Automated part done. Open: two real devices |

After that, if the owner wants it: joiners hearing each other, a microphone button inside Winlator-style games, output picker.

## Later, not in 4.1

- Background push for invitations (needs a trusted sender)
- Authenticated guest rooms
- Remote avatars

## Next checkpoint

See "Next action" in `CURRENT_STATUS.md`.
