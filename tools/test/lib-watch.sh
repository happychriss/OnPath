#!/usr/bin/env bash
# A watched `am instrument` for the suite (Chriss 2026-12-11: „nicht soooo lange Wartezeiten“): a run whose app cannot
# start (the Pixel restarted and its PIN locks the app out – „not encryption aware“, run 20261211-212507 hung 30 min) or
# whose app process is gone ends after SUITE_WATCH_GONE_S (60 s) instead of waiting forever; the instrument file gets a
# WATCHDOG line with the reason, the caller's „no line from the test“ row turns red at once.
# Needs A (the adb words) and PKG. Usage: instrument_watched OUTFILE <am instrument arguments after „instrument“>

instrument_watched() {
  local out=$1; shift
  "${A[@]}" shell am instrument "$@" > "$out" 2>&1 &
  local p=$! gone=0 limit=${SUITE_WATCH_GONE_S:-60} why=""
  while kill -0 "$p" 2>/dev/null; do
    sleep 10
    kill -0 "$p" 2>/dev/null || break
    # the tests run in the app's process: no process = nothing is running, whatever am still waits for
    if [ -n "$("${A[@]}" shell pidof "$PKG" 2>/dev/null | tr -d '\r[:space:]')" ]; then gone=0; else gone=$((gone + 10)); fi
    if [ "$gone" -ge "$limit" ]; then
      why="no app process for ${gone} s (phone locked after a restart? crash?)"
      grep -q "not encryption aware" <<< "$("${A[@]}" logcat -d -t 2000 2>/dev/null)" && why="the app cannot start: the phone is locked since a restart (PIN) – unlock it"
      break
    fi
  done
  if [ -n "$why" ]; then
    kill "$p" 2>/dev/null; wait "$p" 2>/dev/null
    "${A[@]}" shell am force-stop "$PKG" >/dev/null 2>&1
    echo "WATCHDOG: $why" >> "$out"
    echo "suite watchdog: $why" >&2
    return 1
  fi
  wait "$p"
}
