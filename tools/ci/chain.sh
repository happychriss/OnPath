#!/usr/bin/env bash
# „Die Kette“ (Chriss 2026-12-05 18:03; captain: stage 2, by hand first): unknown area → a trip planned on the phone → browser
# sync → changed in the browser → back on the phone → navigation → saved → listed in „Meine Touren“. One run of the whole chain
# against the TEST servers (map server maps-test, planner plan-test.onpath.earth) with the emulator and a headless Chromium:
#   phone steps   app/src/androidTest/.../e2e/ChainE2ETest.kt (donald; real taps), started per step with `-e step plan|pair|pull|ride`
#   planner steps web/app/test/chain-planner.mjs (link: a fresh pairing link; edit: the phone's trip opened, a stop put on
#                 its route by a click, saved)
#   the pairing   the planner's #pair= link opened on the phone (the stand-in for the camera scan) by the phone step `pair`
#                 (`-e link`), which taps „Verbinden“ – nothing is stored before that tap, a bare `am start` never pairs
# Marks the phone test writes (logcat tag ONPATH_CHAIN): `area=<z>-<x>-<y> ready wait_s=<s>` · `plan saved uuid=<uuid>` · `paired` ·
# `pulled points=<n> km=<km> changed=<yes|no>` · `ride done` · `listed done uuid=<uuid>` · `fail step=<plan|pull|ride> why=<text>`.
# The unknown area: a random zoom-10 cell the map server does not know yet (state „none“), from inland boxes far from the
# owner's trips; its neighbour to the east is the destination (a short route over 2–3 new areas ≈ 0.05–0.08 $ at 4 vCPU).
# Every doorman answer for those cells is written down (doorman.log, every 15 s while the chain runs).
#
# Usage: tools/ci/chain.sh [--dry-run]
#   CHAIN_TARGET=test (default) | production – production only with CHAIN_PRODUCTION_OK=chriss-said-so (Chriss' release in
#   the GitHub environment production): every new area there is real and stays; the planner and map URLs then come from
#   CHAIN_PLANNER_URL / CHAIN_MAPS_URL (no default – nothing points at production by accident).
#   The chain pairs a fresh browser profile, so it makes its own mailbox and never touches an existing one.
#   ANDROID_SERIAL: the emulator (emulator-*); unset, the one running emulator is taken – never a phone; none or several → stop.
#   Run it inside `tools/dev/device.sh emulator|emulator2 -- …` to keep the emulator for the whole chain; on its own it takes
#   the lock step by step. The app + test APK (-Ponpath.e2e=true) must be installed on it already.
#   CHAIN_APP_PKG / CHAIN_TEST_PKG: the app under test and its test package. Default for test „OnPath Test“
#   (com.onpath.app.test + com.onpath.app.test.test), for production the Play app (com.onpath.app + com.onpath.app.playtest).
#   CHAIN_OUT (default ~/onpath-cells-work/chain/<time>), CHAIN_SEED (the cell pick; default: random).
#   CHAIN_POINTS="lat lon lat2 lon2": a red run again at its own points (its chain.log names them) – no pick, no check that
#   the areas are unknown; the random unknown area stays the default (Chriss 12-05).
#   A red step leaves its evidence in OUT/red-<step>/ before the script ends: the screenshots + UI dumps (/sdcard/e2e), the
#   full logcat, problems.json and events.log (a later run or the emulator's end would lose them).
set -euo pipefail
REPO=$(cd "$(dirname "$0")/../.." && pwd)
DRY=0; [ "${1:-}" = --dry-run ] && DRY=1
TARGET=${CHAIN_TARGET:-test}
case "$TARGET" in
  test) APP=${CHAIN_APP_PKG:-com.onpath.app.test}; TESTPKG=${CHAIN_TEST_PKG:-$APP.test}
    PLANNER=${CHAIN_PLANNER_URL:-https://plan-test.onpath.earth/}; MAPS=${CHAIN_MAPS_URL:-https://maps-test.free-your-pictures.org} ;;
  production)
    [ "${CHAIN_PRODUCTION_OK:-}" = chriss-said-so ] || { echo "chain: production refused – it builds real areas that stay; needs CHAIN_PRODUCTION_OK=chriss-said-so (Chriss' release)" >&2; exit 3; }
    APP=${CHAIN_APP_PKG:-com.onpath.app}; TESTPKG=${CHAIN_TEST_PKG:-com.onpath.app.playtest}
    PLANNER=${CHAIN_PLANNER_URL:?"chain: production needs CHAIN_PLANNER_URL"}; MAPS=${CHAIN_MAPS_URL:?"chain: production needs CHAIN_MAPS_URL"} ;;
  *) echo "chain: CHAIN_TARGET must be test or production" >&2; exit 2 ;;
esac
OUT=${CHAIN_OUT:-$HOME/onpath-cells-work/chain/$(date +%Y%m%d-%H%M%S)}
mkdir -p "$OUT"
log() { printf '[%s] %s\n' "$(date +%H:%M:%S)" "$*" | tee -a "$OUT/chain.log"; }
PLANNER=${PLANNER%/}/ # the planner script adds its query to it
log "chain: target $TARGET · app $APP · planner $PLANNER · maps $MAPS · out $OUT"

# ---------------------------------------------------------------- the unknown area
# inland boxes (w s e n), far from the owner's trips: Castilla, eastern Poland, central Finland, inland Romania
pick() {
  python3 - "${CHAIN_SEED:-}" <<'PY'
import math, random, sys
seed = sys.argv[1]
r = random.Random(int(seed)) if seed else random.Random()
boxes = [(-4.8, 39.6, -2.2, 41.2), (22.2, 51.0, 23.6, 52.6), (25.0, 61.6, 28.5, 63.4), (23.5, 45.6, 25.5, 46.8)]
w, s, e, n = r.choice(boxes)
lat, lon = r.uniform(s, n), r.uniform(w, e)
def cell(la, lo):
    x = int((lo + 180) / 360 * 1024)
    y = int((1 - math.log(math.tan(math.radians(la)) + 1 / math.cos(math.radians(la))) / math.pi) / 2 * 1024)
    return x, y
x, y = cell(lat, lon)
lon2 = lon + 360 / 1024 * 1.2 # the next cell to the east (a short route over 2–3 areas)
x2, y2 = cell(lat, lon2)
print(f"{lat:.5f} {lon:.5f} {lat:.5f} {lon2:.5f} 10-{x}-{y} 10-{x2}-{y2}")
PY
}
status() { curl -s --max-time 20 "${PLANNER%/}/maps/v1/cells/status?ids=$1" -H 'x-onpath-browser: 00000000000000000000000000000c4a'; }
cells() { # cells LAT LON LAT2 LON2 → "10-x-y 10-x2-y2"
  python3 - "$@" <<'PY'
import math, sys
def cell(la, lo):
    x = int((lo + 180) / 360 * 1024)
    y = int((1 - math.log(math.tan(math.radians(la)) + 1 / math.cos(math.radians(la))) / math.pi) / 2 * 1024)
    return f"10-{x}-{y}"
a = [float(v) for v in sys.argv[1:5]]
print(cell(a[0], a[1]), cell(a[2], a[3]))
PY
}
if [ -n "${CHAIN_POINTS:-}" ]; then
  read -r LAT LON LAT2 LON2 <<< "$CHAIN_POINTS"
  [ -n "${LON2:-}" ] || { log "chain: CHAIN_POINTS needs four numbers: lat lon lat2 lon2"; exit 2; }
  read -r C1 C2 < <(cells "$LAT" "$LON" "$LAT2" "$LON2")
  echo "$(date +%H:%M:%S) fixed $C1 $C2 $(status "$C1,$C2")" >> "$OUT/doorman.log"
fi
for try in 1 2 3 4 5 6; do
  [ -n "${CHAIN_POINTS:-}" ] && break
  read -r LAT LON LAT2 LON2 C1 C2 < <(pick)
  ANSWER=$(status "$C1,$C2")
  echo "$(date +%H:%M:%S) pick $C1 $C2 $ANSWER" >> "$OUT/doorman.log"
  if echo "$ANSWER" | grep -q '"state":"none"' && ! echo "$ANSWER" | grep -q '"state":"ready"'; then break; fi
  [ -n "${CHAIN_SEED:-}" ] && CHAIN_SEED=$((CHAIN_SEED + 1))
  C1=""
done
[ -n "${C1:-}" ] || { log "chain: no unknown area found in 6 tries – see doorman.log"; exit 1; }
log "chain: $([ -n "${CHAIN_POINTS:-}" ] && echo "fixed points, area" || echo "unknown area") $C1 (start $LAT,$LON) → $C2 (destination $LAT2,$LON2)"
TITLE="Kette $(date +%m%d-%H%M)"

if [ "$DRY" = 1 ]; then log "chain: dry run – stop before the phone"; exit 0; fi

# the doorman's answers for the two cells while the chain runs
( while :; do echo "$(date +%H:%M:%S) $(status "$C1,$C2")" >> "$OUT/doorman.log"; sleep 15; done ) &
POLL=$!
trap 'kill $POLL 2>/dev/null || true' EXIT

# the emulator only (a phone on the same USB must never get these steps): ANDROID_SERIAL, else the one running emulator
if [ -z "${ANDROID_SERIAL:-}" ]; then
  EMUS=$(adb devices | awk '$1 ~ /^emulator-/ && $2 == "device" {print $1}')
  [ "$(printf '%s\n' "$EMUS" | grep -c .)" = 1 ] || { log "chain: set ANDROID_SERIAL – running emulators: ${EMUS:-none}"; exit 2; }
  export ANDROID_SERIAL=$EMUS
fi
case "$ANDROID_SERIAL" in emulator-*) ;; *) log "chain: ANDROID_SERIAL=$ANDROID_SERIAL is not an emulator – the chain runs on the emulator only"; exit 2 ;; esac
DEVICE=emulator; [ "$ANDROID_SERIAL" = emulator-5592 ] && DEVICE=emulator2
log "chain: device $ANDROID_SERIAL ($DEVICE)"
# inside `device.sh $DEVICE -- …` the lock is ours already
dev() { if [ "${ONPATH_DEVICE_HELD:-}" = "$DEVICE" ]; then "$@"; else "$REPO/tools/dev/device.sh" "$DEVICE" -- "$@"; fi; }
for p in "$APP" "$TESTPKG"; do
  dev adb shell pm path "$p" | grep -q '^package:' || { log "chain: $p is not installed on $ANDROID_SERIAL"; exit 2; }
done
evidence() { # evidence NAME: what the phone shows and wrote, saved before the script ends (best effort)
  local d="$OUT/red-$1"; mkdir -p "$d"
  dev adb pull /sdcard/e2e/ "$d/" > /dev/null 2>&1 || true
  dev adb logcat -d -v time > "$d/logcat.txt" 2>&1 || true
  dev adb shell "run-as $APP cat files/problems.json" > "$d/problems.json" 2>/dev/null || true
  local f; for f in $(dev adb shell "run-as $APP find files -name 'events*.log'" 2>/dev/null | tr -d '\r'); do
    dev adb shell "run-as $APP cat $f" > "$d/$(basename "$f")" 2>/dev/null || true
  done
  log "chain: evidence of step $1 in $d ($(find "$d" -type f | wc -l) files)"
}
mark() { grep -o "ONPATH_CHAIN[^:]*: .*" "$OUT/logcat.txt" | sed 's/^[^:]*: //' | grep -m1 "$1" || true; }
step() { # step NAME … extra instrumentation args: run the phone's step, collect its marks, stop on fail
  local name=$1; shift
  local t0; t0=$(date +%s)
  dev adb logcat -c
  dev adb shell "rm -rf /sdcard/e2e/*" || true # this step's pictures only
  # adb shell hands one joined line to the phone's shell: the title (it has a space) quoted for it, or am prints its help
  dev adb shell am instrument -w -e class com.onpath.app.e2e.ChainE2ETest -e step "$name" -e title "'$TITLE'" "$@" \
    "$TESTPKG/androidx.test.runner.AndroidJUnitRunner" > "$OUT/step-$name.txt" 2>&1 || true
  dev adb logcat -d -s ONPATH_CHAIN:I >> "$OUT/logcat.txt"
  local f; f=$(mark "fail step=$name")
  [ -z "$f" ] || { log "chain: RED in step $name – $f (after $(( $(date +%s) - t0 )) s)"; evidence "$name"; exit 1; }
  # a crash (the app's process gone) writes no fail mark: only the runner's OK counts as passed
  grep -q '^OK (1 test)' "$OUT/step-$name.txt" || { log "chain: RED in step $name – no 'OK (1 test)': $(grep -m3 -E 'FAILURES|Process crashed|INSTRUMENTATION_(RESULT|CODE)|shortMsg' "$OUT/step-$name.txt" | tr '\n' ' ')"; evidence "$name"; exit 1; }
  log "chain: step $name done in $(( $(date +%s) - t0 )) s"
}

# 1 · the trip on the phone, in the unknown area (its map is built first: wait_s says how long)
step plan -e lat "$LAT" -e lon "$LON" -e lat2 "$LAT2" -e lon2 "$LON2" -e cell "$C1"
log "chain: $(mark 'area=') · $(mark 'plan saved')"

# 2 · the browser: a pairing link, opened on the phone (the camera scan's stand-in), then the change
LINK=$(node "$REPO/web/app/test/chain-planner.mjs" link --url "$PLANNER" --profile "$OUT/browser" | sed -n 's/^pair-link=//p')
[ -n "$LINK" ] || { log "chain: RED – the planner gave no pairing link"; exit 1; }
step pair -e link "$LINK"
if ! node "$REPO/web/app/test/chain-planner.mjs" edit --url "$PLANNER" --profile "$OUT/browser" --title "$TITLE" --shots "$OUT" > "$OUT/planner-edit.txt" 2>&1; then
  log "chain: RED in the planner's edit – $(grep -m1 '^fail' "$OUT/planner-edit.txt" || tail -1 "$OUT/planner-edit.txt")"; exit 1
fi
log "chain: $(grep -m1 '^edited' "$OUT/planner-edit.txt")"

# 3 · back on the phone: pulled, one point more, „Geändert“ on its row
step pull
log "chain: $(mark 'pulled')"
case "$(mark 'pulled')" in *changed=yes*) ;; *) log "chain: RED – the phone did not show the browser's change"; exit 1 ;; esac

# 4 · navigation, end, save, listed in „Meine Touren“
step ride
log "chain: $(mark 'ride done') · $(mark 'listed done')"
[ -n "$(mark 'listed done')" ] || { log "chain: RED – not listed in Meine Touren"; exit 1; }
log "chain: GREEN · areas asked: $C1 $C2 (≈ 0.025 \$ each at 4 vCPU) · details in $OUT"
