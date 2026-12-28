#!/usr/bin/env bash
# The full test suite before a release (Chriss 2026-12-11; docs/team/full-suite.md): four flows a person goes through, plus
# the release walk – as real as possible: the phone parts on the Pixel 7 (a pure test phone) or the emulator, maps from
# the TEST map server, the browser parts in the real Chrome against the TEST planner. Fake GPS only for walking.
# Starts ONLY on command (Chriss' word „voller Test“) – never from CI, a hook or a timer. Fully automatic: no input.
# It judges green / red per step and changes nothing (no retry, no loosening). A red step ends its flow; the others run.
#
# Usage: tools/test/full-suite.sh [--device emulator|pixel] [--only flow1[:step],…] [--no-build] [--list]
#   --device   emulator (default; tools/dev/emu_app.sh; the second one: under `device.sh emulator2 --`) or pixel (serial in
#              ~/.config/onpath/device-pixel.txt; Chriss 2026-12-11: the suite may clear the app's data there)
#   --only     flows or single steps, e.g. `flow1` or `flow2:pair` – a single step is for looking at a red one again
#   --no-build the APKs already in app/build/outputs
# Config: tools/test/suite-config.properties (places, areas, times) → `-e cfg_<key> <value>`.
# Flows 2 and 4 run their browser part too (tools/test/suite/ablauf*-browser.mjs, same folder as --out; SUITE_NO_BROWSER=1
# leaves it out): not there or not runnable → a skip row with the reason, the phone steps seed their own tour.
# SUITE_GPS=gone: flow 3's lost GPS alone (≈ 7 min; on the Pixel lying still the app must say nothing, on the
# emulator it warns; SUITE_STILL=1: the emulator lies still too).
# SUITE_GPS=1: flow 3's GPS gone + bus + battery step runs (≈ 30 min) – only on request, ask the owner first; without
# it a note row „ausgelassen“ (Chriss 2026-12-11).
# SUITE_REBOOT=1: flow 3 restarts the Pixel – only with the owner beside the phone, after it the PIN locks the app out
# until he unlocks (Chriss 2026-12-11). Without it: a cold start of the app instead, and a note row.
# Output: ~/onpath-cells-work/full-suite/<yyyymmdd-hhmmss>/: bericht.md (one row per step; on red one sentence expected /
# seen + the picture's path), <flow>/ (instrument.txt, steps.txt, logcat.txt, pictures). Logs never go into bericht.md.
# Exit 0 all green, 1 something red, 2 usage / device, 3 build / install.
set -uo pipefail
ROOT=$(cd "$(dirname "$0")/../.." && pwd)
WORK=${WORK:-$HOME/onpath-cells-work}
CONFIG=${SUITE_CONFIG:-$ROOT/tools/test/suite-config.properties}
DEVICE=emulator; ONLY=""; BUILD=1; LIST=0
while [ $# -gt 0 ]; do
  case "$1" in
    --device) DEVICE=$2; shift 2 ;;
    --only) ONLY=$2; shift 2 ;;
    --no-build) BUILD=0; shift ;;
    --list) LIST=1; shift ;;
    -h|--help) sed -n 2,17p "$0"; exit 0 ;;
    *) echo "full-suite: unknown argument $1" >&2; exit 2 ;;
  esac
done

# flow | kind | target | the person's story
#   steps: a SuiteFlow class (com.onpath.app.e2e.suite.*) – one logcat line per step (tag ONPATH_STEP)
#   script: tools/test/<script> – parts the instrumentation does not survive (kill, reboot, the browser); writes the same lines
#   tests: a plain androidTest class – one row per test method
FLOWS=(
  "flow1|steps|suite.FlowNewPhoneE2ETest|Neues Handy, ich will einfach los"
  "flow3|script|flow3.sh|Der Tag, an dem alles schiefgeht, und der Abend danach"
  "flow2|script|flow2.sh|Am Laptop vorbereitet, mit dem Handy unterwegs"
  "flow4|script|flow4.sh|Zu Fuß von München nach Venedig"
  "rundgang|tests|ReleaseRundgang|Release-Rundgang"
)
if [ "$LIST" = 1 ]; then printf '%s\n' "${FLOWS[@]}" | awk -F'|' '{printf "%-9s %s\n", $1, $4}'; exit 0; fi

STAMP=$(date +%Y%m%d-%H%M%S) # seconds: two runs in one minute (single steps) keep their own folders
OUT=$WORK/full-suite/$STAMP
mkdir -p "$OUT"
REPORT=$OUT/bericht.md
log() { printf '[%s] %s\n' "$(date +%H:%M:%S)" "$*" | tee -a "$OUT/suite.log"; }

# the debug build „OnPath Test“ (as tools/dev/emu_app.sh); the Play app has no test APK and is never touched
PKG=${ONPATH_PKG:-com.onpath.app.test}
source "$ROOT/tools/test/lib-watch.sh"
case "$DEVICE" in
  emulator) source "$ROOT/tools/dev/emu_app.sh"; emu_lock; emu_up ;;
  pixel)
    SERIAL=$(grep -v "^[[:space:]]*#" "$HOME/.config/onpath/device-pixel.txt" 2>/dev/null | grep -m1 . | tr -d "[:space:]") # the file has a comment line (device.sh: conf)
    [ -n "$SERIAL" ] || { echo "full-suite: no Pixel serial in ~/.config/onpath/device-pixel.txt" >&2; exit 2; }
    export ADB_LIBUSB=1
    A=(adb -s "$SERIAL")
    [ "$("${A[@]}" get-state 2>/dev/null)" = device ] || { echo "full-suite: Pixel $SERIAL not online (USB debugging allowed?)" >&2; exit 2; }
    # the Pixel's log ring is 256 KiB: a 5-minute group overran it, its first step's ONPATH_STEP line and the app's traces
    # were gone (run 20261211-150625: „no line from the test“ for a step that ran) – 16 MiB keeps a whole group
    "${A[@]}" logcat -G 16M >/dev/null 2>&1
    # media volume 0 (as the test Pixel 7 was, 2026-12-11): the app vibrates every turn by its rule (VoiceReady MUTED) and
    # flow3's spoken street names stay empty. The voice steps check the voice: a fixed 5 of 25 for the run, the phone's own
    # volume back at the end (captain 2026-12-11). („Volume 0 → vibration“ is a rule of its own: VoiceReadyTest.)
    # cmd audio, not media_session --set: that left a muted stream at 0.
    VOL0=$("${A[@]}" shell cmd audio get-stream-volume 3 2>/dev/null | sed -n 's/.*-> *\([0-9]*\).*/\1/p' | tr -d '\r')
    "${A[@]}" shell cmd audio set-volume 3 5 >/dev/null 2>&1
    # portrait for the run (run 20261211-222011: the Pixel lay sideways, map 2400x1080, flow1 red): auto-rotate off, rotation 0;
    # the phone's own auto-rotate back at the end, like the volume (captain 2026-12-11)
    ROT0=$("${A[@]}" shell settings get system accelerometer_rotation 2>/dev/null | tr -d '\r')
    "${A[@]}" shell settings put system accelerometer_rotation 0 >/dev/null 2>&1
    "${A[@]}" shell settings put system user_rotation 0 >/dev/null 2>&1
    # the screen stays awake for the whole run without touching the PIN lock (Chriss 2026-12-11: the lock kept coming on –
    # a test's end turns stayon off): a 30-min screen timeout, the phone's own value back at the end
    TMO0=$("${A[@]}" shell settings get system screen_off_timeout 2>/dev/null | tr -d '\r')
    "${A[@]}" shell settings put system screen_off_timeout 1800000 >/dev/null 2>&1
    # silent for people nearby (Chriss 2026-12-27: voice and vibration irritate while the suite runs): the voice engine and
    # the app may not play sound (Android mutes the track; the volume stays 5, so the app still speaks by its rule and
    # traces „Said: …“, which the steps read) and the phone's vibration switch is off (the app's vibration traces stay).
    # A run that was cut off leaves both set: vibration off together with the muted engine is that, not the phone's own value.
    VIB0=$("${A[@]}" shell settings get system vibrate_on 2>/dev/null | tr -d '\r')
    TTS=$("${A[@]}" shell settings get secure tts_default_synth 2>/dev/null | tr -d '\r'); case "$TTS" in ""|null) TTS=com.google.android.tts ;; esac
    ops=$("${A[@]}" shell cmd appops get "$TTS" PLAY_AUDIO 2>/dev/null); [[ "$ops" == *"PLAY_AUDIO: deny"* ]] && VIB0=null
    "${A[@]}" shell settings put system vibrate_on 0 >/dev/null 2>&1
    for p in "$TTS" "$PKG"; do "${A[@]}" shell cmd appops set "$p" PLAY_AUDIO deny >/dev/null 2>&1; done
    trap 'for p in "$TTS" "$PKG"; do "${A[@]}" shell cmd appops set "$p" PLAY_AUDIO default >/dev/null 2>&1; done
          case "${VIB0:-null}" in 0|1) "${A[@]}" shell settings put system vibrate_on "$VIB0" >/dev/null 2>&1 ;; *) "${A[@]}" shell settings delete system vibrate_on >/dev/null 2>&1 ;; esac
          [ -n "${VOL0:-}" ] && "${A[@]}" shell cmd audio set-volume 3 "$VOL0" >/dev/null 2>&1
          case "${ROT0:-}" in 0|1) "${A[@]}" shell settings put system accelerometer_rotation "$ROT0" >/dev/null 2>&1 ;; esac
          [[ "${TMO0:-}" =~ ^[0-9]+$ ]] && "${A[@]}" shell settings put system screen_off_timeout "$TMO0" >/dev/null 2>&1' EXIT
    # a PIN / fingerprint lock: Android's permission dialog (flow1) wants it unlocked, a test cannot (run 20261211-150625)
    "${A[@]}" shell input keyevent KEYCODE_WAKEUP >/dev/null 2>&1
    LOCKED=""
    # read whole, then grep: `dumpsys … | grep -q` under pipefail is false (grep ends early, dumpsys gets SIGPIPE)
    kg=$("${A[@]}" shell dumpsys window 2>/dev/null); cred=$("${A[@]}" shell locksettings verify 2>&1)
    if grep -q "isKeyguardShowing=true" <<< "$kg" && grep -q "has a lock credential" <<< "$cred"; then
      LOCKED="gesperrt (PIN/Fingerabdruck) – flow1, flow3 (Planen) und Rundgang 4, 6, 7 brauchen ein entsperrtes Handy: vor dem Lauf entsperren"
      echo "full-suite: the Pixel is locked with a PIN – flow1, flow3's Planen and Rundgang 4/6/7 will be red; unlock it before the run" >&2
    fi
    ;;
  *) echo "full-suite: --device emulator|pixel" >&2; exit 2 ;;
esac
export SUITE_ADB="${A[*]}" SUITE_OUT=$OUT SUITE_PKG=$PKG SUITE_DEVICE=$DEVICE
RUNNER=$PKG.test/androidx.test.runner.AndroidJUnitRunner
# suite-config → instrumentation arguments (a value in single quotes: adb shell joins the words again – „Suite Ablauf 2“)
CFG_ARGS=()
while IFS='=' read -r k v; do
  [[ -z "$k" || "$k" == \#* ]] && continue
  v=$(echo "$v" | sed -E 's/^[[:space:]]+|[[:space:]]+$//g')
  CFG_ARGS+=(-e "cfg_$(echo "$k" | xargs)" "'${v//\'/\'\\\'\'}'")
done < "$CONFIG"
# the Pixel 7 is a pure test phone (Chriss 2026-12-11: „Du kannst machen, was du willst“): the newcomer steps may wipe its data
[ "$DEVICE" = pixel ] && CFG_ARGS+=(-e suite_wipe 1)
export SUITE_CFG_ARGS="${CFG_ARGS[*]}"

{
  echo "# Volle Testsuite $STAMP"
  echo
  echo "Gerät: $DEVICE${SERIAL:+ ($SERIAL)}${LOCKED:+ · Sperre: $LOCKED} · Stand: $(git -C "$ROOT" rev-parse --short HEAD) · Karten: TESTserver"
  echo
  echo "| Ablauf | Schritt | Ergebnis | Dauer | Bei Rot |"
  echo "|---|---|---|---|---|"
} > "$REPORT"

if [ "$BUILD" = 1 ]; then
  log "build (Gradle slot)"
  (cd "$ROOT" && tools/dev/gradle_slot.sh -- nice -n 19 ./gradlew --max-workers=2 -Ponpath.e2e=true -q assembleDebug assembleDebugAndroidTest) \
    > "$OUT/build.log" 2>&1 || { log "build failed – $OUT/build.log"; exit 3; }
fi
# single steps (--only flowN:step) look at the app as the earlier steps left it: no pm clear then
KEEP=0; [[ "$ONLY" == *:* ]] && KEEP=1
if [ "$DEVICE" = emulator ]; then
  KEEP_DATA=$KEEP emu_boot_install
else
  "${A[@]}" install -r -t "$ROOT/app/build/outputs/apk/debug/app-debug.apk" >/dev/null || { log "app APK not installed"; exit 3; }
  "${A[@]}" install -r -t "$ROOT/app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk" >/dev/null || { log "test APK not installed"; exit 3; }
  # (flow 4 with the browser on HP: paired during flow 2 – its trip arrives on that pairing, so no pm clear before it)
  [ "$KEEP" = 1 ] || { [ -n "${SUITE_REMOTE_BROWSER:-}" ] && [ "${flow:-}" = flow4 ]; } || "${A[@]}" shell pm clear "$PKG" >/dev/null
fi

# the steps asked for of [flow]: "" = all, else a comma list (from --only flow:step); returns 1 when the flow is not wanted
steps_for() {
  [ -z "$ONLY" ] && { echo ""; return 0; }
  local f=$1 want="" hit=1 item
  IFS=',' read -ra items <<< "$ONLY"
  for item in "${items[@]}"; do
    case "$item" in
      "$f") hit=0 ;;
      "$f":*) hit=0; want="${want:+$want,}${item#*:}" ;;
    esac
  done
  echo "$want"; return $hit
}

# one androidTest class; [steps] = -e step …
instrument() { # dir class steps
  local args=(-e class "com.onpath.app.e2e.$2" "${CFG_ARGS[@]}")
  [ -n "$3" ] && args+=(-e step "$3")
  instrument_watched "$1/instrument.txt" -w -r "${args[@]}" "$RUNNER"
}

# after a red flow: a tour it left open is ended and saved (EndOpenTour), so that nothing records on and the next flow or a
# single step does not meet „Unterbrochene Tour“ (captain 2026-12-12); a note row when there was one
end_open_tour() { # flow dir
  local f=$2/instrument-end-open-tour.txt what
  instrument_watched "$f" -w -r -e class com.onpath.app.e2e.suite.EndOpenTour "$RUNNER"
  what=$(sed -n 's/^INSTRUMENTATION_STATUS: openTour=//p' "$f" | tr -d '\r' | head -1)
  if ! grep -q "^OK (1 test)" "$f"; then
    log "$1: the tour left open could not be ended – $f"
    echo "| $1 | – | Hinweis | | Aufräumen nach Rot ging nicht, eine Tour kann noch offen sein (siehe $f) |" >> "$REPORT"
  elif [ -n "$what" ]; then
    log "$1: the tour left open ended and saved: $what"
    echo "| $1 | – | Hinweis | | nach Rot die offene Tour beendet und gespeichert: ${what//|//} |" >> "$REPORT"
  fi
}

# report rows from the ONPATH_STEP lines in [dir]/steps.txt
rows_from_steps() { # flow dir
  local f=$1 d=$2 line name res rest exp seen pic took
  [ -s "$d/steps.txt" ] || { echo "| $f | – | ROT | | kein Schritt hat sich gemeldet (Start? siehe $d/instrument.txt) |" >> "$REPORT"; return 1; }
  local rc=0
  while IFS= read -r line; do
    name=$(awk '{print $2}' <<< "$line"); res=$(awk '{print $3}' <<< "$line")
    # `<flow> <step> took <n> s` (SuiteFlow): the step's duration
    took=$(grep -m1 -E "^$f $name took " "$d/steps.txt" | awk '{print $4" "$5}')
    case "$res" in
      ok) echo "| $f | $name | grün | $took | |" >> "$REPORT" ;;
      note) echo "| $f | $name | Hinweis | | ${line#*| } |" >> "$REPORT" ;;
      skip) if [[ "$line" == *"| "* ]]; then echo "| $f | $name | – (nicht gelaufen) | | ${line#*| } |" >> "$REPORT"
            else echo "| $f | $name | – (nach Rot nicht gelaufen) | | |" >> "$REPORT"; fi ;;
      fail)
        rc=1
        # `<flow> <step> fail | expected … | seen … | <picture>` – „seen“ may hold „ | “ itself: the picture is the last field
        rest=${line#*| }
        pic=${rest##* | }
        rest=${rest% | *}
        exp=${rest%% | seen *}; exp=${exp#expected }
        seen=${rest#* | seen }; seen=$(cut -c1-200 <<< "$seen")
        [[ "$pic" == /sdcard/* ]] && pic=$d/e2e/$(basename "$pic")
        echo "| $f | $name | ROT | $took | Erwartet: $exp. Gesehen: ${seen//|//}. Bild: $pic |" >> "$REPORT" ;;
    esac
  done < "$d/steps.txt"
  return $rc
}

RED=0; DUR=()
for row in "${FLOWS[@]}"; do
  IFS='|' read -r flow kind target story <<< "$row"
  want=$(steps_for "$flow") || continue
  dir=$OUT/$flow; mkdir -p "$dir"
  log "$flow – $story${want:+ (steps $want)}"
  # every flow starts from a fresh app: a red flow must not leave a running tour for the next one (first Pixel run 2026-12-11)
  # (flow 4 with the browser on HP: paired during flow 2 – its trip arrives on that pairing, so no pm clear before it)
  [ "$KEEP" = 1 ] || { [ -n "${SUITE_REMOTE_BROWSER:-}" ] && [ "${flow:-}" = flow4 ]; } || "${A[@]}" shell pm clear "$PKG" >/dev/null
  # the screen stays on while plugged in for the whole flow (a test's end turns it back to the phone's timeout; a real phone
  # then locks between two flows)
  [ "$DEVICE" = pixel ] && { "${A[@]}" shell svc power stayon usb >/dev/null 2>&1; "${A[@]}" shell input keyevent KEYCODE_WAKEUP >/dev/null 2>&1; }
  "${A[@]}" shell rm -rf /sdcard/e2e; "${A[@]}" shell mkdir -p /sdcard/e2e
  t0=$(date +%s)
  "${A[@]}" logcat -c 2>/dev/null
  case "$kind" in
    steps)
      # the step lines read live (a long flow overruns the phone's log ring – run 20261211-150625)
      "${A[@]}" logcat -T 1 -v raw -s ONPATH_STEP:I > "$dir/steps.raw" 2>/dev/null &
      st_pid=$!
      instrument "$dir" "$target" "$want"
      kill "$st_pid" 2>/dev/null; wait "$st_pid" 2>/dev/null
      grep -E "^$flow " "$dir/steps.raw" > "$dir/steps.txt"
      rows_from_steps "$flow" "$dir" || RED=1 ;;
    script)
      if [ -x "$ROOT/tools/test/$target" ]; then
        SUITE_DIR=$dir SUITE_STEPS=$want "$ROOT/tools/test/$target" > "$dir/script.log" 2>&1
        rows_from_steps "$flow" "$dir" || RED=1
      else
        echo "| $flow | – | noch nicht gebaut | | |" >> "$REPORT"
      fi ;;
    tests)
      # the test methods' start / end lines, read live (a long class overruns even a large log ring): their durations
      "${A[@]}" logcat -T 1 -v time -s TestRunner:I > "$dir/testrunner.txt" 2>/dev/null &
      tr_pid=$!
      instrument "$dir" "$target" ""
      kill "$tr_pid" 2>/dev/null; wait "$tr_pid" 2>/dev/null
      python3 - "$dir/instrument.txt" "$flow" "$dir" "$dir/testrunner.txt" >> "$REPORT" <<'PY' || RED=1
import re, sys, datetime
lines = open(sys.argv[1], errors="replace").read().splitlines()
flow, d = sys.argv[2], sys.argv[3]
# AndroidJUnitRunner logs `TestRunner: started: <method>(<class>)` / `finished: …` – their logcat times give each duration
began, took = {}, {}
try:
    for l in open(sys.argv[4], errors="replace"):
        m = re.match(r"\d\d-\d\d (\d\d:\d\d:\d\d\.\d+).*TestRunner[^:]*: (started|finished): (\w+)\(", l)
        if not m: continue
        t = datetime.datetime.strptime(m.group(1), "%H:%M:%S.%f")
        if m.group(2) == "started": began[m.group(3)] = t
        elif m.group(3) in began: took[m.group(3)] = f"{round((t - began[m.group(3)]).total_seconds() % 86400)} s"
except OSError:
    pass  # expected: no logcat – the rows go without a duration
cur, rows, red = {}, [], 0
for l in lines:
    m = re.match(r"INSTRUMENTATION_STATUS: (\w+)=(.*)", l)
    if m: cur[m.group(1)] = m.group(2); continue
    m = re.match(r"INSTRUMENTATION_STATUS_CODE: (-?\d+)", l)
    if m and int(m.group(1)) != 1 and "test" in cur:
        code = int(m.group(1))
        dur = took.get(cur['test'], "")
        if code == 0: rows.append(f"| {flow} | {cur['test']} | grün | {dur} | |")
        elif code in (-3, -4): rows.append(f"| {flow} | {cur['test']} | übersprungen (zählt nicht als grün) | {dur} | |"); red = 1
        else:
            why = (cur.get("stack", "").split("\n")[0])[:200].replace("|", "/")
            rows.append(f"| {flow} | {cur['test']} | ROT | {dur} | {why} – Bilder: {d}/e2e |"); red = 1
        cur = {}
if not rows: rows.append(f"| {flow} | – | ROT | | nichts gelaufen (siehe {d}/instrument.txt) |"); red = 1
print("\n".join(rows)); sys.exit(red)
PY
      ;;
  esac
  "${A[@]}" logcat -d > "$dir/logcat.txt" 2>/dev/null
  # (after the flow's logcat and pictures: starting it ends the app)
  grep -q "ROT" <(grep "^| $flow " "$REPORT") && end_open_tour "$flow" "$dir"
  DUR+=("| $flow | $(( ($(date +%s) - t0) / 60 )) min $(( ($(date +%s) - t0) % 60 )) s |")
  grep -q "ROT\|übersprungen" <(grep "^| $flow " "$REPORT") && "${A[@]}" pull /sdcard/e2e "$dir/" >/dev/null 2>&1
done

{ echo; echo "| Ablauf | Dauer |"; echo "|---|---|"; printf '%s\n' "${DUR[@]}"; } >> "$REPORT"
echo >> "$REPORT"
[ "$RED" = 0 ] && echo "Alles grün." >> "$REPORT" || echo "Rot: siehe die Zeilen oben; Logs liegen in den Ordnern der Abläufe." >> "$REPORT"
log "report $REPORT"
exit $RED
