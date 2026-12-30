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
D=$PWD/e2e-out/flow3; mkdir -p "$D"
# the older build with two trips and maps (its walk records one point only on this emulator: the comparison stops there), then the update by hand
for try in 1 2 3; do
  python3 tools/test/update_check.py --serial emulator-5554 --old /tmp/old.apk --new app/build/outputs/apk/debug/app-debug.apk --out "$D/update" 2>&1 | tee "$D/update-check.txt"
  grep -qE "before: .*Flow3-old-2.*, [1-9][0-9]* map areas" "$D/update-check.txt" && break
done
adb install -r -t app/build/outputs/apk/debug/app-debug.apk
adb shell dumpsys package com.onpath.app.test | grep -m1 versionName
adb logcat -c
CFG=(); while IFS='=' read -r k v; do [[ "$k" == flow3.* && "$k" != flow3.old_* ]] && CFG+=(-e "cfg_$k" "$v"); done < tools/test/suite-config.properties
timeout 400 adb shell am instrument -w -r -e class com.onpath.app.e2e.suite.FlowBadDayE2ETest -e step update-cleanup -e cfg_flow3.old_tours 2 -e cfg_flow3.old_titles Flow3-old-1,Flow3-old-2 "${CFG[@]}" com.onpath.app.test.test/androidx.test.runner.AndroidJUnitRunner | tail -30
echo "== steps"; adb logcat -d -v raw -s ONPATH_STEP:I ONPATH_STEP:E | tee "$D/steps.txt" | cut -c1-600
adb pull /sdcard/e2e e2e-out/ >/dev/null 2>&1; ls e2e-out/e2e
p=$(ls e2e-out/e2e/*cleanup*.png 2>/dev/null | head -1); [ -n "$p" ] || p=$(ls "$D"/update/*.png 2>/dev/null | tail -1)
[ -n "$p" ] && { echo "picture $p"; base64 -w 4000 "$p" | awk '{print "IMG|cleanup|" NR "|" $0}'; }
grep -q "^flow3 update-cleanup ok" "$D/steps.txt"
