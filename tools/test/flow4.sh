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
[ -n "$WANT" ] && [ -z "$why" ] && why="single steps (--only) run the phone on its own seed"
if [ -n "$why" ]; then
  mark "browser-1-2 skip | Browser 1–2 nicht gelaufen: $why – das Handy legt die Mehrtagestour selbst an (Plan-Link mit Tagen)"
  phone days day-one,day-two-from-overnight
  mark "browser-4 skip | Browser 4 nicht gelaufen: $why"
else
  browser_start ablauf4-browser.mjs 1-2
  if f=$(wait_handoff ablauf4-pair); then phone pair pair -e cfg_flow4.pair_link "$(json_get "$f" link)"; fi
  browser_wait
  browser_rows 1 2
  phone days day-one,day-two-from-overnight -e cfg_flow4.from_browser 1
  if [ -z "$RED" ]; then browser_start ablauf4-browser.mjs 4; browser_wait; browser_rows 4
  else mark "browser-4 skip"; fi
fi
[ -z "$RED" ]
