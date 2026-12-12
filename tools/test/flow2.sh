#!/usr/bin/env bash
# Flow 2 of the full suite (Chriss 2026-12-11, docs/team/full-suite.md): „Am Laptop vorbereitet, mit dem Handy unterwegs“,
# a day tour. Browser steps 1–4 (tools/test/suite/ablauf2-browser.mjs: first visit, a friend's link, GPX + T levels saved,
# „Handy verbinden“ – the phone opens the QR link: step `pair`), phone steps 5–6 (FlowDayTourE2ETest: open-and-go-background,
# offline-end-save), browser step 7 (the tour there, the recording not; „Trennen“ – the phone saves something: step
# `after-unpair`). Both sides write into the same --out folder (SUITE_OUT); they meet in <SUITE_OUT>/handoff/ablauf2-*.json.
# The browser part not on the branch / not runnable, or single steps (--only flow2:<step>): a skip row with the reason, and
# the phone steps seed their own tour (a plan link, FlowDayTourE2ETest).
# Called by tools/test/full-suite.sh with SUITE_ADB, SUITE_DIR, SUITE_OUT, SUITE_STEPS, SUITE_PKG, SUITE_DEVICE.
set -uo pipefail
FLOW=flow2; CLASS=FlowDayTourE2ETest; ABLAUF=Ablauf2; PREFIX=ablauf2
source "$(dirname "$0")/lib-browser-phone.sh"

why=$(browser_missing ablauf2-browser.mjs)
[ -n "$REMOTE" ] && why=""
[ -n "$WANT" ] && why="single steps (--only) run the phone on its own seed"
if [ -n "$REMOTE" ] && [ -z "$why" ]; then
  # the browser on HP (SUITE_REMOTE_BROWSER): its order is A2 1–4, A4 1–2, then A2 7 and A4 4 side by side – so the phone
  # pairs with A4's browser too before its own day (A4 waits only 10 min for the pairing), then walks flow 2's day
  if ! remote_start; then
    mark "browser-1-4 fail | expected the hand-over branch suite-handoff of $PRIV | seen no worktree / fetch failed ($WT) | "; exit 1
  fi
  log "remote browser run $REMOTE: waiting for ablauf2-pair.json (HP: Ablauf 2 steps 1–4)"
  if f=$(wait_handoff ablauf2-pair); then
    phone pair pair -e cfg_flow2.pair_link "$(json_get "$f" link)"
  else mark "pair fail | expected HP's pairing link (suite-handoff/$REMOTE/ablauf2-pair.json, Ablauf 2 step 4) | seen nothing after ${SUITE_REMOTE_WAIT_MIN:-240} min | "; RED=pair; fi
  if [ -z "$RED" ]; then
    log "waiting for ablauf4-pair.json (HP: Ablauf 4 step 1) – flow 4's pairing now, its steps later"
    if f4=$(wait_handoff ablauf4-pair 60); then
      ( FLOW=flow4; CLASS=FlowMultiDayE2ETest; PREFIX=ablauf4; DIR=$OUT/flow4; STEPS=$DIR/pre-steps.txt; mkdir -p "$DIR"; : > "$STEPS"
        phone pair4 pair -e cfg_flow4.pair_link "$(json_get "$f4" link)" )
    else mkdir -p "$OUT/flow4"; echo "flow4 pair fail | expected HP's pairing link of Ablauf 4 (ablauf4-pair.json) | seen nothing 60 min after flow 2's pairing | " > "$OUT/flow4/pre-steps.txt"; fi
  fi
  phone day open-and-go-background,offline-end-save -e cfg_flow2.from_browser 1
  if [ -z "$RED" ] && wait_handoff ablauf2-unpaired >/dev/null; then phone after after-unpair -e cfg_flow2.after_unpair 1
  elif [ -z "$RED" ]; then mark "after-unpair fail | expected HP's „Trennen“ (ablauf2-unpaired.json, Ablauf 2 step 7) | seen nothing | "; RED=after-unpair; fi
  # the browser's rows: Ablauf 2 step 7 ends a few minutes after the phone's last file (it watches that nothing comes);
  # after a red phone step it never comes: not waited for (captain 2026-12-12 – 20 min with the tour recording on)
  if [ -z "$RED" ]; then
    wait_browser_step 7 20 || log "Ablauf 2 step 7 not reported by HP yet"
    browser_rows 1 2 3 4 7
  else browser_rows 1 2 3 4; mark "browser-7 skip"; fi
elif [ -n "$why" ]; then
  mark "browser-1-4 skip | Browser 1–4 nicht gelaufen: $why – das Handy legt die Tour selbst an (Plan-Link)"
  phone day open-and-go-background,offline-end-save
  mark "browser-7 skip | Browser 7 nicht gelaufen: $why"
else
  browser_start ablauf2-browser.mjs 1-4
  if f=$(wait_handoff ablauf2-pair); then phone pair pair -e cfg_flow2.pair_link "$(json_get "$f" link)"; fi
  browser_wait
  browser_rows 1 2 3 4
  phone day open-and-go-background,offline-end-save -e cfg_flow2.from_browser 1
  if [ -z "$RED" ]; then
    browser_start ablauf2-browser.mjs 7
    if wait_handoff ablauf2-unpaired >/dev/null; then phone after after-unpair -e cfg_flow2.after_unpair 1; fi
    browser_wait
    browser_rows 7
  else mark "browser-7 skip"; fi
fi
[ -z "$RED" ]
