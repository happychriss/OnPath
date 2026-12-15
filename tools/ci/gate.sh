#!/usr/bin/env bash
# The local test gate before a push (owner 2026-10-31 "D": shorter builds) – agents run this instead of the full
# `./gradlew testDebugUnitTest verifyPaparazziDebug`.
#
# It tests what the change can break: the files changed against origin/main (commits + working tree + new files) pick
# the tests (tools/ci/risk_tests.py --gate): the core-feature packages always, the changed packages, the rule tests;
# build files → everything. The screenshot check (verifyPaparazziDebug) runs only when a package with screenshot tests
# (ui/, search/), the texts or the snapshots changed. Nothing Gradle reads changed (docs, web, most of tools/) → no
# Gradle at all. A release (only the version line + notes) runs nothing when unit.yml is green on the base on GitHub
# (release.yml tests again before it publishes). The full suite + screenshots still run in CI after every push (unit.yml).
#
# Gradle runs in a machine-wide slot (tools/dev/gradle_slot.sh: one build per 12 GB of RAM side by side – donald 5 –, one less for each running emulator)
# with --max-workers=2, nice + ionice. The daemon stays warm and ends itself after 10 idle minutes (gradle.properties) –
# no `./gradlew --stop` afterwards.
#
# Usage: tools/ci/gate.sh [--full] [--base REF] [--no-ci-skip] [--dry-run] [-- extra Gradle args/tasks]
#   --full        everything: all unit tests of all modules (:app, :core, :state, :strings) + the screenshot check
#   --base REF    compare with REF instead of origin/main (the merge base is used)
#   --no-ci-skip  a release runs its selected tests even when CI is green
#   --dry-run     print what would run, run nothing
#   --print-tasks print the Gradle tasks it picked as one line "TASKS: …" (empty = none) and exit – unit.yml's „gate“ scope
#   -- …          passed on to Gradle, e.g. `-- assembleDebug`
# Exit code: Gradle's (0 = green).
set -uo pipefail

FULL=0; DRY=0; PRINT=0; CISKIP=1; BASE=origin/main; EXTRA=()
while [ $# -gt 0 ]; do
  case "$1" in
    --full) FULL=1 ;;
    --dry-run) DRY=1 ;;
    --print-tasks) PRINT=1; DRY=1; CISKIP=0 ;;
    --no-ci-skip) CISKIP=0 ;;
    --base) BASE="${2:?--base needs a ref}"; shift ;;
    --) shift; EXTRA=("$@"); break ;;
    -h|--help) sed -n '2,/^set -uo/p' "$0" | sed '$d; s/^# \{0,1\}//'; exit 0 ;;
    *) echo "gate: unknown option $1 (see --help)" >&2; exit 2 ;;
  esac
  shift
done

# Extra Gradle tasks (not only options such as -P…) make Gradle run even when no tests are picked
EXTRA_TASKS=0
for a in "${EXTRA[@]}"; do case "$a" in -*) ;; *) EXTRA_TASKS=1 ;; esac; done

ROOT=$(git rev-parse --show-toplevel) || exit 2
cd "$ROOT" || exit 2
# Green → a stamp in .git/onpath-gate-ok (per work tree): HEAD + the patch-id of the own change against origin/main.
# The pre-push hook (tools/hooks/pre-bash.sh) lets `git push` through when HEAD or the patch-id matches – so a rebase
# onto a newer main (another agent pushed) needs no second run; the combination is checked by unit.yml after the push.
own_patch_id() { local b; b=$(git merge-base origin/main HEAD 2>/dev/null) || return 0; git diff "$b" HEAD | git patch-id --stable 2>/dev/null | cut -d' ' -f1; }
trap '[ $? = 0 ] && [ "$DRY" = 0 ] && printf "%s %s\n" "$(git rev-parse HEAD)" "$(own_patch_id)" > "$(git rev-parse --git-path onpath-gate-ok)" 2>/dev/null' EXIT
BASE_SHA=$(git merge-base "$BASE" HEAD) || { echo "gate: no merge base with $BASE" >&2; exit 2; }
T0=$(date +%s)

mapfile -t CHANGED < <({ git diff --name-only --no-renames "$BASE_SHA"; git ls-files --others --exclude-standard; } | sort -u)
# Only the version line of app/build.gradle.kts (a release) is not a build change
for i in "${!CHANGED[@]}"; do
  if [ "${CHANGED[$i]}" = app/build.gradle.kts ]; then
    other=$(git diff -U0 "$BASE_SHA" -- app/build.gradle.kts | grep -E '^[-+]' | grep -vE '^(\+\+\+|---) ' | grep -vc 'appVersion')
    [ "$other" = 0 ] && CHANGED[$i]="app/build.gradle.kts#version"
  fi
done

eval "$(python3 tools/ci/risk_tests.py --gate "${CHANGED[@]}")" || { echo "gate: risk_tests.py failed" >&2; exit 2; }
[ "$FULL" = 1 ] && { mode=full; paparazzi=1; why="--full"; }

echo "gate: base $(git rev-parse --short "$BASE_SHA") ($BASE) · ${#CHANGED[@]} changed file(s) · $mode – $why"

rc=0
# docs/team/backlog.md has a size cap (one line per item, detail in docs/team/items/) – cheap, runs on every path
if [[ " ${CHANGED[*]} " == *" docs/team/backlog.md "* ]]; then
  python3 tools/dev/backlog_slim.py --check || rc=1
fi
# web parity (web/parity/check.mjs, the "Web planner" workflow runs it on main): an app file the planner mirrors changed
# without its line in web/parity.json → red here, not on main after the push (e6ab2612d, 2026-12-02) – cheap, every path
if [ "$DRY" = 0 ] && command -v node >/dev/null; then
  node web/parity/check.mjs > "${TMPDIR:-/tmp}/gate-parity.$$" 2>&1 || { grep -E '^ERROR' "${TMPDIR:-/tmp}/gate-parity.$$" | cut -c1-200; echo "gate: web parity FAILED – check the web side, then node web/parity/check.mjs --update <app file>"; rc=1; }
  rm -f "${TMPDIR:-/tmp}/gate-parity.$$"
fi
# UI texts are read by their key in tests, never written out (owner 2026-12-11, testing.md) – cheap (a few seconds),
# every path. Until the cleanup after the release (captain 2026-12-11) a REPORT, not red: a written-out text beyond
# tools/ci/ui_text_baseline.tsv is named here; then this line sets rc=1
if [ "$DRY" = 0 ]; then
  python3 tools/ci/ui_text_in_tests.py > "${TMPDIR:-/tmp}/gate-uitext.$$" 2>&1 || { cut -c1-200 "${TMPDIR:-/tmp}/gate-uitext.$$" | tail -6; echo "gate: REPORT (not red yet) – a UI text written out in a test; read it by its key (python3 tools/ci/ui_text_in_tests.py)"; }
  rm -f "${TMPDIR:-/tmp}/gate-uitext.$$"
fi
if [ "$python" = 1 ] || [ "$FULL" = 1 ]; then
  echo "gate: tools/ci → python3 -m unittest test_risk_tests test_e2e_results test_pick_checks test_ran test_append_resolve test_e2e_run test_train_guard test_ui_text_in_tests, bash -n tools/ci/*.sh"
  if [ "$DRY" = 0 ]; then
    (cd tools/ci && python3 -m unittest -q test_risk_tests test_e2e_results test_pick_checks test_ran test_append_resolve test_e2e_run test_train_guard test_ui_text_in_tests) || rc=1
    for s in tools/ci/*.sh; do bash -n "$s" || rc=1; done
  fi
fi
# the Play upload script (tools/release/play_publish.py): its own tests when it changed
if [ "$FULL" = 1 ] || printf '%s\n' "${CHANGED[@]}" | grep -qE '^tools/release/'; then
  echo "gate: tools/release → python3 -m unittest test_play_publish"
  if [ "$DRY" = 0 ]; then (cd tools/release && python3 -m unittest -q test_play_publish) || rc=1; fi
fi
# the map build tools (tools/*.py, trim_base.sh, the themes, the styles and sprites they read): their own tests when they changed
if [ "$FULL" = 1 ] || printf '%s\n' "${CHANGED[@]}" | grep -qE '^(tools/[^/]+\.(py|sh)|tools/themes/|tools/cells/|app/src/main/assets/(style|sprites)/)'; then
  echo "gate: map build tools → python3 -m unittest test_build_terrain test_trim_base test_check_poi_names"
  if [ "$DRY" = 0 ]; then (cd tools && python3 -m unittest -q test_build_terrain test_trim_base test_check_poi_names >/dev/null 2>&1) || { echo "gate: map build tool tests FAILED (cd tools && python3 -m unittest test_build_terrain test_trim_base test_check_poi_names)"; rc=1; }; fi
fi
# the production map upload (tools/dev/*_maps_to_production.py, class 1) and what it imports from tools/cloud/: its own tests when they changed
if [ "$FULL" = 1 ] || printf '%s\n' "${CHANGED[@]}" | grep -qE '^tools/(dev/(test_)?(copy|upload)_maps_to_production\.py|cloud/|cells/)'; then
  echo "gate: tools/dev/*_maps_to_production.py → python3 -m unittest test_copy_maps_to_production test_upload_maps_to_production"
  if [ "$DRY" = 0 ]; then (cd tools/dev && python3 -m unittest -q test_copy_maps_to_production test_upload_maps_to_production >/dev/null 2>&1) || { echo "gate: production upload tests FAILED (cd tools/dev && python3 -m unittest test_copy_maps_to_production test_upload_maps_to_production)"; rc=1; }; fi
fi
# the phone guard (device.sh, the hooks): its own tests when they changed (captain 2026-12-04)
if [ "$FULL" = 1 ] || printf '%s\n' "${CHANGED[@]}" | grep -qE '^(tools/dev/(device|gradle_slot)\.sh|tools/dev/test_device_sh\.py|tools/hooks/)'; then
  echo "gate: tools/dev/device.sh → python3 tools/dev/test_device_sh.py"
  if [ "$DRY" = 0 ]; then python3 tools/dev/test_device_sh.py >/dev/null 2>&1 || { echo "gate: device.sh tests FAILED (python3 tools/dev/test_device_sh.py)"; rc=1; }; fi
  bash -n tools/dev/device.sh || rc=1
fi

# A release: unit.yml green on the newest run that covers the base (only docs etc. pushed after it) → nothing to do
ci_green() {
  command -v gh >/dev/null || { echo "gate: gh not found – cannot check CI"; return 1; }
  local runs sha status concl between
  runs=$(gh run list --workflow unit.yml --branch main --limit 30 --json headSha,status,conclusion \
    --jq '.[] | "\(.headSha) \(.status) \(.conclusion)"' 2>/dev/null) || { echo "gate: gh run list failed"; return 1; }
  while read -r sha status concl; do
    [ -n "$sha" ] || continue
    git merge-base --is-ancestor "$sha" "$BASE_SHA" 2>/dev/null || continue
    mapfile -t between < <(git diff --name-only --no-renames "$sha" "$BASE_SHA")
    if [ "${#between[@]}" -gt 0 ] && ! python3 tools/ci/risk_tests.py --gate "${between[@]}" | grep -qx 'mode=skip'; then
      echo "gate: app changes after the last unit.yml run (${sha:0:8}) – CI has not tested the base"; return 1
    fi
    [ "$status" = completed ] || { echo "gate: unit.yml on ${sha:0:8} is still $status"; return 1; }
    [ "$concl" = cancelled ] && continue
    [ "$concl" = success ] && { echo "gate: unit.yml green on ${sha:0:8}"; return 0; }
    echo "gate: unit.yml on ${sha:0:8} is $concl"; return 1
  done <<< "$runs"
  echo "gate: no unit.yml run found for the base"; return 1
}
if [ "$release" = 1 ] && [ "$mode" != full ] && [ "$CISKIP" = 1 ]; then
  if ci_green; then
    echo "gate: release only (version line + notes) on a CI-green base → no local Gradle run (release.yml tests before publishing)"
    [ "$EXTRA_TASKS" = 0 ] && { echo "gate: ran nothing · $(( $(date +%s) - T0 )) s · rc=$rc"; exit $rc; }
    mode=extra
  fi
fi

if [ "$mode" = skip ] && [ "$EXTRA_TASKS" = 0 ]; then
  [ "$PRINT" = 1 ] && echo "TASKS: "
  echo "gate: no Gradle run · $(( $(date +%s) - T0 )) s · rc=$rc"
  exit $rc
fi

case "$mode" in
  full) TASKS=(testDebugUnitTest verifyPaparazziDebug) ;;
  select)
    # :app:testDebugUnitTest would run the whole :core:test and :state:test first (release.yml relies on it): the gate
    # names them with their own filters and switches that dependency off (one flag for both). A module without a test
    # for the packages gets no task.
    TASKS=(-Ponpath.coreTests=explicit)
    set -f
    if [ -n "$patterns" ]; then TASKS+=(:app:testDebugUnitTest); for p in $patterns; do TASKS+=(--tests "$p"); done; fi
    if [ -n "$core_patterns" ]; then TASKS+=(:core:test); for p in $core_patterns; do TASKS+=(--tests "$p"); done; fi
    if [ -n "$state_patterns" ]; then TASKS+=(:state:test); for p in $state_patterns; do TASKS+=(--tests "$p"); done; fi
    set +f
    [ "$paparazzi" = 1 ] && TASKS+=(:app:verifyPaparazziDebug)
    TASKS+=(:strings:testDebugUnitTest) ;;
  *) TASKS=() ;;
esac
TASKS+=("${EXTRA[@]}")
if [ "$PRINT" = 1 ]; then echo "TASKS: ${TASKS[*]}"; exit $rc; fi

# donald: Android Studio's JDK and the SDK when the shell has none (worktrees have no local.properties)
JBR=$HOME/.local/share/JetBrains/Toolbox/apps/android-studio/jbr
if [ -z "${JAVA_HOME:-}" ] && ! command -v java >/dev/null && [ -x "$JBR/bin/java" ]; then export JAVA_HOME=$JBR; fi
if [ ! -f local.properties ] && [ -z "${ANDROID_HOME:-}${ANDROID_SDK_ROOT:-}" ] && [ -d "$HOME/Android/Sdk" ]; then
  export ANDROID_HOME=$HOME/Android/Sdk
fi
WRAP=()
command -v nice >/dev/null && WRAP+=(nice -n 19)
command -v ionice >/dev/null && WRAP+=(ionice -c3)
CMD=("${WRAP[@]}" ./gradlew --max-workers=2 "${TASKS[@]}")
# Gradle slots (tools/dev/gradle_slot.sh): one build per 12 GB of RAM side by side per computer – donald 5 –, one less for each running emulator
WORK=${WORK:-$HOME/onpath-cells-work}
[ -n "${ONPATH_GRADLE_LOCK:-}" ] && WORK=$(dirname "$ONPATH_GRADLE_LOCK")
# shellcheck source=../dev/gradle_slot.sh
source tools/dev/gradle_slot.sh

echo "gate: screenshots $([ "$paparazzi" = 1 ] && echo "checked (verifyPaparazziDebug)" || echo "not affected – skipped")"
echo "gate: running ${CMD[*]} (in a Gradle slot of $WORK, $(_gradle_slot_count) free at most)"
[ "$DRY" = 1 ] && exit $rc

gradle_slot_take; WAIT=$GRADLE_SLOT_WAIT
G0=$(date +%s)
GLOG=$(mktemp)
"${CMD[@]}" 2>&1 | tee "$GLOG"; grc=${PIPESTATUS[0]}
# Files that move between modules / source folders leave Kotlin's incremental state stale: the compile then fails with
# "Unresolved reference" although the code is right (seen 2026-11-19, rebuild phase 1). One retry without that state.
if [ "$grc" != 0 ] && grep -q "compile.*Kotlin.* FAILED" "$GLOG" && grep -q "Unresolved reference" "$GLOG"; then
  echo "gate: Kotlin compile failed with unresolved references – once more without incremental state"
  "${CMD[@]}" -Pkotlin.incremental=false; grc=$?
fi
rm -f "$GLOG"
G=$(( $(date +%s) - G0 ))
gradle_slot_release
[ "$grc" = 0 ] || rc=$grc
count_tests() { cat "$@" 2>/dev/null | grep -o '<testsuite [^>]*tests="[0-9]*"' | grep -o 'tests="[0-9]*"' | tr -dc '0-9\n' | awk '{s+=$1} END {print s+0}'; }
n=$(count_tests app/build/test-results/testDebugUnitTest/*.xml)
nc=$(count_tests core/build/test-results/test/*.xml)
ns=$(count_tests state/build/test-results/test/*.xml)
echo "gate: $([ "$rc" = 0 ] && echo PASSED || echo FAILED) · $mode · $n app + $nc core + $ns state tests · screenshots $([ "$paparazzi" = 1 ] && echo checked || echo skipped) · Gradle ${G} s, lock wait ${WAIT} s, total $(( $(date +%s) - T0 )) s"
[ "$grc" != 0 ] && [ -n "$(ls -A app/build/paparazzi/failures/* 2>/dev/null)" ] && echo "gate: screenshot differences in app/build/paparazzi/failures/"
exit $rc
