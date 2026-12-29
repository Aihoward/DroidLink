# Test results

## 4.2-alpha3, 3 and 4 players, 29 December 2026

- Reproduced on the emulator with alpha 2 seat code: first joiner's signaling dropped, second joiner got seat 2 instead of 3
  (run 52461136722).
- With the fix: 2, 3 and 4 are given out while the first player is away, the first player returns to seat 2, also after a
  rebuilt connection. All four CI jobs passed for `414ed66` (run 52463095126).
- The ready screen title has a unit test. Virtual controllers and games with 3 or 4 players: **not tested**, they need devices.

## Owner device test of `v4.2-alpha2`, 28 December 2026

Voice much better and louder than the game; voice accepted for now. With a third player connected, before Def Jam, both joiners were
shown as DroidLink Player 2.

## Owner device test of `v4.2-alpha1`, 28 December 2026

With a remote player; device models, volume and numbers not supplied. Reported: connected, sounded great, no echo of the own
voice, mute and the microphone button worked, microphone gone after leaving, voice came back by itself while the other
player's connection dropped in and out. Problems: the other player was hard to hear because the game was so loud, and a little of the
owner's own device sound came back. Overall 9 out of 10. Bluetooth, long sessions, heat and battery not reported.

Answer in alpha 2, synthetic sound only: voice 19.8 to 21 dB below full scale instead of 25.5 to 26.8; leftover game sound between words 30
to 33 dB below the voice instead of 21 to 27.

## 4.2 voice chat, 28 December 2026

**No real device was used.** Emulator: Android 14 on a GitHub runner. Sound: synthetic speech, clicks, fan, game and echo.

| Check | Result |
| --- | --- |
| Unit tests, release lint, release compile with SDK 37, unsigned packaging | Passed |
| Sound processing | 44 of 44 passed |
| Two real voice engines: connect, both directions, push-to-talk, recover, stop | Passed. Connects in 0.05 to 0.2 s, recovers in 1.2 s |
| 40 starts and stops | No extra threads, 0.05 MB growth |
| Microphone stays closed until a player can hear it, 50 quick mutes | Passed |
| Existing Friends, room and screen tests, 41 database tests | Passed |

Sound processing on synthetic sound: 960 button clicks at four loudness levels, none sent. 95% or more of quiet and loud
speech kept. Simulated echo of voice at 16 combinations of loudness and delay: 0 to 5% sent. Game sound with dialogue: under 2%
sent, against 98 to 100% without the guard (except the quietest case, where neither sent any). Talking over a game stays 94% to
99% intact, both players at once 87 to 89%.

Cost to the game (latency lab, three rounds each, both players' voices on one machine):

| | Voice off | Voice on |
| --- | --- | --- |
| Buttons, good Wi-Fi, median | 10.4 to 10.6 ms | 10.3 to 10.4 ms |
| Buttons, 5% loss, presses over 100 ms | 2 of 720 | 3 of 720 |
| Picture, good Wi-Fi, median | 44.8 to 47.0 ms, 30 fps | 45.2 to 48.0 ms, 30 fps |
| Picture, weak upload, median | 71.9 to 86.3 ms | 72.9 to 76.3 ms |
| CPU of one core, both players together | | about 13 to 16 points more |

Voice delay on the emulator: median 124 to 144 ms with processing, Opus and receive buffer, **without** microphone, speaker and
network. Shorter packets and smaller buffer settings made no reliable difference. Two earlier figures (112 ms and lower) came
from a wrong test signal and do not count.

## RC1 checkpoint review, 22 December 2026

The remote branch checkpoint `4e2f655` is five commits ahead of `32a4f69`; the intervening diff is documentation, release tooling, workflow and ignore changes only. Reviewed [GitHub Actions run 43](https://github.com/Aihoward/DroidLink/actions/runs/51183469481) for that checkpoint and [run 38](https://github.com/Aihoward/DroidLink/actions/runs/51083671027) for the original code commit.

| Check | Observed in run 43 |
| --- | --- |
| Android source unit test / release lint / release Kotlin compile | Job and step succeeded (API 37.0 listed in SDK logs) |
| Unsigned packaging and release checker | Job and step succeeded; verifies 4.0 certificate/version and rejects incorrect version and unsigned APK |
| Firebase Auth / rules emulators | 41 tests, 41 passed, 0 failures |
| Android 14 emulator | 1 UI test + 5 room tests passed; 3 additional UI repetitions passed |

These are existing hosted results reviewed in this session, not new local runs. No actual video, audio, input or live social tests were performed in this session. The owner confirmed real-device testing has not started. RC1 remains unchanged. Do not infer hardware success from CI. Use [TESTER_GUIDE.md](v4.1/TESTER_GUIDE.md) to return results and leave all unrun items open.

## Owner device test of `v4.1-rc2`, 24 December 2026

The owner reported: "everything worked perfect". They had been asked to try name search, lobby invites, INVITE TO PLAY and
latency on the same Wi-Fi as before. No numbered results, device models or STATS screenshots were supplied, so no
latency figures between real devices exist yet. Asked about the Wi-Fi drop, a
30-minute session and 3 to 4 players, the owner said that only multiple players had not been tried, and accepted that for
release.

## Latency lab, 23 December 2026

`tools/latency-lab.sh`: two real WebRTC peers on an Android 14 emulator, simulated Wi-Fi, one clock. It uses software
video and synthetic pictures, so it measures sending and queueing. **It is not a measurement between real devices.**

| Case | Before | After |
| --- | --- | --- |
| Button presses over 100 ms, 5% packet loss | 127 of 1,440 | 11 of 1,440 |
| Swinging host Wi-Fi (12 and 2 Mbit/s): slowest 5% of frames, 3 rounds | 2.4 to 2.5 s | 0.6 to 0.9 s |
| Weak host upload (2.5 Mbit/s): slowest 5% of frames, 3 rounds | 143 to 181 ms | 94 to 136 ms |
| Good connection | about 41 ms | about 41 ms |

- The price is less picture data while the connection is bad: about 1.5 to 2 instead of 3 to 3.3 Mbit/s when it swings.
- One earlier button run with the change had a 3-second stall. It did not return in eight further rounds and its cause is
  unknown. The lab now records machine pauses and slow presses.
- Faster packet pacing was tried and dropped, because it made no difference.
- The Wi-Fi session lock cannot be measured on an emulator.

## GitHub CI at `32a4f69`, 22 December 2026

| Check | Result |
| --- | --- |
| Release Kotlin compile, API 37.0 SDK | Passed |
| Release lint | Passed |
| Unit tests (145) | Passed |
| Firebase rules and sign-in, local emulators | 41 of 41 passed |
| Android 14 emulator with real Firebase SDK | 6 of 6 passed, then the Friends screen test 30 more times in a row |

The Android tests cut the real connection and check that a guest seat returns after six separate drops and 20 rapid ones, a private seat returns,
a private room survives its host dropping, and a player who leaves on purpose does not reappear.
They also connect Friends 12 times in a row while a signed-out room-code connection is open.
One test types with the screen sideways and requires the text box to stay visible. It failed before `6cbd91a` with
0 pixels visible and passes now with all 64. The Friends screen test drives tabs, touch, a D-pad and rotation.
They use placeholder signaling: **no video, audio or controller data was sent.**

**Signed APK:** built 22 December 2026. Package, version 4.1 (48), non-debug and the 4.0 certificate were verified. The
`v4.1-rc1` download matches the build: SHA-256 `09a16e117fc93dcad91357be87c6dfc91a8dc5067728df8be65e1fd5a24548cc`.

**Not run:** any physical device, Friends on live Firebase, latency measurement.

Live room codes were checked after the new rules were published on 22 December 2026. See `development/v4.1/FIREBASE_SETUP.md`.

## Reported by Codex at `2f51b84`

133 unit tests, 30 Firebase scenarios, 3 Android 14 emulator tests, release compile and lint with 0 errors.
Claude saw the Android result file (3 passed) and repeated the unit tests. The rest was not repeated.

## GitHub CI at `a4abba7`

Passed, using the **API 36 fallback**. This is not a production build check.

## Manual tests still to do

The full list is `DROIDLINK_4.1_MANUAL_TEST_CHECKLIST.md`. Run these first, with two devices, one of them the Odin 3:

Run each reconnect test in a room-code game and in a private friend room.

- [ ] Joiner turns Wi-Fi off for 5 seconds during play. Video returns without action and keeps the same player number.
- [ ] Repeat with 20 seconds, then switch from Wi-Fi to mobile data.
- [ ] Joiner leaves normally. The host frees the seat within a few seconds.
- [ ] Joiner's app is force-stopped. The seat is freed after about 30 seconds.
- [ ] A new player joins right after someone leaves and gets working video.
- [ ] Host turns Wi-Fi off for 5 seconds during play. Everyone recovers and new invitations still work.
- [ ] Host closes the room while the joiner is offline. The room does not reappear.
- [ ] Two freezes more than a minute apart in one session both recover automatically.
- [ ] The indicator never stays on "Measuring" longer than 15 seconds.
- [ ] Audio, buttons and sticks work after each recovery, and no button stays held.
- [ ] Set one device's clock 2 minutes slow. It can still join.
- [ ] Hold the device sideways, open Friends, Add, and type. The text box stays visible above the keyboard.
- [ ] Move through every Friends tab with a controller. The page always matches the highlighted tab.
- [ ] 30-minute session, rotation, backgrounding, and players 2 to 4 together.
