#!/usr/bin/env bash
# Flow 4 of the full suite (Chriss 2026-12-11, docs/team/full-suite.md): „Zu Fuß von München nach Venedig“, a multi-day
# tour. Browser steps 1–2 (tools/test/suite/ablauf4-browser.mjs: paired – the phone opens the QR link: step `pair` –,
# München → Venedig routed, „Mehrtagestour“, a hotel night, saved), phone steps 3–4 (FlowMultiDayE2ETest: day-one,
# day-two-from-overnight), then browser step 4's check (the plan unchanged, no recording in the browser). Same --out
# folder (SUITE_OUT); hand-over in <SUITE_OUT>/handoff/ablauf4-*.json. Without the browser part, or single steps: a skip
# row with the reason, the phone seeds its own trip (a plan link with days).
# Called by tools/test/full-suite.sh with SUITE_ADB, SUITE_DIR, SUITE_OUT, SUITE_STEPS, SUITE_PKG, SUITE_DEVICE.
set -uo pipefail
FLOW=flow4; CLASS=FlowMultiDayE2ETest; ABLAUF=Ablauf4; PREFIX=ablauf4
source "$(dirname "$0")/lib-browser-phone.sh"

why=$(browser_missing ablauf4-browser.mjs)
[ -n "$REMOTE" ] && why=""
[ -n "$WANT" ] && why="single steps (--only) run the phone on its own seed"
if [ -n "$REMOTE" ] && [ -z "$why" ]; then
  # the browser on HP: the pairing was done during flow 2 (flow2.sh – HP pairs Ablauf 4 right after Ablauf 2's step 4)
  [ -f "$DIR/pre-steps.txt" ] && cat "$DIR/pre-steps.txt" >> "$STEPS"
  grep -q "^flow4 pair fail" "$STEPS" && RED=pair
  [ -f "$DIR/pre-steps.txt" ] || { mark "pair fail | expected flow 2 to pair with Ablauf 4's browser first | seen no pairing (flow 2 not run?) | "; RED=pair; }
  remote_start || { mark "day-one fail | expected the hand-over branch suite-handoff of $PRIV | seen no worktree / fetch failed | "; exit 1; }
  if [ -z "$RED" ] && f=$(wait_handoff ablauf4-tour 120); then
    title=$(json_get "$f" title); days=$(json_get "$f" days)
    day1=$(python3 -c 'import json,sys; print(json.load(open(sys.argv[1])).get("day1M", ""))' "$f")
    mark "tour note | die Tour des Browsers: „$title“, $days Tage (suite-handoff/$REMOTE/ablauf4-tour.json)"
    phone days day-one,day-two-from-overnight -e cfg_flow4.from_browser 1 -e cfg_flow4.tour_name "$title" -e cfg_flow4.tour_days "$days" \
      ${day1:+-e cfg_flow4.browser_day1_m "$day1"}
  elif [ -z "$RED" ]; then
    mark "day-one fail | expected HP's trip (ablauf4-tour.json, Ablauf 4 step 2) | seen nothing after 120 min | "; RED=day-one
    mark "day-two-from-overnight skip"
  else mark "day-one skip"; mark "day-two-from-overnight skip"; fi
  # after a red phone step the browser's check never comes: not waited for (captain 2026-12-12)
  if [ -z "$RED" ]; then
    wait_browser_step 4 20 || log "Ablauf 4 step 4 not reported by HP yet"
    browser_rows 1 2 4
  else browser_rows 1 2; mark "browser-4 skip"; fi
elif [ -n "$why" ]; then
  mark "browser-1-2 skip | Browser 1–2 nicht gelaufen: $why"
  # the captain 2026-12-11: the full run takes the browser's tour; the phone's own trip is only the fallback – said in the report
  mark "tour note | Rückfall: eigene Tour (Plan-Link München → Venedig mit $(grep -c . <<< "$(grep '^flow4.points=' "$CONFIG" | cut -d= -f2 | tr ';' '\n')" | awk '{print $1-1}') Tagen, suite-config flow4.points), nicht die des Browsers"
  phone days day-one,day-two-from-overnight
  mark "browser-4 skip | Browser 4 nicht gelaufen: $why"
else
  browser_start ablauf4-browser.mjs 1-2
  if f=$(wait_handoff ablauf4-pair); then phone pair pair -e cfg_flow4.pair_link "$(json_get "$f" link)"; fi
  browser_wait
  browser_rows 1 2
  # the browser's trip (Ablauf 4 step 2: handoff/ablauf4-tour.json { title, days }) – never the phone's own one here
  if [ -z "$RED" ] && [ -f "$HAND/ablauf4-tour.json" ]; then
    title=$(json_get "$HAND/ablauf4-tour.json" title); days=$(json_get "$HAND/ablauf4-tour.json" days)
    mark "tour note | die Tour des Browsers: „$title“, $days Tage (handoff/ablauf4-tour.json)"
    day1=$(python3 -c 'import json,sys; print(json.load(open(sys.argv[1])).get("day1M", ""))' "$HAND/ablauf4-tour.json")
    phone days day-one,day-two-from-overnight -e cfg_flow4.from_browser 1 -e cfg_flow4.tour_name "$title" -e cfg_flow4.tour_days "$days" \
      ${day1:+-e cfg_flow4.browser_day1_m "$day1"}
  elif [ -z "$RED" ]; then
    mark "day-one fail | expected the browser's trip (handoff/ablauf4-tour.json, Ablauf 4 step 2) | seen no handoff/ablauf4-tour.json after browser 1–2 | "; RED=day-one
    mark "day-two-from-overnight skip"
  else
    phone days day-one,day-two-from-overnight
  fi
  if [ -z "$RED" ]; then browser_start ablauf4-browser.mjs 4; browser_wait; browser_rows 4
  else mark "browser-4 skip"; fi
  # a long GPX made into a trip in the browser, every day of it opened on the phone (Chriss 2026-12-27, a crash there)
  if [ -z "$RED" ]; then browser_start ablauf4-browser.mjs 5; browser_wait; browser_rows 5
  else mark "browser-5 skip"; fi
  if [ -z "$RED" ] && [ -f "$HAND/ablauf4-gpx.json" ]; then
    phone gpx gpx-every-day -e cfg_flow4.gpx_name "$(json_get "$HAND/ablauf4-gpx.json" title)" -e cfg_flow4.gpx_days "$(json_get "$HAND/ablauf4-gpx.json" days)"
  else mark "gpx-every-day skip"; fi
fi
[ -z "$RED" ]
