# DroidLink 4.1 two-player test

Takes about 30 minutes. You need two Android devices (Android 10 or newer) in different places, and a call or chat
to talk on. Both need DroidLink 4.1. One person is the **host** and runs the game, the other is the **joiner**.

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

**Do not sign out of Friends** unless you have linked an email. An unlinked Friend ID cannot be recovered.

## Report back

For each number: pass or fail. For a fail, also send the time it happened, both device models, both networks
(Wi-Fi or mobile), and a screenshot or screen recording.
