# DroidLink 4.0 Beta (release candidate, unpublished)

Both devices must run 4.0 beta. As before, rooms only accept the same app version, so 4.0 and 3.7 cannot join each other.

## Controller
- Idle sticks: the joiner resends the current stick state every 250 ms, so a lost packet can't leave a stick stuck on the host.
- Releasing a stick to center always gets sent, even when the change is tiny.
- Holding the D-pad while moving a stick no longer drops the D-pad on the host.
- Lost button releases: if a button or D-pad message fails to send, or the control channel reconnects, the joiner resets the host and presses again only what is still held. Buttons can no longer stay stuck after a hiccup.
- Fast trigger taps are no longer swallowed by the 10 ms stick update limit.
- A recreated control channel that opens instantly is no longer missed.
- The final stick position is always delivered, even with no further movement.

## Video
- Competitive (previously "Low Latency") asks the display for 120 Hz on compatible screens. On Odin 3 this cut median display wait from about 26 ms to 11-12 ms in local tests.
- Captured frames are sent to the encoder before any diagnostic work.

## Connection
- A failed first connection attempt now stays on the connecting screen and stops cleanly after 15 seconds. It no longer shows the in-game screen as "reconnecting".
- Declining screen capture, or a screen-share failure, now deletes the room instead of leaving it joinable.

## Diagnostics
- Controller timing estimates no longer count the host's input time 1.5 times.
- The partial video timing sum is no longer labelled as frame age.

## Verified
- On Odin 3 (Android 15): 112 unit tests and 16 device tests. These include a single-device controller loopback over real WebRTC data channels and an opt-in live Firebase/TURN check.
- Not yet verified: a two-device session, real network loss, long-session heat and battery, and in-game behavior in Winlator, PS2 and Dolphin.

## Not in this beta
- A Quality preset (higher resolution and bitrate) waits for real-network measurements.
