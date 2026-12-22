<div align="center">
  <img src="app/src/main/res/drawable-nodpi/droidlink_logo.png" width="180" alt="DroidLink logo">

# DroidLink

**Android-to-Android remote game streaming with low-latency video and controller transport.**

[![Android](https://img.shields.io/badge/Android-29%2B-3DDC84?logo=android&logoColor=white)](https://github.com/Aihoward/DroidLink)
[![Kotlin](https://img.shields.io/badge/Kotlin-Android-7F52FF?logo=kotlin&logoColor=white)](https://kotlinlang.org/)
[![WebRTC](https://img.shields.io/badge/Streaming-WebRTC-55ff33)](https://webrtc.org/)
[![License: MIT](https://img.shields.io/badge/License-MIT-yellow.svg)](LICENSE)
[![Latest Release](https://img.shields.io/github/v/release/Aihoward/DroidLink?label=stable&color=55ff33)](https://github.com/Aihoward/DroidLink/releases/latest)

[Download the latest APK](https://github.com/Aihoward/DroidLink/releases/latest) · [All releases](https://github.com/Aihoward/DroidLink/releases) · [Report an issue](https://github.com/Aihoward/DroidLink/issues)

</div>

## What is DroidLink?

DroidLink connects two Android devices for remote gameplay. The host shares game video and audio while the joining device receives the stream and sends controller input over WebRTC.

DroidLink updates retain the 4.0 Stable package and signing identity, so they install over that app and preserve its saved data. Everyone in a room must run the same app version.

## Features

- Android screen capture through MediaProjection
- Low-latency WebRTC video streaming
- H.264 hardware codec preference where supported
- Firebase Realtime Database room signaling
- Direct peer-to-peer connectivity with Cloudflare TURN fallback
- WebRTC DataChannel controller transport
- DroidLink Player 2 virtual controller integration
- Game-audio streaming through Android playback capture
- Auto, Balanced, Low Latency and Sharper Video presets with adaptive streaming
- Tap the connection indicator for ping, video resolution, frame rate and more diagnostics

## Download

DroidLink 4.1 is in development. Friends is included. It becomes available once the live Firebase project is set up; debug builds use local emulators. See the [roadmap](DROIDLINK_4.1_ROADMAP.md), [local setup](tools/friend-rules-tests/README.md) and [test report](DROIDLINK_4.1_TEST_REPORT.md). The published Stable download remains unchanged.

Download the [latest published stable release](https://github.com/Aihoward/DroidLink/releases/latest) on both devices. Install updates over DroidLink 4.0 Stable without uninstalling or clearing its data. Legacy 3.7 and Ghost packages are historical separate apps; new updates target the existing stable app only.

For Obtainium, keep tracking the stable APK from `Aihoward/DroidLink` with package ID `com.droidlink.app.stable`. Updates retain this package and signing certificate.

> Android may warn about installing apps from outside Google Play. Only download DroidLink APKs from this official repository.

## Basic use

1. Install the same DroidLink version on both Android devices.
2. Select **Host Game** on the first device and grant screen-capture permission.
3. Share the six-digit room code.
4. Select **Join Game** on the second device and enter the code.
5. Connect a supported controller to the joining device.
6. Use the in-session menu for game audio, settings, and diagnostics.

## Technology

| Area | Implementation |
| --- | --- |
| App | Kotlin, Android, Jetpack Compose |
| Video | WebRTC, MediaProjection, SurfaceViewRenderer |
| Signaling | Firebase Realtime Database |
| NAT traversal | STUN and Cloudflare TURN |
| Input | WebRTC DataChannel |
| Game audio | Android playback capture |

## Compatibility

- Performance depends on both devices, the game, and network conditions.
- Android playback-capture policy may prevent game audio from certain apps.
- Controller injection compatibility varies by device, game, emulator, and permission environment.
- DroidLink does not claim to bypass Android platform restrictions.

## Building

For the 4.0 release source, check out [the v4.0 tag](https://github.com/Aihoward/DroidLink/tree/v4.0). Prerequisites include Android Studio with the required SDK/NDK, its bundled JDK, Firebase signaling configuration, and a configured TURN credential service.

```bash
./gradlew :app:testDebugUnitTest
./gradlew :app:assembleDebug
```

Local credentials, signing keys, TURN secrets, and `local.properties` must never be committed.

## Project status

Device, game, audio capture and network behavior can vary. Physical-device results remain the source of truth for compatibility and latency.

## Security and privacy

- Screen capture requires Android's MediaProjection consent.
- Temporary room/signaling metadata is stored in Firebase for the active session.
- Private Firebase, TURN, Cloudflare, and signing credentials must not be published.

## Contributing

Bug reports should include the DroidLink version, both device models and Android versions, connection type, relevant `DroidLink` Logcat messages, and clear reproduction steps.

Use [GitHub Issues](https://github.com/Aihoward/DroidLink/issues) for reproducible bugs and compatibility reports.

## License

DroidLink is open-source software released under the [MIT License](LICENSE).

---

<div align="center">
  <strong>DroidLink</strong><br>
  Built for Android-to-Android multiplayer testing.
</div>
