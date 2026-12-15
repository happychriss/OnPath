#!/usr/bin/env bash
# The planner's checks on this checkout (docs/design/web-planner.md), locally – the same build and tests as
# .github/workflows/web.yml, before pushing a web change or after an app change to a file the web compiles or mirrors.
# Since the one-branch merge (2026-11-06) app and planner are both on main, so there is nothing to merge any more.
#   web/parity/check-web.sh [segmentsDir] [cellStoreDir]   (default: ONPATH_SEGMENTS / ONPATH_CELL_STORE, else
#                                                            ~/onpath-routing/segments and ~/onpath-cells-work/store)
#   GROUP=<smoke group> web/parity/check-web.sh …           (build, engine tests and only that group's smokes)
# The Node checks and browser smokes come from web.yml itself (web/parity/web_steps.py): one list, the same as CI.
# Exit codes: 0 = green, 3 = build / tests red, 4 = mirrors to adjust (web/parity.json).
set -euo pipefail
cd "$(dirname "$0")/../.."
SEG=$(realpath -m "${1:-${ONPATH_SEGMENTS:-$HOME/onpath-routing/segments}}")
CELLS=$(realpath -m "${2:-${ONPATH_CELL_STORE:-$HOME/onpath-cells-work/store}}")
STEPS=$(python3 web/parity/web_steps.py "$SEG" "$CELLS" ${GROUP:+"$GROUP"})
REPORT=${REPORT:-web/engine/build/parity-report.md}
mkdir -p "$(dirname "$REPORT")"
PARITY=0; node web/parity/check.mjs --report "$REPORT" || PARITY=$?
run() { echo "== $*"; "$@" || { echo "RED: $*"; exit 3; }; }
run tools/dev/gradle_slot.sh -- ./gradlew -q -p web/engine test generateWasmGC copyWasmGCRuntime overviewStyle
run tools/dev/gradle_slot.sh -- ./gradlew -q -p web/engine runJvm parityJvm -Psegments="$SEG"
( cd web/app && run npm run build )
# not in web.yml: the long-route memory rule (no browser, seconds)
run node web/app/test/heapfit-check.mjs
# every Node check and browser smoke of web.yml, in its order and folder (cells-smoke, the maps and kept groups' map
# smokes, …); the Firefox smokes longleg / keptlegs are not in CI and not here either (captain 2026-12-12)
while IFS=$'\t' read -r dir cmd; do
  ( cd "$dir" && eval "run $cmd" )
done <<< "$STEPS"
( cd web/host && run node --test )
# the app leads (web-planner.md): adopt each change in the web, re-run this script, push – do not wait for a person
if [ "$PARITY" != 0 ]; then echo "mirrored app files changed – see $REPORT; adopt them in the web (the app leads), then node web/parity/check.mjs --update"; exit 4; fi
echo "green"
