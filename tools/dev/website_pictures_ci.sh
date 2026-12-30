#!/usr/bin/env bash
# HELPER, never merge: one group of WebsitePicturesTool on the runner's emulator ($GROUP, $PLANG, $PICS).
set -uo pipefail
adb root || true; adb wait-for-device; sleep 3
adb shell settings put global auto_time 0; adb shell settings put global auto_time_zone 0
adb shell settings put system time_12_24 24
adb shell setprop persist.sys.timezone Europe/Berlin
# the pictures on the way show the real clock: a morning
adb shell "date $(date +%m%d)0905$(date +%Y).00" || true
adb shell wm size; adb shell date
adb install -r -t app/build/outputs/apk/debug/app-debug.apk
adb install -r -t app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
adb logcat -G 16M; adb logcat -c || true
R=$(adb shell pm list instrumentation | tr -d '\r' | grep com.onpath.app | head -1 | sed 's/^instrumentation://; s/ .*//')
echo "runner $R"
A=(-e class "com.onpath.app.e2e.WebsitePicturesTool#$GROUP" -e pics_lang "$PLANG"); [ -n "$PICS" ] && A+=(-e pics "$PICS")
timeout 110m adb shell am instrument -w "${A[@]}" "$R" | tail -40
mkdir -p out; adb pull /sdcard/pics out/ || true
adb logcat -d -s WebsitePictures:I AndroidRuntime:E | grep -E "PIC|FATAL|Exception" | cut -c1-900 | tail -90
