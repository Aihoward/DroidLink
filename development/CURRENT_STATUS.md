# Current status

Updated 23 December 2026, after the owner tested RC1.

| Item | Value |
| --- | --- |
| Working branch | `feat/v4.1-takeover`, pushed to GitHub |
| Last code commit | See the newest `feat`, `fix` or `style` commit. Version 4.1, code 49. |
| PR #16 | Unchanged, still a draft at `a4abba7`. This branch contains all of it. |
| Release state | Pre-release `v4.1-rc2` (4.1, code 49) published 24 December 2026 by the owner, download verified: SHA-256 `6f72393d5a4379c0e20b6953f90901022070a301b57eeedeb7e75e54e30e3971`. `v4.1-rc1` stays available. 4.0 is still Latest. |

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

1. Done: the current `database.rules.json` (sha256 `d82cd0e2...`) is live. Room codes were checked right after.
2. Done, 24 December 2026: owner built with `Build DroidLink.command` and published `v4.1-rc2` with `PRERELEASE_NOTES.md`.
3. Both players run Part 3 of `development/v4.1/TESTER_GUIDE.md`.
4. Publish the normal 4.1 release only after testing passes and the owner approves. Keep 4.0 Latest until then.

This chat's GitHub access cannot create or edit releases. The owner publishes and uploads files on github.com.

## Resume safeguard

The current session found a separate, older dirty local `master` snapshot at `ed03c0d` (4.0 baseline plus earlier 4.1 work); it was not changed or used as a development base. Direct cloning from GitHub was unavailable due to this environment's TLS trust error, so the newer remote checkpoint, diff and CI were inspected through GitHub. On a machine with the current takeover checkout, run `git status -sb` and `git log --oneline -15` before any code work. Do not apply the stale local changes or repeat finished milestones. No source, signing, release, backend or billing changes were made in the RC1 handoff session.
