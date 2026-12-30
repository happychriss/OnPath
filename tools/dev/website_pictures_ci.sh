#!/usr/bin/env bash
# HELPER, never merge: one group of WebsitePicturesTool on the runner's emulator ($GROUP, $PLANG, $PICS).
set -uo pipefail
adb root || true; adb wait-for-device; sleep 3
adb shell settings put global auto_time 0; adb shell settings put global auto_time_zone 0
adb shell settings put system time_12_24 24
adb shell setprop persist.sys.timezone Europe/Berlin
# the phone speaks the picture language (share sheet, dialogs), looks like the older pictures, no notification signs
ready() { for _ in $(seq 1 90); do [ "$(adb shell getprop sys.boot_completed 2>/dev/null | tr -d '\r')" = 1 ] && adb shell pm path com.android.settings >/dev/null 2>&1 && return; sleep 3; done; }
adb shell setprop persist.sys.locale "$([ "$PLANG" = de ] && echo de-DE || echo en-US)"
adb shell "stop; setprop sys.boot_completed 0; start"; sleep 15; ready; sleep 20
adb shell cmd overlay list | grep -i emulation | head -20
adb shell cmd overlay enable-exclusive --category com.android.internal.emulation.pixel_6 || true
adb shell wm density 356
adb shell settings put global window_animation_scale 0; adb shell settings put global transition_animation_scale 0; adb shell settings put global animator_duration_scale 0
adb shell cmd statusbar send-disable-flag notification-icons || true
adb emu geo fix 11.1094 46.6955
# the pictures on the way show the real clock: a morning
adb shell "date $(date +%m%d)0905$(date +%Y).00" || true
adb shell wm size; adb shell date
adb install -r -t app/build/outputs/apk/debug/app-debug.apk
adb install -r -t app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
adb logcat -G 16M; adb logcat -c || true
R=$(adb shell pm list instrumentation | tr -d '\r' | grep com.onpath.app | head -1 | sed 's/^instrumentation://; s/ .*//')
echo "runner $R"
mkdir -p out/pics
# as root the test's own position (cmd location … set-test-provider-location) is refused: back to the shell user
adb unroot; sleep 3; adb wait-for-device
SRC=app/src/androidTest/java/com/onpath/app/e2e/WebsitePicturesTool.kt
STEPS=$(python3 - "$SRC" "$GROUP" <<'PY'
import re, sys
t = open(sys.argv[1]).read().split("@Test fun " + sys.argv[2] + "(")[1].split("@Test fun ")[0]
print("\n".join(re.findall(r'step\("([^"]+)"\)', t)))
PY
)
[ -n "$PICS" ] && STEPS=$(echo "$STEPS" | grep -xF "$(echo "$PICS" | tr '+,' '\n\n')")
LOG=out/steps.txt; touch "$LOG"
# Android itself can crash on the way: the pictures leave the phone at once, what is missing gets another round
( while true; do adb wait-for-device; adb logcat -s WebsitePictures:I AndroidRuntime:E 2>/dev/null | grep --line-buffered -E "PIC|FATAL|Exception" >> "$LOG"; sleep 2; done ) & A1=$!
( while true; do sleep 10; for p in $(adb shell ls /sdcard/pics 2>/dev/null | tr -d '\r'); do case "$p" in *.png) [ -s "out/pics/$p" ] || { sleep 1; adb pull "/sdcard/pics/$p" "out/pics/$p" >/dev/null 2>&1; };; esac; done; done ) & A2=$!
for round in 1 2 3; do
  LEFT=$(for s in $STEPS; do grep -q "PICSTEP $s ok" "$LOG" || echo "$s"; done | paste -sd+)
  [ -z "$LEFT" ] && break
  echo "round $round: $LEFT"
  timeout 55m adb shell am instrument -w -e class "com.onpath.app.e2e.WebsitePicturesTool#$GROUP" -e pics_lang "$PLANG" -e pics "$LEFT" "$R" | tail -20
  sleep 12
  ready; adb shell cmd statusbar send-disable-flag notification-icons || true; adb emu geo fix 11.1094 46.6955 || true
  adb pull /sdcard/pics out/ || true
  adb shell am force-stop "${R%%.test/*}" || true
done
kill $A1 $A2 2>/dev/null
sort -u "$LOG" | cut -c1-900 | tail -120
adb shell cat /proc/meminfo | head -3
exit 0
