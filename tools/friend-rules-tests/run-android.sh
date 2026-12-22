#!/usr/bin/env bash
# Runs the Friends Android tests on the connected emulator. Start it through firebase emulators:exec.
# A run that stalls is stopped, and the app's thread stacks are printed so the cause can be found.
set -u
PKG=com.droidlink.app
APP=com.droidlink.app.stable

report() {
  adb logcat -d -s DroidLink:V RepoOperation:V AndroidRuntime:E ActivityManager:E \
    | grep -E "TEST_WAIT|FRIENDS_|CLAIM|SLOT|room|Text = |ANR|FATAL|Exception" | tail -120
}

stacks() {
  adb root >/dev/null 2>&1; sleep 3; adb wait-for-device
  local pid; pid=$(adb shell pidof "$APP" | tr -d '\r')
  echo "STALLED: pid=${pid:-none}"
  [ -n "${pid:-}" ] || return
  adb shell "kill -3 $pid"; sleep 4
  adb shell 'cat $(ls -t /data/anr/* | head -1)' | grep -E -A45 '^"(main|Instr)' | head -130
}

run() {
  timeout --kill-after=20 "$1" ./gradlew :app:connectedDebugAndroidTest \
    "-Pandroid.testInstrumentationRunnerArguments.class=$2"
  local result=$?
  if [ $result -ne 0 ]; then
    [ $result -ge 124 ] && stacks
    report
    exit $result
  fi
}

run 480 "$PKG.FriendsRoomTest,$PKG.FriendsSmokeTest"
for i in $(seq 1 "${UI_REPEATS:-0}"); do
  echo "UI repeat $i"
  run 180 "$PKG.FriendsSmokeTest"
done
report
