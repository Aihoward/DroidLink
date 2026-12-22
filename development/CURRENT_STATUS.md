# Current status

Updated 22 December 2026, Claude takeover session.

| Item | Value |
| --- | --- |
| Working branch | `feat/v4.1-takeover` (local, not pushed) |
| Last code commit | `41f7de5`. This documentation commit follows it. |
| Built on | Codex's unpushed `feat/v4.1-friends` at `5ffadcc`, plus its uncommitted work saved as `cc11b65` |
| GitHub | PR #16 is a draft at `a4abba7`. It has **none** of the 10 newer Codex commits. |
| Release state | Not releasable |

## Where Codex's work was

On the owner's Mac: `~/.codex/worktrees/droidlink-41-friends/DroidLink`, with Git data in
`~/Documents/Codex/2026-12-16/th/work/release`. Neither was modified in this session.

## Feature classification

| Feature | State |
| --- | --- |
| Friend IDs, requests, accept, decline, remove, block | Implemented. Tested on local emulators by Codex. Off in release builds. |
| Presence, privacy settings, in-app alerts | Implemented. Emulator tested by Codex. |
| Invitations, expiry, duplicate prevention, seat claims | Implemented. Emulator tested by Codex. |
| Account linking for recovery | Implemented. Emulator tested by Codex. |
| Invitation-only rooms after a network drop | **Broken by design gap.** See KNOWN_ISSUES 2. |
| Friends on live Firebase | **Not started.** Authentication is not configured. |
| Room-code hosting and joining | Implemented. Shipped in 4.0. |
| Freeze detection, first-frame timeout, Recover Video | Implemented. Policy unit tested. Not tested on devices. |
| Reconnect fixes from this session | Implemented. Policy unit tested. **Not compiled with the Android SDK.** |
| Capture stop and rotation handling | Implemented. Not tested on devices. |
| Latency measurement for 4.1 | Not started. Only Project Ghost data exists. |
| Signed 4.1 APK | Not started |

## Blockers

1. No Android build was possible in this session: the workspace could not reach Google, Maven or Gradle servers.
2. GitHub write access is not connected, so nothing was pushed and CI has not run on this branch.
3. Signing: a likely 4.0 key backup exists on the owner's Mac (`DroidLinkSigningBackup`). Its certificate has not been checked.
4. Firebase Authentication is not configured, and live rules have not been compared or backed up.
5. Two-device testing is outstanding.

## Decisions needed from the owner

- Does Friends ship enabled in 4.1? It is the headline feature, and release builds currently turn it off.
- Keep or drop `sparkPilot`? It is a separate `com.droidlink.app.stable.friends` test app that Codex left
  uncommitted, and it conflicts with the no-separate-app rule. It cannot build yet: its Firebase config is missing.

## Next action

1. Compile and test this branch with SDK 37 using the commands in `CLAUDE.md`. Fix any compile error first.
2. Run the 30-scenario Firebase suite again. This session changed no rules.
3. Fix KNOWN_ISSUES 2 before enabling invitation-only rooms.
4. Run the two-device reconnect checks in `development/TEST_RESULTS.md`.
