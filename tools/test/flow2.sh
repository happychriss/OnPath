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
[ -n "$WANT" ] && [ -z "$why" ] && why="single steps (--only) run the phone on its own seed"
if [ -n "$why" ]; then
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
