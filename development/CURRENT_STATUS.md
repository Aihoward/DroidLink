# Current status

Updated 22 December 2026, Claude takeover session.

| Item | Value |
| --- | --- |
| Working branch | `feat/v4.1-takeover`, pushed to GitHub |
| Last code commit | `32a4f69`. Documentation commits may follow it. |
| CI at that commit | All three jobs passed, compiled against the real API 37 SDK |
| PR #16 | Unchanged, still a draft at `a4abba7`. This branch contains all of it. |
| Release state | Code is ready for device testing. Not releasable yet. |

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
| Signed 4.1 APK | Not started |

## Blockers, all needing the owner

1. Signing: confirm the key in `DroidLinkSigningBackup` on the Mac matches the 4.0 certificate.
2. Two-device testing with real video, audio and controllers.

## Next action

1. Owner runs `bash tools/build-signed-release.sh` on the Mac. It checks the key, builds, signs and verifies the APK.
2. Install it over 4.0 on the owner's device. With approval, publish a pre-release for a remote tester
   (`development/v4.1/PRERELEASE_NOTES.md`, `TESTER_GUIDE.md`). The longer list is in `development/TEST_RESULTS.md`.
3. Finish step 7 of `development/v4.1/FIREBASE_SETUP.md` during that test.
