# Voice chat, 4.2 alpha

Branch `feat/v4.2-voice-chat`, started from `main` at `61e0220`. Flag: `VOICE_CHAT_ENABLED` in `app/build.gradle.kts`.

## How it works

| Part | File |
| --- | --- |
| Rules, settings, messages, reconnecting (no Android code) | `VoiceChatPolicy.kt` |
| Coordination, on its own thread | `VoiceChatManager.kt` |
| Separate WebRTC engine and connections | `VoiceEngine.kt` |
| Opening and closing the microphone | `VoiceMicrophone.kt` |
| Noise, gate, echo guard, levelling | `VoiceDsp.kt`, `jni/voice_dsp.c`, `jni/rnnoise/` |
| Microphone service, notification, floating button | `VoiceChatService.kt` |
| Panel and in-game chip | `VoiceChatUi.kt` |

1. After the controls channel opens, a joiner sends `VOICE_CAP|1`. A 4.1 host ignores it. A 4.2 host opens a second data
   channel, `droidlink-voice`. Never open it without that message: 4.1 treats any unknown channel as its controls.
2. Setup messages use that channel, which is already encrypted and limited to that player. Firebase, its rules and the
   relay server are unchanged.
3. When both players have turned voice on, the host offers a separate connection: Opus, mono, 20 ms, 16 to 32 kbps, repair
   data, almost nothing during silence, encrypted with new keys every time.
4. Each attempt has a higher number (epoch). Messages from older attempts are ignored. Failures wait 1, 2, 4, 8, then
   15 seconds. The game connection is never restarted for voice.

With 3 or 4 players, everyone talks with the host. Joiners do not hear each other yet. See Limits.

## Game sound stays separate

- Host: WebRTC's only microphone input per engine already carries the captured game, in stereo. Voice therefore has its own
  engine. It is never mixed into the game track.
- The voice output forbids capture (`ALLOW_CAPTURE_BY_NONE`), and game capture also excludes DroidLink itself. A player's
  voice cannot be sent back through the screen share.
- The device stays in normal audio mode, so the game keeps stereo and Bluetooth keeps music quality.
- Do not give `ExternalAudioProcessingFactory` to the game's engine. From WebRTC's design it would turn stereo to mono.

## Echo, in layers

1. The device's own canceller (`VOICE_COMMUNICATION` microphone). It is the only one that can know the full speaker sound,
   game included. If the device has none or refuses it, WebRTC's canceller takes over. Never both.
   WebRTC's canceller knows only the other player's voice, not the game.
2. The echo guard compares the loudness of the microphone with what the device is playing (game and voice), learns delay
   and strength, and sends nothing that could be just echo. It is off with wired, USB and LE headsets.
3. If the speaker is very loud in the microphone, the panel says so. In that state voice behaves like a walkie-talkie.

## Voices before the game

`VoicePriority.kt`. The joiner's DroidLink plays the game, so it lowers the game directly. The host's game is another app that
DroidLink cannot turn down alone, so the device's media volume goes down and voices are raised to make up part of it. The
stream to other players keeps its level. Quieter game sound also means less of it in the microphone.

## Button clicks

RNNoise lowers clicks, fans and room noise. The gate needs about 30 ms of real speech before it opens, and clicks are
shorter. DroidLink also knows when a button of the joiner was pressed and asks for more proof right after it. The host's own
buttons go to the game, so there only the sound itself is used. Clicks while a player is talking are reduced, not removed.

## Privacy

Off at every start, never saved as on. The microphone opens only when another player is connected to voice, or during a test.
Muting stops it. The notification shows the state. Nothing is recorded, and logs contain levels only.
Push-to-talk keeps the microphone open but sends nothing until the button is held.

## Playing with 4.1

Rooms now carry `PLAY_VERSION` ("4.1") instead of the app version, because 4.1 only accepts exactly "4.1". Raise it only for
a change that breaks play.

## Limits

- Echo, clicks, Bluetooth, heat, battery and delay are **not tested on real devices**.
- The 150 ms delay goal is probably missed: 124 to 144 ms was measured on an emulator before microphone, speaker and network.
- Another person or a television near the microphone can still be heard. Lower the sensitivity or use push-to-talk.
- Joiners do not hear each other. A direct link would show joiners each other's network address, so it is an owner decision.
- The host's push-to-talk works with the floating button only, because Android gives controller buttons to the game.
- The floating button is visible in the shared picture.
- Sound output follows Android's own output choice. There is no separate picker.
- Host must turn voice on while DroidLink is on screen. Android does not allow it from inside a game.

## Going back

- Remove from a build: set `VOICE_CHAT_ENABLED` to `false`.
- Source: `main` and tag `v4.1` are untouched.
- Phone: Android does not install an older version over a newer one, and uninstalling erases DroidLink's data. To return
  without losing data, build this branch with the flag off and a higher version code.
