# Current status

Updated 22 December 2026, RC1 test-handoff continuation.

| Item | Value |
| --- | --- |
| Working branch | `feat/v4.1-takeover`, pushed to GitHub |
| Last code commit | `32a4f69`. Documentation commits may follow it. |
| CI at that commit | All three jobs passed, compiled against the real API 37 SDK |
| Reviewed branch checkpoint | `4e2f655` (five commits ahead of `32a4f69`; no app source, database rules or version changes). All three CI jobs passed, including unsigned packaging and signing-checker tests. |
| PR #16 | Unchanged, still a draft at `a4abba7`. This branch contains all of it. |
| Release state | Pre-release `v4.1-rc1` is published for device testing. 4.0 is still Latest. |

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
| Friends on live Firebase | Sign-in and rules are live. Not yet used by a real signed 4.1 app. |
| Room-code play | Implemented. Seat handling tested on an emulator. |
| Video freeze recovery | Implemented. Policy unit tested. Not tested with real video. |
| Capture stop, rotation | Implemented. Not tested on devices. |
| Latency measurement for 4.1 | Not started |
| Signed 4.1 APK | Built on the owner's Mac, signed with the 4.0 key, published as pre-release `v4.1-rc1` |

## Blocker, needs the owner

Testing on real devices with real video, audio, controllers and a second player. On 22 December the owner confirmed RC1 has not been installed/tested on the Odin 3 with a second device and requested that RC1 remain unchanged. No hardware test results have been supplied. Keep every unrun item open.

## Next action

1. If 4.0 is still installed, record profile/settings and the comparable 4.0 gameplay/latency baseline first when a second device is available. Then install the existing `v4.1-rc1` over 4.0, without uninstalling or clearing data, and verify profile/settings retention.
2. Owner and a remote tester follow `development/v4.1/TESTER_GUIDE.md`. This also covers step 7 of
   `development/v4.1/FIREBASE_SETUP.md`. The longer list is in `development/TEST_RESULTS.md`.
3. Return the numbered results in the tester guide, then complete the remaining manual and latency matrix in `DROIDLINK_4.1_MANUAL_TEST_CHECKLIST.md` and `development/TEST_RESULTS.md`. Investigate reproducible failures before altering code; rerun affected checks on any new candidate.
4. Publish the normal 4.1 release only after testing passes and the owner approves. Keep 4.0 Latest until then.

This chat's GitHub access cannot create or edit releases. The owner publishes and uploads files on github.com.

## Resume safeguard

The current session found a separate, older dirty local `master` snapshot at `ed03c0d` (4.0 baseline plus earlier 4.1 work); it was not changed or used as a development base. Direct cloning from GitHub was unavailable due to this environment's TLS trust error, so the newer remote checkpoint, diff and CI were inspected through GitHub. On a machine with the current takeover checkout, run `git status -sb` and `git log --oneline -15` before any code work. Do not apply the stale local changes or repeat finished milestones. No source, signing, release, backend or billing changes were made in the RC1 handoff session.
