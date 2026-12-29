# Development changelog

## 29 December 2026: 4.2-alpha3, 3 and 4 players

The owner saw two joiners as "DroidLink Player 2". Two faults were found. Both were already in 4.1.

- A joiner whose signaling dropped kept playing, but the seat looked free, so the next joiner got the same number. The host
  now puts the claim back (`holdSeat`), which also protects against joiners on 4.1. Joiners avoid a seat that still has an
  answer. A returning player asks for the previous seat.
- The host's ready screen always showed the lowest number. It now names every connected player and the controller to pick.
- No change to virtual controller names or IDs, database rules, or `PLAY_VERSION`.

## 28 December 2026: 4.2-alpha2, voices before the game

- Joiner: the game drops to 50% while voice is connected and 20% while anyone talks. Host: the media volume goes down about
  9 dB and is put back afterwards, also after a crash. Setting: "Voices louder than the game", on by default.
- Voices are sent 5 to 6 dB louder. Game sound between words is turned down inside the open gate.
- Menu music stops while voice is on.

## 28 December 2026: 4.2-alpha1, voice chat

- Two-way voice between host and joiners with its own engine, microphone service, panel, in-game chip and floating button.
- RNNoise, speech gate, echo guard and levelling in `voice_dsp.c`, with a test bench in `tools/voice-dsp-tests`.
- Rooms carry `PLAY_VERSION`, so 4.2 and 4.1 can play together.
- Game capture excludes DroidLink's own sound.
- The latency lab can compare voice off and on. No server, database rule or signing change.

## 22 December 2026: RC1 testing handoff

- Reviewed the active takeover branch at `4e2f655` and both the last code CI run 38 and newer run 43. All three jobs succeeded, including release packaging/checker in run 43. No app-code changes since `32a4f69`.
- Owner confirmed hardware testing has not started and requested RC1 stay unchanged. Updated the status, test results, roadmap and tester handoff; no new build or release, production change, or local test run.
- Next: preserve the existing installation, collect 4.0 baseline when available and run the numbered RC1 hardware cases. Keep all unrun gates open.

## 24 December 2026: 4.1 released

- The owner tested `v4.1-rc2` on real devices, then published the same APK as `v4.1`.
- Merged into `main` with the owner's approval. Website and README moved to 4.1. PR #16 closed.
- The tag check asked for an SDK package that does not exist. It now passes.

## 23 December 2026: owner feedback on RC1

The owner tested RC1 with a friend. Friends worked. Game invites could not be found, searching a name found nothing,
and delay depended on the host's Wi-Fi.

- INVITE on every free lobby seat, in private and ordinary rooms, and INVITE TO PLAY in the friends list. RC1 had an
  invite button, but only after turning on a switch called "Friends by invitation".
- Players are found by the start of their name (`friendDirectory`). New setting: "Let players find me by name".
- `ButtonLossProbe`: a lost button press is resent sooner. `HostLinkGuard`: the host sends less as soon as its
  connection starts to queue. `WifiSessionLock`: Wi-Fi does not sleep during a session.
- Dark mode changes and connected controllers no longer restart the activity, which ended the session.
- Database rules changed. They only add access. Published to the live project on 23 December 2026.
- Version code 49. Published by the owner as pre-release `v4.1-rc2` on 24 December 2026.

## 22 December 2026: Claude takeover

Recovered 10 unpushed Codex commits and one uncommitted change set. Nothing was discarded.

| Commit | Change |
| --- | --- |
| `cc11b65` | Checkpoint of Codex's uncommitted `sparkPilot` work, unchanged |
| `1fcb9f0` | A late TURN reply can no longer create a second peer and stop the statistics |
| `b23a726` | The video line leaves "Measuring" after 15 seconds and shows decoded FPS |
| `d8dd33f` | Automatic recovery is available again after a minute of real playback |
| `1336b2e` | Enabling Friends no longer turns off the TURN relay |
| `64b6671` | A device clock up to five minutes slow can still join and connect |
| `41f7de5` | A brief signaling drop no longer makes the host close a working player |

Later the same day, after the owner confirmed Friends for 4.1:

- Friends enabled in release builds. The separate `sparkPilot` app was removed.
- Private rooms survive a host drop. A dropped player retakes the same seat without a new invitation.
- Seat restoring waits for a live connection, retries, always registers the disconnect cleanup again, and limits
  how long it waits, because the Firebase SDK can lose a reply when a disconnect interrupts it. Android tests
  exposed each of these.
- Abandoned private rooms older than two hours can be cleared, so their codes can be reused.
- Long sessions keep accepting connection candidates from new networks.
- CI requests `platforms;android-37.0`, so checks use the real API 37 SDK. A new job runs the Friends and room
  tests on an Android 14 emulator.
- Connecting Friends no longer fails when room codes were used first. The first profile read could be denied
  because the open connection learns about a sign-in slightly later.
- `6cbd91a`: typing with the screen sideways hides the menu bars, so the text box is no longer squeezed to nothing.
- `8c9c15a`, `27be281`, `32a4f69`: each Friends tab has its own list. The shared one could keep showing the previous
  page after a tab press. The controller highlight no longer depends on a scroll finishing.
- Last code commit: `32a4f69`.
- `tools/build-signed-release.sh` checks the key, builds, signs and verifies the APK in one command. CI now packages the
  release, without a key and without uploading it, and tests the checker against the published 4.0 APK.
- Signed APK built and published by the owner as pre-release `v4.1-rc1`.
- Live Firebase set up with owner approval: sign-in enabled and Friends rules published.

## 22 December 2026: Codex, `a4abba7` to `5ffadcc`

Friends rebuilt with atomic relationships, account linking, private rooms, presence, alerts and
bounded queries. See `DROIDLINK_4.1_PROGRESS.md`.

## 19 to 22 December 2026: Codex, PR #16

First Friends version, bounded video recovery, capture-stop handling and quality adaptation.
