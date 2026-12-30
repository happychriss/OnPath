#!/usr/bin/env bash
# HELPER, never merge: flow 3's update-cleanup step alone, the update over 0.18.25 included, on GitHub's emulator
set -uo pipefail
adb root >/dev/null; sleep 3; adb wait-for-device
adb shell "setprop persist.sys.locale de-DE; setprop ctl.restart zygote"; sleep 15
for _ in $(seq 60); do [ "$(adb shell getprop sys.boot_completed | tr -d '\r')" = 1 ] && adb shell pm path android >/dev/null 2>&1 && break; sleep 2; done
sleep 10; adb shell getprop persist.sys.locale
curl -fsSL -o /tmp/old.apk https://github.com/happychriss/OnPath/releases/download/v0.18.25/onpath-0.18.25.apk
adb push rd5/E10_N45.rd5 /data/local/tmp/ 2>/dev/null || true
adb install -r -t app/build/outputs/apk/debug/app-debug.apk
adb install -r -t "$(ls app/build/outputs/apk/androidTest/debug/*.apk | head -1)"
export SUITE_ADB="adb -s emulator-5554" SUITE_DIR=$PWD/e2e-out/flow3 SUITE_STEPS=update-cleanup SUITE_DEVICE=emulator SUITE_OLD_APK=/tmp/old.apk
bash tools/test/flow3.sh; echo "== steps"; cat "$SUITE_DIR/steps.txt"; echo "== update"; cat "$SUITE_DIR/update-check.txt"; echo "== instrument"; tail -40 "$SUITE_DIR"/instrument-*.txt
adb pull /sdcard/e2e e2e-out/ >/dev/null 2>&1
p=$(ls e2e-out/e2e/*cleanup*.png 2>/dev/null | head -1); [ -n "$p" ] || p=$(ls "$SUITE_DIR"/update/*.png 2>/dev/null | tail -1)
[ -n "$p" ] && { echo "picture $p"; base64 -w 4000 "$p" | awk '{print "IMG|cleanup|" NR "|" $0}'; }
grep -q "^flow3 update-cleanup ok" "$SUITE_DIR/steps.txt"
