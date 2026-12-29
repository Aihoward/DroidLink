#!/usr/bin/env bash
# Builds, signs and checks the DroidLink stable APK on the owner's Mac.
#
#   bash tools/build-signed-release.sh            build the signed APK
#   bash tools/build-signed-release.sh install    update the app on the plugged-in phone, keeping its data
#   bash tools/build-signed-release.sh verify FILE [VERSION CODE]
#
# The signing password comes from the Mac's Keychain, or is typed. It is never shown or saved, and goes only to
# keytool and Gradle.
# This script never creates a key, never uninstalls the app and never publishes anything.
set -euo pipefail

PKG="com.droidlink.app.stable"
VERSION="4.2-alpha3"
CODE="52"
CERT="f1bf8d9b8fe6aec751e98d0f49dc697d12acb5edd464e56d9a1b47d95818f94a" # published 4.0 Stable
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
OUT="$ROOT/release-output"
APK="$OUT/DroidLink-v$VERSION.apk"
KEY="${DROIDLINK_KEYSTORE_PATH:-$HOME/AndroidStudioProjects/DroidLinkSigningBackup/Stable 4.0+/droidlink-stable.p12}"
KEYCHAIN_ITEM="DroidLink Stable Signing 4.0+"
SDK="${ANDROID_HOME:-$HOME/Library/Android/sdk}"
STUDIO_JAVA="/Applications/Android Studio.app/Contents/jbr/Contents/Home"
if [ -d "$STUDIO_JAVA" ]; then export JAVA_HOME="$STUDIO_JAVA"; fi
if [ -n "${JAVA_HOME:-}" ]; then export PATH="$JAVA_HOME/bin:$PATH"; fi
export ANDROID_HOME="$SDK"

stop() { echo; echo "STOPPED: $*" >&2; exit 1; }

sha256() { if command -v shasum >/dev/null; then shasum -a 256 "$1"; else sha256sum "$1"; fi | cut -d' ' -f1; }

verify() {
  local apk="$1" version="${2:-$VERSION}" code="${3:-$CODE}" tools info manifest certs
  [ -f "$apk" ] || stop "There is no APK at $apk"
  tools="$(for d in "$SDK"/build-tools/*; do [ -x "$d/apksigner" ] && [ -x "$d/aapt" ] && echo "$d"; done | sort -V | tail -1)"
  [ -n "$tools" ] || stop "Android build-tools were not found in $SDK"
  info="$("$tools/aapt" dump badging "$apk")" || stop "The APK cannot be read."
  case "$info" in
    *"package: name='$PKG' versionCode='$code' versionName='$version'"*) ;;
    *) stop "Wrong app or version. Expected $PKG $version ($code)." ;;
  esac
  case "$info" in *application-debuggable*) stop "This is a debug build. It must not be shared." ;; esac
  manifest="$("$tools/aapt" dump xmltree "$apk" AndroidManifest.xml)" || stop "The APK manifest cannot be read."
  case "$manifest" in *RenderProbeActivity*|*CaptureProbeActivity*) stop "Test screens must not ship." ;; esac
  certs="$("$tools/apksigner" verify --print-certs "$apk" 2>/dev/null)" || stop "The APK is not signed correctly."
  certs="$(printf '%s\n' "$certs" | sed -n 's/.*certificate SHA-256 digest: *\([0-9a-fA-F]\{64\}\).*/\1/p' | tr 'A-F' 'a-f' | sort -u)"
  [ "$certs" = "$CERT" ] || stop "Signed with a different key than 4.0. Do not install or share it."
  echo "OK: $PKG $version ($code), release build, signed with the 4.0 key"
}

build() {
  [ -f "$KEY" ] || stop "The signing key was not found at: $KEY"
  command -v keytool >/dev/null || stop "Java was not found. Install or open Android Studio first."
  [ -d "$SDK" ] || stop "The Android SDK was not found at $SDK"

  local password="" found
  if command -v security >/dev/null; then
    echo "Looking for the signing password in your Mac's Keychain."
    echo "If your Mac asks, type your Mac login password and choose Allow."
    password="$(security find-generic-password -s "$KEYCHAIN_ITEM" -w 2>/dev/null)" || password=""
  fi
  if [ -n "$password" ]; then
    echo "OK: found it in the Keychain."
  else
    echo "It was not available from the Keychain. In Keychain Access, search for: $KEYCHAIN_ITEM"
    echo "Copy its password, paste it here with Command-V and press Return. Nothing will show, that is normal."
    IFS= read -rs password || true; echo
  fi
  [ -n "$password" ] || stop "No password was given."
  found="$(DROIDLINK_KEYSTORE_PASSWORD="$password" keytool -J-Duser.language=en -list -v -keystore "$KEY" -alias droidlink \
    -storepass:env DROIDLINK_KEYSTORE_PASSWORD 2>/dev/null)" || stop "The password is wrong, or the key file has no 'droidlink' key."
  found="$(printf '%s\n' "$found" | sed -n 's/.*SHA256: *\([0-9A-Fa-f:]\{95\}\).*/\1/p' | head -1 | tr -d ':' | tr 'A-F' 'a-f')"
  [ "$found" = "$CERT" ] || stop "This is not the key that signed 4.0 (found ${found:-none}). Nothing was built."
  echo "OK: this is the key that signed 4.0."

  echo "Building. The first time can take a while because tools are downloaded."
  cd "$ROOT"
  # No configuration cache and no daemon: neither may keep a copy of the password.
  DROIDLINK_KEYSTORE_PATH="$KEY" DROIDLINK_KEYSTORE_PASSWORD="$password" \
    bash ./gradlew --no-daemon --no-configuration-cache :app:clean :app:assembleRelease \
    || stop "The build failed. Copy the lines above to Claude. They do not contain the password."
  unset password

  mkdir -p "$OUT"
  cp app/build/outputs/apk/release/app-release.apk "$APK"
  verify "$APK"
  (cd "$OUT" && echo "$(sha256 "$APK")  DroidLink-v$VERSION.apk" > SHA256SUMS.txt && cat SHA256SUMS.txt)
  echo
  echo "DONE. Your signed APK: $APK"
  if command -v open >/dev/null; then open "$OUT" || true; fi
}

install_apk() {
  verify "$APK"
  local adb="$SDK/platform-tools/adb" before after
  [ -x "$adb" ] || stop "adb was not found in $SDK/platform-tools"
  [ "$("$adb" devices | grep -c 'device$')" = 1 ] || stop "Plug in exactly one phone, turn on USB debugging and accept its prompt."
  before="$("$adb" shell dumpsys package "$PKG" | sed -n 's/.*versionName=//p' | head -1 | tr -d '\r')"
  echo "On the phone now: DroidLink ${before:-not installed}"
  "$adb" install -r "$APK" || stop "The update was refused. Do NOT uninstall the app, that would erase its data. Show Claude the message above."
  after="$("$adb" shell dumpsys package "$PKG" | sed -n 's/.*versionName=//p' | head -1 | tr -d '\r')"
  echo "DONE. On the phone now: DroidLink $after"
}

case "${1:-build}" in
  build) build ;;
  install) install_apk ;;
  verify) [ $# -ge 2 ] || stop "Say which APK to check."; verify "$2" "${3:-}" "${4:-}" ;;
  *) stop "Use build, install or verify." ;;
esac
