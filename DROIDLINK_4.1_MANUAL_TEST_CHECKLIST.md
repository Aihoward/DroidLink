# DroidLink 4.1 · Physical and release checks

**Unrun checklist.** Record build commit, date, device, OS, controller firmware, network, number of players, result, reproduction steps and redacted evidence for each case. Never attach credentials, invite codes, Auth links or a raw database export.

## Safe setup

- [ ] Use separate disposable test devices or emulators for local debug. The package ID matches Stable. Never uninstall a user's 4.0 app to get a debug build onto it.
- [ ] Use the isolated Firebase setup in `tools/friend-rules-tests/README.md`. Each test device needs both reverse ports. Keep the emulator data alive across restart checks. Use synthetic aliases A, B, C and D plus E for overflow.
- [ ] Prepare a phone in portrait, a landscape handheld such as an Odin 3 and a Retroid Pocket, touchscreen and physical gamepad. Use direct local networking for the debug build. Reserve wide-area relay and stable upgrade checks for an authorized staged build.
- [ ] Take a baseline from 4.0 using the same game, emulator, quality, controls and network. Record time to first frame, audio, input mapping, battery and memory under comparable load.

## Identity and privacy

- [ ] Open the app without connecting Friends. Verify existing local name, avatar and settings. Confirm guest hosting and joining still work without social enrollment.
- [ ] Connect A and B explicitly. Search by exact ID and reserved handle. Confirm wrong case on a UID, partial names, invalid characters, duplicate handles, self-add and nonexistent IDs fail safely.
- [ ] Send both ways together. Expect one pending relationship. Verify cancel, decline, accept, remove and reconnect. Observe the one-minute send cooldown and 20-request limit using fixtures. Confirm both lists agree after restart.
- [ ] Link A to test credentials, verify it, sign out, reset password and sign back in on another device. Expect the same UID and relationships. Verify the anonymous sign-out warning by canceling. Never use a personal address in the emulator.
- [ ] Change display name and local avatar. Expect the remote name to update and the avatar file to stay local. Edit the name from two clients and confirm a stale revision cannot silently win.
- [ ] Block during a pending request, while accepted and with an invite pending. Check both directions for hidden presence and rejected future invitations. Unblock and confirm no friendship or invitation comes back.
- [ ] Toggle each privacy setting, quiet mode and alert category. Check with another UID. Verify account B cannot see A's blocked list, preferences or credentials.

## Presence, UI and alerts

- [ ] Put A in foreground, background, hosting, negotiating, connected, and disconnected states. Check B's corresponding label. No specific game title should appear.
- [ ] Force-stop A, disable Wi-Fi and restore it. Confirm stale presence expires within the 150-second freshness window plus observation delay. Test two devices on the same UID. Closing one must not hide the other.
- [ ] Verify online-first ordering on each page. Exercise empty states, next and previous, visibility changes, retries, a long display name, 1.3× font scale, landscape rotation and the on-screen keyboard.
- [ ] Use touch, then controller only. Navigate tabs, copy ID, search, accept, remove, cancel and dismiss dialogs with Back or B. Verify focus stays visible when names reorder. Verify no gamepad input leaks to gameplay from a modal.
- [ ] Send requests, acceptances and invitations while the recipient is idle and while actively playing. Check that banners open the appropriate screen, respect toggles and stay silent during play. Reopen after expiry and cancellation. No OS notification prompt should appear.

## Host, join and recovery

- [ ] Host a regular room and join using a six-digit code. Assign B/C/D to P2/P3/P4. Reject E. Remove P3 and admit E to P3 while P2 and P4 keep playing. Repeat with Friends off and Auth unavailable on an isolated backend.
- [ ] Start an invitation-only room, grant capture permission and wait for an offer. Use the lobby and in-session picker. B accepts without typing. Verify C cannot enter with a code alone. Confirm the host cannot send before an offered seat is ready.
- [ ] Test decline, cancel, duplicate, two-minute expiration, quiet mode, offline recipient, stale host, host close, reused code, wrong protocol, mismatched app version and a full room. No failed attempt should create an extra seat.
- [ ] Invite C and D, then race D and E for the last place. Expect one winner. Try the same account from two clients and verify one protected seat total.
- [ ] Trigger Recover Video. Confirm one replacement within 45 seconds, new join token and continued play for other users. Verify ordinary exit cannot reuse the invitation. Test network loss while releasing and a late disconnect from an earlier device.
- [ ] Deny capture and stop projection. Close host unexpectedly and repeat after reconnect. Check stale room and invite handling. Confirm existing gameplay is never replaced by an unsolicited invitation.

## Gameplay, performance and release

- [ ] Verify real screen capture, first frame, audio, resize, foreground service, latency, reconnection, analog axes, triggers, D-pad and buttons at two, three and four players. Inspect the existing game emulator's device assignment and verify no cross-player input or stuck buttons.
- [ ] Run 30 minutes idle, 30 minutes hosting and 30 minutes joining with Friends on and off. Record process memory, frame stalls, battery, thermal throttling, listener counts, connection peaks and downloaded bytes. Repeat opening and closing the roster 50 times. Investigate sustained resource growth.
- [ ] For an approved staging build, verify the Firebase plan, provider setup, current rule diff, data import preview, backup, rollback and allowed relay budget. Test two independent networks only when authorized. Stop before any billing change.
- [ ] On a dedicated 4.0 test installation, record package, signing certificate, version, profile, avatar and settings. Verify the candidate certificate against Stable, run the in-place upgrade, and compare every saved value. A mismatched key blocks the test. Keep the existing installation intact.
- [ ] Run all automated checks on the exact candidate. Verify version 4.1 / 48, signature, checksum, non-debuggable build and exclusion of probes. Record unresolved risks and obtain explicit authorization before any production backend change or publication.
