# Current status

## 4.2 alpha, 29 December 2026

| Item | Value |
| --- | --- |
| Branch | `feat/v4.2-voice-chat`, from `main` `61e0220`. Not merged, not released. |
| Version | 4.2-alpha3, code 52. Plays with 4.1. |
| State | Implemented. Compiled with SDK 37. Unit, emulator and sound-processing tests pass. Alpha 1 tested by the owner with a remote player: 9 out of 10. Alpha 2 tested by the owner: voice much better and louder than the game, voice accepted for now. Alpha 3 fixes two joiners sharing Player 2. Not tested on devices. |
| Read first | `development/v4.2/VOICE_CHAT.md` |
| Next action | Owner runs `development/v4.2/DEVICE_TEST_CHECKLIST.md`. First: 3 and 4 players, each with an own number and an own controller in the game. |
| Signed APKs | Built on the owner's Mac on 28 December 2026 with the 4.0 key. Alpha 1 from `da026c3`, published as pre-release `v4.2-alpha1`. Alpha 2 from `480d220`, in `DroidLink-4.1/voice-chat-4.2-alpha2/release-output/`, SHA-256 `1457642ebf2338f6c5dae6023ad64a95f961f7b9a4d39b577ece8e2527ca6447`, published as `v4.2-alpha2`. Alpha 3 built 29 December 2026 from `414ed66`, in `DroidLink-4.1/voice-chat-4.2-alpha3/release-output/`, SHA-256 `be628a8c562924ed67cb40d3db075e41e5486c05179ba514110cac17d9508fab`, waiting for the owner to publish it. |
| Needs approval | Release or pre-release, merge to `main`, any server change, any announcement |

## 4.1

Updated 24 December 2026, after the 4.1 release.

| Item | Value |
| --- | --- |
| Working branch | `main` contains all of 4.1. Start new work on a fresh branch from `main`. |
| Last code commit | See the newest `feat`, `fix` or `style` commit. Version 4.1, code 49. |
| PR #16 | Closed on 24 December 2026. All of its commits are in `main`. |
| Release state | **`v4.1` (code 49) is the Latest release**, published 24 December 2026 at `f9fbc8a`. APK SHA-256 `6f72393d5a4379c0e20b6953f90901022070a301b57eeedeb7e75e54e30e3971`, same file as `v4.1-rc2`. Website updated. |

Codex's original checkout is untouched on the owner's Mac: `~/.codex/worktrees/droidlink-41-friends/DroidLink`.
Do not continue there. This branch replaces it.

## Owner decisions, 22 December 2026

- Friends is included in 4.1. Release builds now enable it.
- Codex's separate `sparkPilot` test app was removed under the existing no-separate-app rule. It remains in
  history at `cc11b65`.

## Feature classification

| Feature | State |
| --- | --- |
| Friend IDs, requests, accept, decline, remove, block | Implemented. Rules tested. Request and accept also tested on an Android emulator. |
| Presence, privacy settings, in-app alerts | Implemented. Rules tested, basic presence tested on an emulator. |
| Invitations, expiry, duplicates, seat claims | Implemented. Rules and emulator tested. |
| Seats surviving a dropped connection, both room types | Implemented. Tested on an emulator with real disconnects. |
| Friends on live Firebase | Used successfully by the owner and a friend with RC1. The rules for name search and open-room invites were published on 23 December 2026 with the owner's approval and verified. Rollback: `git show 75e42a2:database.rules.json`. |
| Lobby invites, name search | Implemented. Rules and emulator tested. The owner reported that `v4.1-rc2` worked on real devices. |
| Room-code play | Implemented. Seat handling tested on an emulator. |
| Video freeze recovery | Implemented. Policy unit tested. Not tested with real video. |
| Capture stop, rotation | Implemented. Not tested on devices. |
| Latency | Improved and measured on simulated Wi-Fi. Not measured between devices. |
| Signed 4.1 APK | Built on the owner's Mac, signed with the 4.0 key, published as pre-release `v4.1-rc1` |

## Next action

4.1 is finished. Nothing is blocking. Open items, none of them started:

- Real latency figures: STATS screenshots from host and joiner in the same game.
- 3 to 4 players on real devices.
- Website deploys started by a release tag always fail, because the `github-pages` environment only accepts `main`.
  Harmless: pushes to `main` deploy it, and the site reads new releases live.

This chat's GitHub access cannot create or edit releases. The owner publishes and uploads files on github.com.

## Resume safeguard

The current session found a separate, older dirty local `master` snapshot at `ed03c0d` (4.0 baseline plus earlier 4.1 work); it was not changed or used as a development base. Direct cloning from GitHub was unavailable due to this environment's TLS trust error, so the newer remote checkpoint, diff and CI were inspected through GitHub. On a machine with the current takeover checkout, run `git status -sb` and `git log --oneline -15` before any code work. Do not apply the stale local changes or repeat finished milestones. No source, signing, release, backend or billing changes were made in the RC1 handoff session.
