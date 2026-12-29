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
  echo "== busiest threads"; adb shell "top -H -b -n 1 -d 2 -p $pid" | head -16
  echo "== frames drawn over 3 seconds"
  adb shell dumpsys gfxinfo "$APP" | grep -E "Total frames"; sleep 3; adb shell dumpsys gfxinfo "$APP" | grep -E "Total frames"
  echo "== main looper queue"; adb shell dumpsys activity "$APP" 2>/dev/null | grep -E -A25 "Looper \(main" | head -40
  echo "== screen"; adb shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1; adb shell cat /sdcard/ui.xml | grep -oE '(text|class|focused)="[^"]+"' | grep -vE 'focused="false"|class="android.view.View"' | head -40
  adb shell dumpsys input_method | grep -E "mInputShown|mServedView" | head
  adb shell "kill -3 $pid"; sleep 4
  adb shell 'cat $(ls -t /data/anr/* | head -1)' | grep -E -A75 '^"(main|Instr)' | grep -E '^"|utm=|^  at ' | head -70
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

run 180 "$PKG.SidewaysTypingTest,$PKG.ScreenRestartTest"
run 300 "$PKG.VoiceChatTest,$PKG.VoiceScreensTest"
adb logcat -d -s VoiceChatTest:I | grep -o "VOICE_RESULT .*"
run 600 "$PKG.FriendsRoomTest,$PKG.FriendsSmokeTest"
[ "${PICTURES:-0}" = 1 ] && adb logcat -d -s ScreenPicture:I | grep -o "PIC .*"
for i in $(seq 1 "${UI_REPEATS:-0}"); do
  echo "UI repeat $i"
  run 180 "$PKG.FriendsSmokeTest"
done
report
