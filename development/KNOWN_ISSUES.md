# Known issues

Voice chat limits are listed in `development/v4.2/VOICE_CHAT.md`. The most important: no real-device test yet, the delay goal
of 150 ms is probably missed, and joiners do not hear each other with 3 or 4 players.

## Blocks release

1. **Friends has not been used on live Firebase yet.** Sign-in and rules were set up on 22 December 2026. The full
   flow has only run against local emulators.
2. **No two-device test yet.** Video, audio, controllers and freeze recovery are unproven on hardware.
3. **Signing key: resolved.** The key in the owner's backup matches 4.0. Certificate SHA-256:
   `f1bf8d9b8fe6aec751e98d0f49dc697d12acb5edd464e56d9a1b47d95818f94a`.

## Video freeze and "Measuring" report

The original incident has not been reproduced. The code review found two mechanisms that fit it:

- A slow TURN reply from an earlier attempt created a second peer. The statistics collector stayed on the
  first one and stopped. Fixed in `1fcb9f0`.
- A brief network drop deleted the joiner's claim and the host closed the peer. Fixed in `41f7de5`. A test with
  a real disconnect confirms that Firebase deletes the claim even when the player returns at once.

Look for `STALE_TURN_RESULT_IGNORED`, `DUPLICATE_PEER_DISCARDED`, `CLAIM_LOST_PEER_KEPT` and
`CLAIM_RESTORED` in the logs to confirm either one.

## Other

4. Guest rooms are open to anyone who knows or guesses a six-digit code. This is unchanged from 4.0.
5. Blocking a friend does not end a game already in progress.
6. Pressing buttons for 10 seconds on a screen that never changes can look like a freeze and cause a rejoin,
   at most once per minute of playback.
7. The Friends screen test sometimes stalled because the app never came to rest. It has not happened since `6cbd91a`
   (more than 60 runs), but the exact trigger was not isolated. If it returns, `run-android.sh` prints what was busy.
8. A friend gets a game invitation only while DroidLink is open on its menu. Background alerts need a paid server.
9. Name search finds only players who have opened a build with version code 49 or newer.
10. A relay route or a truly slow connection still adds delay that the app cannot remove.
11. GitHub issue #15, "Gamepad remote: unavailable": the host needs access to `/dev/uinput`, which most Android
   devices only allow with root or privileged setup. The app reports this correctly. It is a platform limit.
12. 3 to 4 players: the owner's first test on 28 December 2026 showed two joiners as Player 2. Two faults fixed in 4.2-alpha3 and
   tested on an emulator. Not confirmed on devices, and it is not certain which fault the owner saw. If it happens again, compare
   the numbers on the host's ready screen with the emulator's controller list.
13. Private rooms: the host may not write claims, so a new player can still take the seat of one whose signaling has just
   dropped. The first player then rejoins under another number. A fix needs a database rule change and the owner's approval.
14. The Player 4 controller is created when a third joiner arrives. A game that is already open may not see it.
