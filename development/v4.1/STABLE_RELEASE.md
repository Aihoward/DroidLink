# DroidLink 4.1 update

> **Current process, 22 December 2026**
> 1. On the owner's Mac, run `bash tools/build-signed-release.sh`. It checks the key, builds, signs and verifies the APK
>    in `release-output/`. The password comes from the
>    owner's macOS Keychain, or the owner types it. Never put it in chat, Git or logs.
> 2. Run `bash tools/build-signed-release.sh install` to update a plugged-in phone without losing data.
> 3. With the owner's approval, publish a GitHub **pre-release** with `PRERELEASE_NOTES.md` and test with `TESTER_GUIDE.md`.
> 4. After testing passes and the owner approves, publish 4.1 as the normal release.
>
> The sections below are the earlier plan. Friends is included in release builds and the live Firebase setup is done,
> see `FIREBASE_SETUP.md`.

Ship one normal APK from Aihoward/DroidLink. It must install over published 4.0 Stable and retain profiles, preferences, avatars, and app data. No new application ID, new signing key, Ghost APK, or debug APK release.

## Permanent identity

- Package: `com.droidlink.app.stable`
- Version: `4.1`, version code `48` (4.0 uses code 47)
- Required 4.0 Stable signing-certificate SHA-256: `f1bf8d9b8fe6aec751e98d0f49dc697d12acb5edd464e56d9a1b47d95818f94a`
- Signing inputs: local `DROIDLINK_KEYSTORE_PATH` and `DROIDLINK_KEYSTORE_PASSWORD`. Keep credentials and the keystore out of Git, logs, chat and release assets. Existing configuration uses alias `droidlink` and matching store/key passwords.

The Windows environment currently has no configured stable signing credentials; the only located keystore is Android's debug key, which must not be used. Build/publication is blocked until the original 4.0 Stable key is available. Do not generate a replacement or uninstall the current app.

## Included behavior

The existing 4.1 friend system provides opt-in Friend IDs, requests, accept/decline/remove/block, online presence and expiring in-app room invitations. Room-code joining remains available without social sign-in. Anonymous friend identity survives an ordinary app update; it has no account recovery after uninstall/clear-data. The release also includes bounded video recovery, first-frame timeout, a manual Recover Video action, RTC stats retry/stale-result handling, host projection-stop cleanup, capture-region resizing and quality adaptation updates.

Only connection/quality policy and source validation are confirmed here. The reported scrcpy freeze has not been reproduced in a two-device gameplay session; no measured latency gain or guarantee of zero blur is claimed.

## Validate and sign

Use the project SDK 37/NDK configuration and provisioned JDK 25. Checks that do not create an installable alternative APK:

    ./gradlew :app:testDebugUnitTest :app:lintRelease :app:compileReleaseKotlin

With the existing stable key configured locally:

    ./gradlew :app:assembleRelease

On Windows, verify with:

    ./tools/Verify-StableApk.ps1 -Apk ./app/build/outputs/apk/release/app-release.apk

On another OS, perform equivalent package/version/non-debuggable/probe exclusion/signature checks with aapt/apksigner. Compare the signing certificate directly against the downloaded public v4.0 APK as well. Verify an `adb install -r` preserves the installed stable profile when a device is available; never uninstall or clear data to bypass a mismatch.

## Friends backend

The app uses its existing configured Firebase project for rooms and friends. Anonymous Auth must be enabled and the social rules/indexes in `database.rules.json` must be active. First run `tools/friend-rules-tests` against the isolated database emulator, then validate in staging. Before updating production, inspect/back up its current rules and preserve any newer room rules; do not overwrite unknown live changes. No production Auth or rules deployment was performed in this preparation.

A live anonymous-sign-in check of the configured project returned `CONFIGURATION_NOT_FOUND` during preparation. No temporary user or social data was created. Firebase Authentication configuration must be corrected before claiming the friend system is operational.

## Preparation checks

Normal 4.1 stable-source checks passed locally: 128 JVM tests with zero failures, release Kotlin compilation, and release lint with zero errors, 49 warnings and one hint. The release verifier accepted the actual published 4.0 APK/certificate and rejected the retired Ghost APK. No separate APK was built in this stable preparation. Signing and a device update test remain blocked on the original production key; two-device streaming and friends functionality remain unverified.

## Publish

Continue the existing `feat/v4.1-recovery-friends` branch and PR #16 into `release/v4.0-stable`. Preserve main's newer website changes. After signing/backend checks pass, create a fresh v4.1 tag and normal release on Aihoward/DroidLink, upload `DroidLink-v4.1.apk` plus checksum, verify the uploaded download, and mark it Latest. Leave v4.0 and all prior downloads intact. Update main's version-specific website download selection with a minimal docs-only change after the release exists.

Both players must update to 4.1. Installation instructions: install over 4.0 Stable without uninstalling, clearing data or switching packages.
