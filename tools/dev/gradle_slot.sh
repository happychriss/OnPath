#!/usr/bin/env bash
# Gradle slots per computer (owner 2026-11-05: "the agents block each other although they need not").
# The number of Gradle builds side by side follows the RAM: one per 12 GB (MemTotal, at least 1) – donald 5, the HP
# (32 GB) 2 –, one less for each running emulator (tools/dev/device.sh holds its ~/onpath-cells-work/emulator.lock / emulator2.lock then). donald has 64 GB and 32 cores since 2026-12-08 (owner: "no/less restrictions");
# measured there: one full unit + screenshot run (--max-workers=2) takes ~10 GB (Gradle + Kotlin daemon + test JVMs +
# layoutlib), the emulator ~6 GB; 5 × 10 GB or 4 × 10 + 6 GB leave ≥ 10 GB for the desktop and the rest. Slot 1 is the old
# ~/onpath-cells-work/gradle.lock, so scripts that still `flock gradle.lock` keep working and count as one slot.
#   tools/dev/gradle_slot.sh -- ./gradlew :app:recordPaparazziDebug --tests 'com.onpath.app.ui.XScreenshotTest'
#   source tools/dev/gradle_slot.sh; gradle_slot_take   # → fd 9 holds a slot, $GRADLE_SLOT_WAIT = seconds waited
# Env: ONPATH_GRADLE_SLOTS (default: MemTotal / 12 GB, at least 1; one less for each running emulator), WORK (default ~/onpath-cells-work). No lock dir or no flock → no slots at all
# (cloud sessions, CI). Exit: the command's.
WORK=${WORK:-$HOME/onpath-cells-work}

_gradle_slot_count() {
  local n=${ONPATH_GRADLE_SLOTS:-}
  # one full run takes ~10 GB (measured on donald): one slot per 12 GB of RAM (GB = 10^9 bytes), at least 1
  [ -n "$n" ] || n=$(awk '/^MemTotal:/ {n = int($2 * 1024 / 12e9); print (n < 1 ? 1 : n)}' /proc/meminfo 2>/dev/null)
  [ -n "$n" ] || n=1
  # an emulator is running (its lock is held) → one slot less for each: it takes about one build's RAM
  local e
  for e in emulator emulator2; do
    if [ -f "$WORK/$e.lock" ] && ! flock -n "$WORK/$e.lock" true 2>/dev/null; then n=$(( n > 1 ? n - 1 : 1 )); fi
  done
  echo "$n"
}

# Takes a free slot on fd 9 (waits, checking every 2 s, and says once who it waits for). Sets GRADLE_SLOT (path or "")
# and GRADLE_SLOT_WAIT (seconds).
gradle_slot_take() {
  GRADLE_SLOT="" GRADLE_SLOT_WAIT=0
  [ -d "$WORK" ] && command -v flock >/dev/null || return 0
  local t0 said=0 n i f
  t0=$(date +%s)
  while :; do
    n=$(_gradle_slot_count)
    for i in $(seq 1 "$n"); do
      f="$WORK/gradle.lock"; [ "$i" -gt 1 ] && f="$WORK/gradle.lock.$i"
      exec 9>>"$f"
      if flock -n 9; then
        GRADLE_SLOT=$f GRADLE_SLOT_WAIT=$(( $(date +%s) - t0 ))
        echo "${ONPATH_AGENT:-$(basename "$PWD")} since $(date '+%H:%M:%S')" > "$f.info" 2>/dev/null
        return 0
      fi
      exec 9>&-
    done
    if [ "$said" = 0 ]; then
      echo "gradle: all $n slot(s) busy – waiting ($(cat "$WORK"/gradle.lock*.info 2>/dev/null | tr '\n' ';' | cut -c1-160))" >&2
      said=1
    fi
    sleep 2
  done
}

gradle_slot_release() { [ -n "${GRADLE_SLOT:-}" ] && { : > "$GRADLE_SLOT.info" 2>/dev/null; exec 9>&-; }; GRADLE_SLOT=""; }

# run as a command: gradle_slot.sh -- <command…>
if [ "${BASH_SOURCE[0]}" = "$0" ]; then
  [ "${1:-}" = -- ] && shift
  [ $# -gt 0 ] || { sed -n '2,10p' "$0" | sed 's/^# \{0,1\}//'; exit 2; }
  gradle_slot_take
  "$@"; rc=$?
  gradle_slot_release
  exit $rc
fi
