#!/usr/bin/env bash
# Field bug 2026-12-11 (VISION „never lose a track“): a tour saved 12 s before the emulator was killed came back after the
# boot as "active" with its ride – the save was lost. This replays it on the emulator, several rounds:
#   record a short bike tour + End tour (SavePowerCutTool#recordAndSave), wait D s, `adb emu kill` (a power cut, the
#   guest's page cache is gone), boot, read the tour (SavePowerCutTool#checkSaved): state, distance and point count
#   must be as saved.
# Usage: tools/test/save_then_poweroff.sh [delay seconds…]   (default: 1 3 10 1 3 10)
# Env: BUILD=0 (APKs as built), see tools/dev/emu_app.sh. Exit 0 = every round kept its tour, 1 = a round lost it.
# Only an emulator (emu_app.sh refuses phones); holds the emulator lock for the whole run.
set -uo pipefail
. "$(dirname "$0")/../dev/emu_app.sh"
DELAYS=("$@"); [ ${#DELAYS[@]} -gt 0 ] || DELAYS=(1 3 10 1 3 10)
OUT=${OUT:-$WORK/save-then-poweroff}; mkdir -p "$OUT"

boot_wait() {
  "${A[@]}" wait-for-device
  for _ in $(seq 1 180); do [ "$("${A[@]}" shell getprop sys.boot_completed 2>/dev/null | tr -d '\r')" = 1 ] && return 0; sleep 2; done
  echo "the emulator did not boot"; exit 3
}
status() { grep -o "INSTRUMENTATION_STATUS: $1=.*" "$2" | head -1 | cut -d= -f2- | tr -d '\r'; }

emu_lock; emu_up; emu_build; emu_boot_install
lost=0; n=0
for d in "${DELAYS[@]}"; do
  n=$((n + 1))
  if ! emu_instrument "SavePowerCutTool#recordAndSave" -e onpathTool 1; then echo "round $n: recording failed – see $OUT"; exit 3; fi
  f="$OUT/instrument-SavePowerCutTool#recordAndSave.txt"
  id=$(status powercut_id "$f"); st=$(status powercut_state "$f"); dist=$(status powercut_distance "$f"); pts=$(status powercut_points "$f")
  sleep "$d"
  "${A[@]}" emu kill >/dev/null 2>&1
  for _ in $(seq 1 30); do "$ADB" devices | grep -q "^$SERIAL" || break; sleep 1; done
  sleep 2
  SERIAL=""; emu_up; boot_wait
  emu_instrument "SavePowerCutTool#checkSaved" -e onpathTool 1 -e powercut_id "$id" -e powercut_state "$st" \
    -e powercut_distance "$dist" -e powercut_points "$pts" >/dev/null; rc=$?
  after=$(status powercut_after "$OUT/instrument-SavePowerCutTool#checkSaved.txt")
  if [ $rc = 0 ]; then echo "round $n (power cut ${d}s after the save): KEPT  – tour $id state=$st distance=$dist points=$pts"
  else lost=1; echo "round $n (power cut ${d}s after the save): LOST  – saved state=$st distance=$dist points=$pts, after the boot: ${after:-not there}"; fi
done
[ $lost = 0 ] && echo "GREEN: every saved tour survived the power cut" || echo "RED: a saved tour did not survive the power cut"
exit $lost
