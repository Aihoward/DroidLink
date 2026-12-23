# DroidLink 4.1 two-player test

Takes about 30 minutes. You need two Android devices (Android 10 or newer) in different places, and a call or chat
to talk on. Both need DroidLink 4.1. One person is the **host** and runs the game, the other is the **joiner**.

## Before updating

If 4.0 is installed and a second device is available, record a short baseline first: same game, preset, network and devices; time to first frame, ping, decoded FPS and subjective controller delay. Do not downgrade, uninstall or clear app data to obtain a baseline. A missing baseline stays unmeasured until a safe comparison is arranged.

## Install

1. **Do not uninstall DroidLink 4.0.** That would erase your profile.
2. Download `DroidLink-v4.1.apk` from the pre-release page, open it and choose Update.
3. Open DroidLink. Your name, picture and settings should still be there. If Android refuses the update, stop and
   send a screenshot of the message.

## Part 1: room code

| # | Do this | It should |
| --- | --- | --- |
| 1 | Host starts a game and shares the code. Joiner joins. | Show video, play sound, and respond to every button and stick |
| 2 | Joiner turns Wi-Fi **off for 5 seconds**, then on. Mobile data off. | Bring video back by itself, with the same player number |
| 3 | Same again for 20 seconds. | Do the same |
| 4 | Joiner switches from Wi-Fi to mobile data while playing. | Recover by itself |
| 5 | Host turns Wi-Fi off for 5 seconds. | Recover for both |
| 6 | Watch the connection indicator. | Never stay on "Measuring" for more than 15 seconds |
| 7 | After each recovery, use buttons, sticks and sound. | Work, with no button stuck down |
| 8 | Joiner leaves normally, then joins again. | Give working video both times |

## Part 2: Friends

| # | Do this | It should |
| --- | --- | --- |
| 9 | Both open Friends and tap CONNECT FRIENDS. | Show a Friend ID. Note it down. |
| 10 | Joiner turns the device sideways, opens Add and types the host's ID. | Keep the text box visible above the keyboard |
| 11 | Send the request. Host accepts it. | Show both as friends |
| 12 | Host invites the joiner to a game. Joiner accepts. | Start the game without a room code |
| 13 | Repeat test 2 in this game. | Recover without a new invitation |
| 14 | Host blocks the joiner after the game. | Stop new requests and invitations. Unblock when done. |
| 15 | Move through every Friends tab with a controller. | Always show the page of the highlighted tab |

## Part 3: new in test version 2

Both devices must show **4.1 (49)** on the About page.

| # | Do this | It should |
| --- | --- | --- |
| 16 | In Friends, Add, type the first letters of the other player's name. | List that player with their Friend ID |
| 17 | Host turns on Private lobby, starts hosting and taps INVITE on a free seat. The friend stays on the DroidLink menu. | Show the friend as INVITED, then in the seat after they accept |
| 18 | Do the same with Private lobby off. | Let the friend join from the invite, without typing the code |
| 19 | In the friends list, tap INVITE TO PLAY. | Open a private lobby and send the invite by itself |
| 20 | Play for five minutes with the host far from the router. Compare with test version 1 if you can. | Keep up with your presses. A simpler picture for a while is expected |
| 21 | Connect or disconnect a controller during a game. | Keep the game running |

After test 20, open STATS on the joiner and the host and send a screenshot of each.

**Do not sign out of Friends** unless you have linked an email. An unlinked Friend ID cannot be recovered.

## Report back

For each number: PASS, FAIL, or NOT RUN. A failure or not-run is not a pass. For a failure, also send the time it happened, both device models, both networks (Wi-Fi or mobile), recovery time, what you expected and observed, and a screenshot or screen recording if possible. Do not include room codes, Friend IDs, emails, Auth links or unredacted logs.

Copy this report back to the development session:

```text
Build: v4.1-rc2 (4.1 / 49)
Date/time and time zone:
Host device / Android / network:
Joiner device / Android / network:
Game/emulator and controller(s):
Preset:
4.0 baseline (if measured): first frame / RTT / FPS / input feel:
RC1: first frame / RTT / FPS / input feel:
4.0 -> RC1 upgrade: name / picture / settings retained? PASS / FAIL / NOT RUN
01 Room code video/audio/input:
02 Joiner Wi-Fi 5s drop:
03 Joiner Wi-Fi 20s drop:
04 Joiner Wi-Fi/mobile handoff:
05 Host Wi-Fi 5s drop:
06 Measuring <=15s:
07 Input/audio after recovery:
08 Leave and rejoin:
09 Friends connect:
10 Landscape keyboard:
11 Request and accept:
12 Invite and accept:
13 Private room reconnect:
14 Block/unblock:
15 Controller tab navigation:
16 Find by name:
17 Invite, private lobby:
18 Invite, room with a code:
19 Invite from friends list:
20 Weak host Wi-Fi:
21 Controller connected in game:
Failures / recovery durations / redacted evidence:
```

This is the initial smoke test, not the entire release matrix. After these cases, follow [the complete physical checklist](../../DROIDLINK_4.1_MANUAL_TEST_CHECKLIST.md) and [outstanding tests](../TEST_RESULTS.md), including repeated freezes, force-stop/seat expiry, clock skew, 3–4 players, capture stop/rotation, 30-minute sessions and matched 4.0 vs. 4.1 latency measurements. No normal release until all applicable gates are resolved and the owner approves.
