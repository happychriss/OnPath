#!/usr/bin/env bash
# Temporary, never on main: counts the POI signs drawn today / new on the TEST planner's map, two browsers at a time.
# Needs web/app/node_modules (npm ci) and Playwright's Chromium. No GPU: GPU_ARGS="--use-angle=swiftshader" (slower).
cd "$(dirname "$0")"
run(){ for g in "$@"; do OUT=b-$g timeout 600 node --experimental-strip-types measure.mjs "$g" > "o-b-$g.txt" 2>&1; echo "$g rc $?"; done; }
run Zermatt Schmitten Meran2000 MeranStadt & run Oberstdorf Garmisch Koeln Muenchen & wait
node table.mjs b
