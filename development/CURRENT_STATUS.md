# Current status

Updated 22 December 2026, Claude takeover session.

| Item | Value |
| --- | --- |
| Working branch | `feat/v4.1-takeover`, pushed to GitHub |
| Last code commit | `32a4f69`. Documentation commits may follow it. |
| CI at that commit | All three jobs passed, compiled against the real API 37 SDK |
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

Testing on real devices with real video, audio, controllers and a second player. No device has run 4.1 yet.

## Next action

1. Owner installs `v4.1-rc1` over 4.0 on their own device and checks that the profile and settings are kept.
2. Owner and a remote tester follow `development/v4.1/TESTER_GUIDE.md`. This also covers step 7 of
   `development/v4.1/FIREBASE_SETUP.md`. The longer list is in `development/TEST_RESULTS.md`.
3. Fix what they find. Publish the normal 4.1 release only after testing passes and the owner approves.

This chat's GitHub access cannot create or edit releases. The owner publishes and uploads files on github.com.
