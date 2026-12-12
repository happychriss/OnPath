#!/usr/bin/env bash
# Shared by flow2.sh and flow4.sh (the full suite, docs/team/full-suite.md): a flow whose story runs in the browser
# (tools/test/suite/ablaufN-browser.mjs, Playwright against the TEST planner) and on the phone (a SuiteFlow class), the two
# sides meeting in <SUITE_OUT>/handoff/*.json (tools/test/suite/README.md). Sourced, not run. Needs FLOW, CLASS, ABLAUF
# (Ablauf2 / Ablauf4) and the runner's SUITE_ADB, SUITE_DIR, SUITE_OUT, SUITE_PKG.
ROOT=$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)
read -ra A <<< "${SUITE_ADB:?SUITE_ADB missing (run through tools/test/full-suite.sh)}"
source "$(dirname "${BASH_SOURCE[0]}")/lib-watch.sh"
DIR=${SUITE_DIR:?}; OUT=${SUITE_OUT:-$DIR}; PKG=${SUITE_PKG:-com.onpath.app.test}; WANT=${SUITE_STEPS:-}
CONFIG=${SUITE_CONFIG:-$ROOT/tools/test/suite-config.properties}
RUNNER=$PKG.test/androidx.test.runner.AndroidJUnitRunner
STEPS=$DIR/steps.txt
HAND=$OUT/handoff
mkdir -p "$DIR"; : > "$STEPS"
log() { printf '[%s] %s\n' "$(date +%H:%M:%S)" "$*"; }
RED=""
mark() { echo "$FLOW $*" >> "$STEPS"; log "$FLOW $*"; }
wanted() { [ -z "$WANT" ] && return 0; [[ ",$WANT," == *",$1,"* ]]; }
# a value for the phone's shell (adb shell joins the words again): in single quotes
q() { printf "'%s'" "${1//\'/\'\\\'\'}"; }
CFG=()
# the Pixel 7 is a pure test phone: the flow's fresh app may wipe its data (as full-suite.sh does for flow 1)
[ "${SUITE_DEVICE:-emulator}" = pixel ] && CFG+=(-e suite_wipe 1)
while IFS='=' read -r k v; do
  [[ -z "$k" || "$k" == \#* ]] && continue
  CFG+=(-e "cfg_$(echo "$k" | xargs)" "$(q "$(echo "$v" | sed -E 's/^[[:space:]]+|[[:space:]]+$//g')")")
done < "$CONFIG"

# --- the browser part: there and runnable? (the reason, else empty)
browser_missing() {
  local s=$ROOT/tools/test/suite/$1
  [ -f "$s" ] || { echo "the browser part ($1) is not on this branch (test/full-suite-browser)"; return; }
  command -v node >/dev/null || { echo "no node on this machine"; return; }
  [ -d "$ROOT/web/app/node_modules/@playwright/test" ] || { echo "no Playwright in web/app/node_modules (npm ci in web/app)"; return; }
  [ "${SUITE_NO_BROWSER:-0}" = 1 ] && { echo "SUITE_NO_BROWSER=1"; return; }
  echo ""
}

# browser steps [range] in the background; BPID = its process
browser_start() { # script range
  log "browser $1 --steps $2"
  node "$ROOT/tools/test/suite/$1" --steps "$2" --out "$OUT" >> "$DIR/browser.log" 2>&1 &
  BPID=$!
}
# the browser's rows of [numbers…] from <OUT>/<ABLAUF>.json → steps.txt (`<flow> browser-<n> ok|fail|skip`)
browser_rows() {
  python3 - "$OUT/$ABLAUF.json" "$FLOW" "$OUT" "$@" >> "$STEPS" <<'PY'
import json, os, sys
f, flow, out, nums = sys.argv[1], sys.argv[2], sys.argv[3], sys.argv[4:]
r = json.load(open(f)) if os.path.exists(f) else {}
for n in nums:
    s = r.get(f"Schritt{n}")
    step = f"browser-{n}"
    if s is None: print(f"{flow} {step} fail | expected the browser's step {n} to report | seen nothing in {f} (see browser.log) | "); continue
    if s["state"] == "grün": print(f"{flow} {step} ok")
    elif s["state"] == "rot":
        why = s.get("why", "").replace("\n", " ")
        exp, _, seen = why.partition(" – gesehen: ")
        shot = s.get('shot', '')
        pic = next((p for p in (os.path.join(out, 'browser', os.path.basename(shot)), os.path.join(out, shot)) if shot and os.path.exists(p)), os.path.join(out, shot))
        print(f"{flow} {step} fail | expected {exp.removeprefix('erwartet: ')} | seen {seen or why} | {pic}")
    else: print(f"{flow} {step} skip | {s.get('why', s['state'])}")
PY
  local n; for n in "$@"; do grep -q "^$FLOW browser-$n fail" "$STEPS" && RED=browser-$n; done; return 0
}
browser_wait() { wait "$BPID" 2>/dev/null; BPID=""; }

# --- the phone part: one instrumentation run of [steps…] (comma list) with extra `-e` pairs; lines into steps.txt, the
# hand-over lines (tag ONPATH_HANDOFF, `<flow> <what> <json>`) into <OUT>/handoff/<prefix>-<what>.json
phone() { # name steps [-e k v …]
  local name=$1 list=$2; shift 2
  local s run=()
  IFS=',' read -ra all <<< "$list"
  for s in "${all[@]}"; do wanted "$s" && run+=("$s"); done
  [ ${#run[@]} -eq 0 ] && return 0
  if [ -n "$RED" ]; then for s in "${run[@]}"; do mark "$s skip"; done; return 0; fi
  local extra=() a
  for a in "$@"; do if [[ "$a" == -e || "$a" == cfg_* ]]; then extra+=("$a"); else extra+=("$(q "$a")"); fi; done
  list=$(IFS=,; echo "${run[*]}")
  log "phone $name: $list"
  "${A[@]}" logcat -c 2>/dev/null
  # out on the way: mobile data (emulator: its network speed, SUITE_EMU_NET – umts ≈ 2 Mbit/s; the TEST server on
  # donald's line is so fast that the maps would be there before a person taps „Los geht's“)
  [ "${SUITE_DEVICE:-emulator}" = emulator ] && "${A[@]}" emu network speed "${SUITE_EMU_NET:-umts}" >/dev/null 2>&1
  instrument_watched "$DIR/instrument-$name.txt" -w -r -e class "com.onpath.app.e2e.suite.$CLASS" -e step "$list" "${CFG[@]}" "${extra[@]}" "$RUNNER"
  "${A[@]}" logcat -d > "$DIR/logcat-$name.txt" 2>/dev/null
  local got; got=$(grep -E "ONPATH_STEP.*: $FLOW " "$DIR/logcat-$name.txt" | sed -E 's/^.*ONPATH_STEP[^:]*: //')
  for s in "${run[@]}"; do
    local l; l=$(grep -E "^$FLOW $s (ok|fail|skip)" <<< "$got" | head -1)
    [ -z "$l" ] && l="$FLOW $s fail | expected the step to report | seen no line from the test (crash or instrumentation ended – $DIR/instrument-$name.txt) | "
    grep -E "^$FLOW $s note " <<< "$got" >> "$STEPS"
    echo "$l" >> "$STEPS"; log "$l"
    [[ "$l" == "$FLOW $s fail"* ]] && RED=$s
  done
  mkdir -p "$HAND"
  grep -E "ONPATH_HANDOFF.*: $FLOW " "$DIR/logcat-$name.txt" | sed -E "s/^.*ONPATH_HANDOFF[^:]*: $FLOW //" | while read -r what json; do
    echo "$json" > "$HAND/$PREFIX-$what.json"; log "handoff $PREFIX-$what.json $json"
    [ -n "$REMOTE" ] && remote_push "$PREFIX-$what.json"
  done
  return 0
}

# waits for <OUT>/handoff/[name].json while the browser runs; prints its path (rc 1: the browser ended without it; remote:
# not there after [minutes], default SUITE_REMOTE_WAIT_MIN)
wait_handoff() { # name [minutes]
  local f=$HAND/$1.json until=$(( $(date +%s) + ${2:-${SUITE_REMOTE_WAIT_MIN:-240}} * 60 ))
  while [ ! -f "$f" ]; do
    [ -n "${BPID:-}" ] && ! kill -0 "$BPID" 2>/dev/null && return 1
    [ -n "$REMOTE" ] && [ "$(date +%s)" -gt "$until" ] && return 1
    sleep 2
  done
  echo "$f"
}

# --- the browser on another machine (captain 2026-12-11: HP runs tools/test/suite/ablauf*-browser.mjs there):
# SUITE_REMOTE_BROWSER=<run> – no node here; the hand-over goes through the PRIVATE repo ~/onpath.private (the files may hold
# pairing and plan links – never into OnPath), branch `suite-handoff` only (never its main), folder suite-handoff/<run>/.
# A loop fetches every ~10 s: the browser's hand-over files → <OUT>/handoff/, its results (Ablauf*.json, bericht.md,
# pictures) → <OUT>/browser/; the phone's files are committed and pushed at once (HP waits only 10 min for a pairing).
REMOTE=${SUITE_REMOTE_BROWSER:-}
PRIV=${SUITE_PRIVATE_REPO:-$HOME/onpath.private}
WT=${SUITE_HANDOFF_WT:-$HOME/onpath-cells-work/suite-handoff-wt}
remote_git() { flock "$WT.lock" git -C "$WT" "$@"; }
remote_setup() {
  [ -d "$WT/.git" ] || [ -f "$WT/.git" ] || {
    git -C "$PRIV" fetch -q origin suite-handoff || return 1
    git -C "$PRIV" worktree add -q -B suite-handoff "$WT" origin/suite-handoff || return 1
  }
  [ "$(git -C "$WT" rev-parse --abbrev-ref HEAD)" = suite-handoff ] || { log "remote: $WT is not on suite-handoff"; return 1; }
  mkdir -p "$WT/suite-handoff/$REMOTE" "$HAND" "$OUT/browser"
}
remote_pull() {
  remote_git pull -q --rebase origin suite-handoff >/dev/null 2>&1 || { log "remote: pull failed"; return 1; }
  local f b
  for f in $(find "$WT/suite-handoff/$REMOTE" -type f 2>/dev/null); do
    b=$(basename "$f")
    case "$b" in
      ablauf[0-9]-*.json) [ -f "$HAND/$b" ] && cmp -s "$f" "$HAND/$b" || cp "$f" "$HAND/$b" ;;
      *) cp "$f" "$OUT/browser/$b" ;;
    esac
  done
  # the browser's step results where browser_rows reads them
  for f in "$OUT"/browser/Ablauf*.json; do [ -f "$f" ] && cp "$f" "$OUT/"; done
  return 0
}
remote_push() { # file name in <OUT>/handoff/
  cp "$HAND/$1" "$WT/suite-handoff/$REMOTE/$1"
  local k
  for k in 1 2 3 4 5; do
    remote_git add "suite-handoff/$REMOTE/$1" && { remote_git diff --cached --quiet || remote_git commit -q -m "suite-handoff $REMOTE: $1 (phone, $(hostname))"; } \
      && remote_git pull -q --rebase origin suite-handoff && remote_git push -q origin HEAD:suite-handoff && { log "remote: pushed $1 ($(git -C "$WT" rev-parse --short HEAD))"; return 0; }
    sleep 3
  done
  log "remote: $1 NOT pushed"; return 1
}
remote_start() {
  remote_setup || return 1
  remote_pull
  ( while :; do sleep 10; remote_pull; done ) >> "$DIR/remote.log" 2>&1 &
  RPID=$!
}
# waits until the browser's <ABLAUF>.json holds Schritt[n] (it is still running on the other machine) – [minutes]
wait_browser_step() { # n minutes
  local until=$(( $(date +%s) + $2 * 60 ))
  while [ "$(date +%s)" -le "$until" ]; do
    [ -f "$OUT/$ABLAUF.json" ] && python3 -c 'import json,sys; sys.exit(0 if ("Schritt"+sys.argv[2]) in json.load(open(sys.argv[1])) else 1)' "$OUT/$ABLAUF.json" "$1" 2>/dev/null && return 0
    sleep 10
  done
  return 1
}
json_get() { python3 -c 'import json,sys; print(json.load(open(sys.argv[1]))[sys.argv[2]])' "$1" "$2"; }

end_of_flow() {
  [ -n "${BPID:-}" ] && kill "$BPID" 2>/dev/null
  [ -n "${RPID:-}" ] && kill "$RPID" 2>/dev/null
  "${A[@]}" shell cmd connectivity airplane-mode disable >/dev/null 2>&1
  [ "${SUITE_DEVICE:-emulator}" = emulator ] && "${A[@]}" emu network speed full >/dev/null 2>&1
  for p in gps network; do "${A[@]}" shell cmd location providers remove-test-provider $p >/dev/null 2>&1; done
}
trap end_of_flow EXIT
