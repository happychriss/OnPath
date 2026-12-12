#!/usr/bin/env bash
# How long a map area the user asked for takes on a real phone (owner 2026-12-11, the threshold of the wait box): runs
# the androidTest tool class MapLoadMeasure on the phone – per place: server status (built?), the search pick, the
# area's states, joined, the wait window gone, then a route in the area – and writes its lines as a CSV.
#   ADB_LIBUSB=1 tools/dev/device.sh pixel -- tools/dev/measure_map_load.sh <net label> [set a|b] [rounds (10)] [slow]
# "slow" as 4th argument: the phone's traffic goes through tools/dev/slow_link_proxy.py on this computer (adb reverse +
# the phone's global HTTP proxy; SLOW="--down-mbit 10 --up-mbit 3 --rtt-ms 60"), removed again at the end (trap).
# Env: BUILD=0 skips the build, INSTALL=0 the install, SKIP=N starts after N places; OUT (default ~/onpath-cells-work/measure-map-load/<stamp>).
# Needs a build with the TEST map key (~/.gradle/gradle.properties onpath.mapKey.test). Exit: 0 measured, 1 failed, 3 build/install.
set -uo pipefail
net=${1:?net label}; set_=${2:-a}; max=${3:-10}; slow=${4:-}
ROOT=$(cd "$(dirname "$0")/../.." && pwd)
OUT=${OUT:-$HOME/onpath-cells-work/measure-map-load/$(date +%Y-%m-%d_%H%M)}; mkdir -p "$OUT"
PKG=${ONPATH_PKG:-com.onpath.app.test} # the debug build „OnPath Test“
A=(adb); [ -n "${ANDROID_SERIAL:-}" ] && A=(adb -s "$ANDROID_SERIAL")
if [ "${BUILD:-1}" = 1 ]; then
  (cd "$ROOT" && tools/dev/gradle_slot.sh -- ./gradlew -q assembleDebug assembleDebugAndroidTest) > "$OUT/build.log" 2>&1 || { tail -30 "$OUT/build.log"; exit 3; }
fi
if [ "${INSTALL:-1}" = 1 ]; then
  "${A[@]}" install -r -t "$ROOT/app/build/outputs/apk/debug/app-debug.apk" >/dev/null || { echo "app APK not installed"; exit 3; }
  "${A[@]}" install -r -t "$ROOT/app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk" >/dev/null || { echo "test APK not installed"; exit 3; }
fi
"${A[@]}" shell dumpsys package $PKG | grep -m1 versionName | tr -d ' ' > "$OUT/build.txt"
git -C "$ROOT" rev-parse --short HEAD >> "$OUT/build.txt"
proxy_pid=""
cleanup() {
  if [ -n "$slow" ]; then
    "${A[@]}" shell settings put global http_proxy :0 >/dev/null 2>&1
    "${A[@]}" shell settings delete global http_proxy >/dev/null 2>&1
    "${A[@]}" reverse --remove tcp:8899 >/dev/null 2>&1
    [ -n "$proxy_pid" ] && kill "$proxy_pid" 2>/dev/null
    echo "proxy removed: $("${A[@]}" shell settings get global http_proxy)"
  fi
}
trap cleanup EXIT INT TERM
if [ -n "$slow" ]; then
  python3 "$ROOT/tools/dev/slow_link_proxy.py" --port 8899 ${SLOW:---down-mbit 10 --up-mbit 3 --rtt-ms 60} --log "$OUT/proxy.log" &
  proxy_pid=$!
  sleep 1
  "${A[@]}" reverse tcp:8899 tcp:8899 >/dev/null && "${A[@]}" shell settings put global http_proxy 127.0.0.1:8899
  echo "slow link: ${SLOW:---down-mbit 10 --up-mbit 3 --rtt-ms 60}" | tee "$OUT/link.txt"
fi
"${A[@]}" logcat -c
"${A[@]}" shell am instrument -w -r -e onpathTool 1 -e measureSet "$set_" -e measureNet "$net" -e measureMax "$max" -e measureSkip "${SKIP:-0}" \
  -e class com.onpath.app.e2e.MapLoadMeasure $PKG.test/androidx.test.runner.AndroidJUnitRunner > "$OUT/instrument.txt" 2>&1
rc=1; grep -q "^OK (" "$OUT/instrument.txt" && ! grep -q "STATUS_CODE: -[34]" "$OUT/instrument.txt" && rc=0
"${A[@]}" logcat -d > "$OUT/logcat.txt" 2>&1
grep -o "ONPATH_MEASURE .*" "$OUT/logcat.txt" | sed 's/^ONPATH_MEASURE //' > "$OUT/measure.txt"
python3 - "$OUT/measure.txt" "$OUT/rounds-$net.csv" <<'PY'
import csv, sys
rows = []
for line in open(sys.argv[1]):
    kind, *kv = line.split()
    if kind not in ("round", "skip"): continue
    d = {"kind": kind}
    d.update(x.split("=", 1) for x in kv if "=" in x)
    rows.append(d)
keys = []
for r in rows:
    for k in r:
        if k not in keys: keys.append(k)
with open(sys.argv[2], "w", newline="") as f:
    w = csv.DictWriter(f, fieldnames=keys); w.writeheader(); w.writerows(rows)
print(f"{sum(r['kind'] == 'round' for r in rows)} rounds, {sum(r['kind'] == 'skip' for r in rows)} skipped → {sys.argv[2]}")
PY
[ $rc = 0 ] || grep -E "INSTRUMENTATION_(RESULT|CODE)|STATUS_CODE: -[34]|stack=|Error|Process crashed|FAILURES" "$OUT/instrument.txt" | head -12
echo "Files: $OUT"
exit $rc
