#!/usr/bin/env bash
# Measures streaming and button delay on an Android emulator while its loopback interface imitates Wi-Fi.
# Needs a rootable emulator image. Results are the LAB_RESULT lines.
set -u
RUNNER=com.droidlink.app.stable.test/androidx.test.runner.AndroidJUnitRunner
./gradlew :app:installDebug :app:installDebugAndroidTest || exit 1
adb root; sleep 4; adb wait-for-device
adb shell getenforce; adb shell uname -r
adb shell tc qdisc replace dev lo root netem delay 1ms || { echo "This emulator cannot shape traffic"; exit 1; }

shape() { adb shell "tc qdisc replace dev lo root netem $*" || echo "SHAPE FAILED: $*"; }
result=0
lab() {
  adb logcat -c
  adb shell "am instrument -w -e class com.droidlink.app.LatencyLabTest#$1 -e lab $1 $2 $RUNNER" > /tmp/lab.txt 2>&1
  adb logcat -d -s LatencyLab:I | grep LAB_RESULT || { echo "NO RESULT: $1 $2"; tail -25 /tmp/lab.txt; }
  grep -q "^OK" /tmp/lab.txt || { result=1; grep -m3 -E "Error|Exception|FAIL" /tmp/lab.txt; }
}
FAST="WebRTC-ProbingScreenshareBwe/${PACING:-2.5,500,80,40,-60,3}/"
SECS="${SECS:-30}"

for round in 1 2; do
  shape delay 10ms 2ms rate 30mbit limit 2000
  lab video "-e name good-wifi/old-pacing -e seconds $SECS"
  lab video "-e name good-wifi/new-pacing -e seconds $SECS -e trials $FAST"
  # A weak uplink with the deep buffer that home routers have.
  shape delay 10ms 2ms rate 2500kbit limit 1000
  lab video "-e name weak-uplink/old -e seconds $SECS"
  lab video "-e name weak-uplink/new-pacing -e seconds $SECS -e trials $FAST"
  lab video "-e name weak-uplink/new-pacing+guard -e guard on -e seconds $SECS -e trials $FAST"
  # Wi-Fi that swings between good and bad.
  ( while true; do shape delay 10ms 2ms rate 12mbit limit 1000; sleep 7; shape delay 10ms 3ms rate 1800kbit limit 1000; sleep 4; done ) & swing=$!
  lab video "-e name swinging-wifi/old -e seconds $SECS"
  lab video "-e name swinging-wifi/new-pacing -e seconds $SECS -e trials $FAST"
  lab video "-e name swinging-wifi/new-pacing+guard -e guard on -e seconds $SECS -e trials $FAST"
  kill $swing; wait $swing 2>/dev/null
  shape delay 15ms 3ms loss 5%
  lab buttons "-e name 5%-loss/old -e seconds $SECS"
  lab buttons "-e name 5%-loss/probe -e probe on -e seconds $SECS"
done
exit $result
