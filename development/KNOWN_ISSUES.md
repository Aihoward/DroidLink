# Known issues

## Blocks release

1. **Friends is off in release builds.** `FRIENDS_ENABLED=false`. A check by Codex returned
   `CONFIGURATION_NOT_FOUND` for anonymous sign-in on the live project. Live rules are unknown.
2. **Private rooms do not survive a network drop.** Found by reading the code, not yet reproduced.
   - Host: `room.onDisconnect().removeValue()` deletes the whole private room, so rejoining and new invites fail.
   - Joiner: losing the claim also removes the proof needed for the 45-second recovery, so a new invitation is needed.
   - Suggested fix: expire rooms by the existing `live` heartbeat instead of deleting them, and add a rule
     letting the same user and token restore a claim within a short window. Needs new rules tests.
3. **The new fixes are not compiled with the Android SDK or run on a device.**
4. **Signing key not confirmed.** Expected certificate SHA-256:
   `f1bf8d9b8fe6aec751e98d0f49dc697d12acb5edd464e56d9a1b47d95818f94a`.

## Video freeze and "Measuring" report

The original incident has not been reproduced. The code review found two mechanisms that fit it:

- A slow TURN reply from an earlier attempt created a second peer. The statistics collector stayed on the
  first one and stopped. Fixed in `1fcb9f0`.
- A brief network drop deleted the joiner's claim and the host closed the peer. Fixed in `41f7de5`.

Look for `STALE_TURN_RESULT_IGNORED`, `DUPLICATE_PEER_DISCARDED`, `CLAIM_LOST_PEER_KEPT` and
`CLAIM_RESTORED` in the logs to confirm either one.

## Other

5. Guest rooms are open to anyone who knows or guesses a six-digit code. This is unchanged from 4.0.
6. Blocking a friend does not end a game already in progress.
7. Each ICE listener accepts 256 candidates in total. A very long session with many network changes could
   reach that and ignore later ones.
8. Pressing buttons for 10 seconds on a screen that never changes can look like a freeze and cause one rejoin.
9. GitHub CI has been checking against API 36 because API 37 was unavailable there.
10. GitHub issue #15, "Gamepad remote: unavailable", is open and has not been investigated.
