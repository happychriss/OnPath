#!/usr/bin/env bash
# Flow 3 of the full suite (Chriss 2026-12-11, docs/team/full-suite.md): „Der Tag, an dem alles schiefgeht, und der Abend
# danach“. Runs the steps of FlowBadDayE2ETest in groups and does between them what an instrumentation cannot survive:
#   killed-and-reboot  the app force-stopped mid-tour, opened again as a person does (Continue), then the phone restarted
#                      (SUITE_DEVICE=pixel + SUITE_REBOOT=1: adb reboot – only with the owner beside it, the PIN locks the
#                      app out after it; otherwise and on the emulator: a cold start – force-stop, no reboot)
#   update-cleanup     the older build (suite-config flow3.old_apk, or SUITE_OLD_APK): installed on a cleared app before the
#                      flow, its own data made (plan links with days → tours in My tours), then the current build over it
#                      (`install -r`); no such file → the step says `skip` with the reason
#   restore-new-phone  `pm clear` (a new phone) before its group; the tour to come back is read before that
# Called by tools/test/full-suite.sh with SUITE_ADB, SUITE_DIR, SUITE_STEPS (comma list, empty = all), SUITE_PKG,
# SUITE_DEVICE; writes $SUITE_DIR/steps.txt (the ONPATH_STEP lines: `flow3 <step> ok|fail | expected … | seen … | <pic>|skip`).
# A red step ends the flow (the later steps say skip). Always at the end: battery reset, airplane mode off, fake GPS removed.
set -uo pipefail
ROOT=$(cd "$(dirname "$0")/../.." && pwd)
read -ra A <<< "${SUITE_ADB:?SUITE_ADB missing (run through tools/test/full-suite.sh)}"
source "$(dirname "$0")/lib-watch.sh"
DIR=${SUITE_DIR:?}; PKG=${SUITE_PKG:-com.onpath.app.test}; DEVICE=${SUITE_DEVICE:-emulator}; WANT=${SUITE_STEPS:-}
CONFIG=${SUITE_CONFIG:-$ROOT/tools/test/suite-config.properties}
CLASS=com.onpath.app.e2e.suite.FlowBadDayE2ETest
RUNNER=$PKG.test/androidx.test.runner.AndroidJUnitRunner
STEPS=$DIR/steps.txt
mkdir -p "$DIR"; : > "$STEPS"
log() { printf '[%s] %s\n' "$(date +%H:%M:%S)" "$*"; }

CFG=()
while IFS='=' read -r k v; do
  [[ -z "$k" || "$k" == \#* ]] && continue
  k=$(echo "$k" | xargs)
  [[ "$k" == flow3.old_apk || "$k" == flow3.old_link_* ]] && continue # for this script only (a link's # and the path stay out of am)
  v=$(echo "$v" | sed -E 's/^[[:space:]]+|[[:space:]]+$//g'); CFG+=(-e "cfg_$k" "'${v//\'/\'\\\'\'}'") # quoted: adb shell joins the words again
done < "$CONFIG"
conf() { sed -n "s/^$1=//p" "$CONFIG" | head -1; }
OLD_APK=${SUITE_OLD_APK:-$(conf flow3.old_apk)}; OLD_APK=${OLD_APK/#\~/$HOME}
[ -n "$OLD_APK" ] && [ ! -f "$OLD_APK" ] && { log "older build $OLD_APK not there"; OLD_APK=""; }
# up to 0.18.19 the GitHub APK was com.onpath.app: another app beside „OnPath Test“, nothing the new build installs over
OLD_WHY="no older build (suite-config flow3.old_apk / SUITE_OLD_APK: file not there)"
if [ -n "$OLD_APK" ]; then
  aapt=$(ls "${ANDROID_HOME:-$HOME/Android/Sdk}"/build-tools/*/aapt2 2>/dev/null | tail -1)
  old_id=$([ -n "$aapt" ] && "$aapt" dump packagename "$OLD_APK" 2>/dev/null)
  [ "$old_id" = "$PKG" ] || { OLD_WHY="the older build $(basename "$OLD_APK") is ${old_id:-unreadable}, not $PKG – no update over it"; log "$OLD_WHY"; OLD_APK=""; }
fi

end_of_flow() {
  "${A[@]}" shell dumpsys battery reset >/dev/null 2>&1
  "${A[@]}" shell cmd connectivity airplane-mode disable >/dev/null 2>&1
  for p in gps network; do "${A[@]}" shell cmd location providers remove-test-provider $p >/dev/null 2>&1; done
  "${A[@]}" shell svc power stayon false >/dev/null 2>&1
}
trap end_of_flow EXIT

ALL=(new-data-while-planning offline-off-route killed-and-reboot resume gps-gone-bus-battery end-save evening bin-restore update-cleanup restore-new-phone)
wanted() { [ -z "$WANT" ] && return 0; [[ ",$WANT," == *",$1,"* ]]; }
# GPS gone + bus + battery only on request (Chriss 2026-12-11: „mit gps und reboot machen wir nur auf anforderung“ – ask
# him before a run): SUITE_GPS=1; SUITE_GPS=gone = only the lost GPS, no bus and no battery (Chriss 2026-12-27). Without it the step is a note row, end-save then expects no ride summary.
on_request() { [ "$1" = gps-gone-bus-battery ] && [ "${SUITE_GPS:-0}" != 1 ] && [ "${SUITE_GPS:-0}" != gone ]; }
RED=""
mark() { echo "flow3 $*" >> "$STEPS"; log "flow3 $*"; }
pic() { local p="/sdcard/e2e/FlowBadDayE2ETest-run-suite-flow3-$1.png"; "${A[@]}" shell screencap -p "$p" >/dev/null 2>&1; echo "$p"; }
# the step's line when it cannot run: skip after a red one
gate() { if [ -n "$RED" ]; then mark "$1 skip"; return 1; fi; return 0; }

# one instrumentation run with the wanted ones of [steps…]; their lines into steps.txt
group() { # name steps…
  local name=$1; shift
  local s run=() extra=()
  for s in "$@"; do wanted "$s" && ! on_request "$s" && run+=("$s"); done
  [ ${#run[@]} -eq 0 ] && return 0
  if [ -n "$RED" ]; then for s in "${run[@]}"; do mark "$s skip"; done; return 0; fi
  [ -n "${GROUP_ARGS:-}" ] && read -ra extra <<< "$GROUP_ARGS"
  local list; list=$(IFS=,; echo "${run[*]}")
  log "group $name: $list"
  "${A[@]}" logcat -c 2>/dev/null
  # a person walking carries the phone: on the emulator its accelerometer moves (the app asks it whether the phone lies
  # still – StillSense; a still phone shows nothing about a lost GPS). The Pixel on the desk lies still.
  local shake=""
  if [ "$DEVICE" = emulator ] && [ "${SUITE_STILL:-0}" != 1 ]; then
    "${A[@]}" emu sensor set proximity 5 >/dev/null 2>&1 # in the hand, not in a pocket (the app's pocket guard reads it)
    ( while :; do "${A[@]}" emu sensor set acceleration 1.8:9.6:0.6 >/dev/null 2>&1; sleep 0.25
                  "${A[@]}" emu sensor set acceleration -1.6:10.2:-0.4 >/dev/null 2>&1; sleep 0.25; done ) &
    shake=$!
  fi
  # the step lines read live: a long group overran the Pixel's log ring, a step that ran had „no line“ (run 20261211-150625)
  "${A[@]}" logcat -T 1 -v raw -s ONPATH_STEP:I > "$DIR/steps-$name.raw" 2>/dev/null &
  local live=$!
  instrument_watched "$DIR/instrument-$name.txt" -w -r -e class "$CLASS" -e step "$list" "${CFG[@]}" "${extra[@]}" "$RUNNER"
  [ -n "$shake" ] && { kill "$shake" 2>/dev/null; wait "$shake" 2>/dev/null; }
  kill "$live" 2>/dev/null; wait "$live" 2>/dev/null
  "${A[@]}" logcat -d > "$DIR/logcat-$name.txt" 2>/dev/null
  local got; got=$(cat "$DIR/steps-$name.raw" "$DIR/logcat-$name.txt" | grep -E "ONPATH_STEP.*: flow3 |^flow3 " | sed -E 's/^.*ONPATH_STEP[^:]*: //' | grep -E "^flow3 ")
  for s in "${run[@]}"; do
    local l; l=$(grep -E "^flow3 $s (ok|fail|skip)" <<< "$got" | head -1)
    if [ -z "$l" ]; then
      l="flow3 $s fail | expected the step to report | seen no line from the test (crash or instrumentation ended – $DIR/instrument-$name.txt) | $(pic "$s")"
    fi
    echo "$l" >> "$STEPS"; log "$l"
    [[ "$l" == "flow3 $s fail"* ]] && RED=$s
  done
  grep -E "^flow3 [^ ]+ took " <<< "$got" >> "$STEPS" # the steps' durations (bericht.md)
}

# a node of the screen (uiautomator dump) whose text is one of [texts…]: tap its middle; rc 1 = not shown
tap_text() {
  local xml t b
  xml=$("${A[@]}" exec-out uiautomator dump /dev/tty 2>/dev/null)
  for t in "$@"; do
    b=$(grep -oE "text=\"$t\"[^>]*bounds=\"\[[0-9]+,[0-9]+\]\[[0-9]+,[0-9]+\]\"" <<< "$xml" | grep -oE '\[[0-9]+,[0-9]+\]\[[0-9]+,[0-9]+\]' | head -1)
    if [ -n "$b" ]; then
      read -r x1 y1 x2 y2 <<< "$(tr '[],' '   ' <<< "$b")"
      "${A[@]}" shell input tap $(( (x1 + x2) / 2 )) $(( (y1 + y2) / 2 )); return 0
    fi
  done
  return 1
}
str() { grep -h "name=\"$1\"" "$ROOT"/strings/src/commonMain/composeResources/values{,-de}/*.xml | sed -E 's/.*>([^<]*)<.*/\1/'; }
# read whole, then grep: `… | grep -q` under pipefail can be false on a match (grep ends early, the writer gets SIGPIPE)
recording() { local d; d=$("${A[@]}" shell dumpsys activity services "$PKG" 2>/dev/null); grep -q "RecordingService" <<< "$d"; }
# a phone restart: measured 55 s on the Pixel (run 20261211-212507) – 2 min (× 2)
booted() { for _ in $(seq 1 60); do [ "$("${A[@]}" shell getprop sys.boot_completed 2>/dev/null | tr -d '\r')" = 1 ] && return 0; sleep 2; done; return 1; }

# --- before the flow: the older build (update-cleanup) on a cleared app, with data of its own, then the current over it
OLD_TOURS=0
if wanted update-cleanup && [ -n "$OLD_APK" ]; then
  log "older build $OLD_APK first"
  "${A[@]}" shell pm clear "$PKG" >/dev/null 2>&1
  if "${A[@]}" install -r -d -t "$OLD_APK" >/dev/null; then
    "${A[@]}" shell am start -n "$PKG/com.onpath.app.MainActivity" >/dev/null
    # the older build up and on top (was a fixed 15 s): its links go to the running app
    for _ in $(seq 1 15); do d=$("${A[@]}" shell dumpsys activity activities 2>/dev/null); grep -qE "(mResumedActivity|topResumedActivity).*$PKG" <<< "$d" && break; sleep 1; done
    for n in 1 2; do # as a person opens a link (a multi-day tour from the browser): saved in My tours at once
      link=$(conf "flow3.old_link_$n")
      "${A[@]}" shell "am start -a android.intent.action.VIEW -d '$link' -p $PKG" >/dev/null; sleep 8
      OLD_TOURS=$((OLD_TOURS + 1))
    done
    pic old-build-data >/dev/null
    "${A[@]}" shell am force-stop "$PKG"
    "${A[@]}" install -r -t "$ROOT/app/build/outputs/apk/debug/app-debug.apk" >/dev/null || { mark "update-cleanup fail | expected the new build installs over the older one | seen install -r failed | "; RED=update-cleanup; }
    log "older build: $OLD_TOURS tours from links, then the current build over it"
  else
    mark "update-cleanup fail | expected the older build $OLD_APK installs | seen install -d failed | "; RED=update-cleanup
  fi
fi

# --- the day: always on a fresh app (a lone step of it too – the runner keeps the data for single steps)
if { wanted new-data-while-planning || wanted offline-off-route; } && [ -z "$RED" ] && ! { wanted update-cleanup && [ -n "$OLD_APK" ]; }; then
  "${A[@]}" shell pm clear "$PKG" >/dev/null
fi
group day new-data-while-planning offline-off-route

if wanted killed-and-reboot && gate killed-and-reboot; then
  log "killed-and-reboot"
  "${A[@]}" shell am force-stop "$PKG"
  # gone (was a fixed 2 s), then opened again: the „Interrupted tour“ question looked for each second up to 15 s (was a
  # fixed 12 s), after Continue the recording up to 15 s (was a fixed 8 s)
  for _ in $(seq 1 15); do [ -z "$("${A[@]}" shell pidof "$PKG" 2>/dev/null | tr -d '\r')" ] && break; sleep 1; done
  "${A[@]}" shell am start -n "$PKG/com.onpath.app.MainActivity" >/dev/null
  asked=no
  mapfile -t cont < <(str routes_unfinished_continue)
  mapfile -t title < <(str routes_unfinished_title)
  for _ in $(seq 1 15); do
    ui=$("${A[@]}" exec-out uiautomator dump /dev/tty 2>/dev/null)
    grep -qE "text=\"($(IFS='|'; echo "${title[*]}"))\"" <<< "$ui" && { asked=yes; break; }
    sleep 1
  done
  if [ "$asked" = yes ]; then
    pic killed-question >/dev/null; tap_text "${cont[@]}"
    for _ in $(seq 1 15); do recording && break; sleep 1; done
  fi
  if recording; then
    p=$(pic killed-reopened)
    log "reopened after the kill (asked: $asked): recording"
    if [ "$DEVICE" = pixel ] && [ "${SUITE_REBOOT:-0}" != 1 ]; then
      # no restart without the owner beside the phone (Chriss 2026-12-11): after it the PIN locks the app out until he unlocks
      log "cold start (no SUITE_REBOOT=1: no phone restart)"; "${A[@]}" shell am force-stop "$PKG"; "${A[@]}" shell am kill "$PKG"
      mark "killed-and-reboot note | kein Neustart des Handys (nur mit SUITE_REBOOT=1, Chriss dabei), nur ein Kaltstart der App"
    elif [ "$DEVICE" = pixel ]; then
      log "phone restart"; "${A[@]}" reboot; "${A[@]}" wait-for-device; booted || { mark "killed-and-reboot fail | expected the phone restarts | seen no boot within 5 min | "; RED=killed-and-reboot; }
      "${A[@]}" shell input keyevent KEYCODE_WAKEUP
    else
      log "cold start (emulator: no reboot)"; "${A[@]}" shell am force-stop "$PKG"; "${A[@]}" shell am kill "$PKG"
    fi
    [ -z "$RED" ] && mark "killed-and-reboot ok"
  else
    p=$(pic killed-and-reboot)
    mark "killed-and-reboot fail | expected after the kill the app opened again goes on recording (Continue on „Interrupted tour“) | seen no recording service after opening again (question asked: $asked) | $p"
    RED=killed-and-reboot
  fi
fi

if on_request gps-gone-bus-battery && wanted gps-gone-bus-battery; then
  mark "gps-gone-bus-battery note | ausgelassen (nur auf Anforderung: SUITE_GPS=1, vorher Chriss fragen)"
  GROUP_ARGS="-e cfg_flow3.bus_ridden no" group evening resume gps-gone-bus-battery end-save evening bin-restore
elif [ "${SUITE_GPS:-0}" = gone ]; then
  # the Pixel lies still on the desk: the app then says nothing about a lost GPS (NoGpsShow); the emulator is shaken → it warns
  still=no; { [ "$DEVICE" = pixel ] || [ "${SUITE_STILL:-0}" = 1 ]; } && still=yes
  wanted gps-gone-bus-battery && mark "gps-gone-bus-battery note | nur GPS-Verlust, ohne Bus und Akku (SUITE_GPS=gone)"
  GROUP_ARGS="-e cfg_flow3.bus_ridden no -e cfg_flow3.gps_only yes -e cfg_flow3.phone_still $still" group evening resume gps-gone-bus-battery end-save evening bin-restore
else
  group evening resume gps-gone-bus-battery end-save evening bin-restore
fi

if wanted update-cleanup && gate update-cleanup; then
  if [ -z "$OLD_APK" ]; then mark "update-cleanup skip | $OLD_WHY"
  else GROUP_ARGS="-e cfg_flow3.old_tours $OLD_TOURS" group update update-cleanup; fi
fi

if wanted restore-new-phone && gate restore-new-phone; then
  uuid=$("${A[@]}" shell run-as "$PKG" cat files/suite-flow3.properties 2>/dev/null | tr -d '\r' | sed -n 's/^savedUuid=//p')
  log "new phone: pm clear (the tour $uuid must come back)"
  "${A[@]}" shell pm clear "$PKG" >/dev/null
  GROUP_ARGS="-e cfg_flow3.restore_uuids ${uuid:-none}" group newphone restore-new-phone
fi

[ -z "$RED" ]
