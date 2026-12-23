#!/usr/bin/env bash
# Measures streaming and button delay on an Android emulator while its loopback interface imitates Wi-Fi.
# Needs a rootable emulator image. Results are the LAB_RESULT lines.
set -u
RUNNER=com.droidlink.app.stable.test/androidx.test.runner.AndroidJUnitRunner
./gradlew :app:installDebug :app:installDebugAndroidTest || exit 1
adb root; sleep 4; adb wait-for-device
adb shell getenforce; adb shell uname -r
adb shell tc qdisc replace dev lo root netem delay 1ms || { echo "This emulator cannot shape traffic"; exit 1; }

# Class 1:2 is the host's Wi-Fi: everything addressed to the joiner. The way back gets only the plain delay.
adb shell "tc qdisc replace dev lo root handle 1: prio bands 2 priomap 0 0 0 0 0 0 0 0 0 0 0 0 0 0 0 0 &&
  tc qdisc add dev lo parent 1:1 handle 10: netem delay 10ms 2ms && tc qdisc add dev lo parent 1:2 handle 20: netem delay 10ms 2ms" \
  || { echo "cannot shape: no packet classes"; exit 1; }
shape() { adb shell "tc qdisc change dev lo parent 1:2 handle 20: netem $*" || echo "SHAPE FAILED: $*"; }
loss() { adb shell "tc qdisc change dev lo parent 1:1 handle 10: netem $*" || echo "SHAPE FAILED: $*"; }
result=0
lab() {
  adb logcat -c
  adb shell "am instrument -w -e class com.droidlink.app.LatencyLabTest#$1 -e lab $1 $2 $RUNNER" > /tmp/lab.txt 2>&1 &
  local running=$! port=
  if [ "$1" = video ]; then
    for i in $(seq 1 60); do
      port=$(adb logcat -d -s LatencyLab:I | sed -n 's/.*LAB_PORT \([0-9]*\) .*/\1/p' | tail -1)
      [ -n "$port" ] && break; sleep .5
    done
    adb shell "tc filter del dev lo parent 1: 2>/dev/null; tc filter add dev lo parent 1: protocol ip prio 1 u32 match ip dport ${port:-0} 0xffff flowid 1:2 &&
      tc filter add dev lo parent 1: protocol ipv6 prio 2 u32 match ip6 dport ${port:-0} 0xffff flowid 1:2" || echo "SHAPE FAILED: port $port"
  fi
  wait $running
  adb logcat -d -s LatencyLab:I | grep LAB_RESULT || { echo "NO RESULT: $1 $2"; tail -25 /tmp/lab.txt; }
  grep -q "^OK" /tmp/lab.txt || { result=1; grep -m3 -E "Error|Exception|FAIL" /tmp/lab.txt; }
}
SECS="${SECS:-40}"

lab video "-e name warm-up -e seconds 15"
for round in 1 2; do
  for guard in off on; do
    shape delay 10ms 2ms rate 30mbit limit 300
    lab video "-e name good-wifi -e guard $guard -e seconds 20"
    shape delay 10ms 2ms rate 2500kbit limit 300
    lab video "-e name weak-uplink -e guard $guard -e seconds $SECS"
    ( while true; do shape delay 10ms 2ms rate 12mbit limit 300; sleep 12; shape delay 10ms 3ms rate 2mbit limit 300; sleep 6; done ) & swing=$!
    lab video "-e name swinging-wifi -e guard $guard -e seconds $SECS"
    kill $swing; wait $swing 2>/dev/null
  done
  adb shell tc -s qdisc show dev lo | grep -A1 -E "netem (10|20):"
  loss delay 15ms 3ms loss 5%
  lab buttons "-e name 5%-loss/old -e seconds 30"
  lab buttons "-e name 5%-loss/probe -e probe on -e seconds 30"
  loss delay 10ms 2ms
done
exit $result
