#!/usr/bin/env bash
# The merge train (docs/team/testing.md „The order of a change“): branches with the captain's go ride together – one CI
# run for all of them, and main moves only by fast-forward to the commit that run checked. For the merge thread; a script,
# so the waiting costs no tokens.
#
#   tools/ci/train.sh build BRANCH@SHA [BRANCH@SHA …]
#       a train branch train/<UTC time> from origin/main, each branch merged at exactly the SHA the captain read
#       (a conflict drops that branch and says so), pushed. Then only what the change can break
#       (tools/ci/pick_checks.py): unit.yml full or the gate's selection, web.yml full or only the touched smoke groups,
#       nothing for docs – the doc checks (backlog size, web parity) run here. Prints the train's head and the choice.
#   tools/ci/train.sh land TRAIN_BRANCH [--wait]
#       the runs the choice asked for green on the train's head and main still its base → fast-forward main to it.
#       A red job whose failure is a known flaky test (tools/ci/wobblers.txt) that no branch of the train touched runs
#       once more (that job only); red again, or any other red → nothing lands, the card says what failed.
#       --wait: poll every 60 s (up to 30 min) inside this one call instead of ending the turn.
# Never: a push to main that is not a fast-forward, a release (app/build.gradle.kts or docs/release-notes/** in the diff
# stops it – that needs the owner's word), a second re-run of a job.
set -euo pipefail
REPO="${GITHUB_REPOSITORY:-happychriss/OnPath}"
cmd="${1:-}"; shift || true

dispatch() { # workflow ref [-f inputs[...]=... …]
  local wf="$1" ref="$2"; shift 2
  gh api -X POST "repos/$REPO/actions/workflows/$wf/dispatches" -f ref="$ref" "$@" >/dev/null && echo "  $wf dispatched on $ref $*"
}

choice() { # BASE HEAD → sets unit, web, docs, release, why
  eval "$(python3 tools/ci/pick_checks.py --diff "$1" "$2")"
}

# a red job of a run whose failure lines match a known flaky test no branch of the train touched → its job again, once
retry_wobbler() { # RUN_ID BASE HEAD → 0 when a re-run was started
  local run="$1" base="$2" head="$3" attempt touched logs pat file
  attempt=$(gh api "repos/$REPO/actions/runs/$run" --jq '.run_attempt')
  [ "$attempt" = 1 ] || return 1
  touched=$(git diff --name-only "$base...$head")
  logs=$(gh api "repos/$REPO/actions/runs/$run/jobs?per_page=100" --jq '.jobs[] | select(.conclusion == "failure") | .id' |
    while read -r jid; do gh api "repos/$REPO/actions/jobs/$jid/logs" 2>/dev/null | grep -E 'FAIL|FAILED|AssertionError|Exception|TimeoutError'; done)
  [ -n "$logs" ] || return 1
  while IFS=$'\t' read -r pat file; do
    [ -n "$pat" ] || continue
    echo "$logs" | grep -qF -- "$pat" || continue
    if echo "$touched" | grep -qxF -- "$file"; then echo "  $pat: the train touches $file – no re-run, look at it"; return 1; fi
    echo "  known flaky test, untouched by the train: $pat – the failed job of run $run once more"
    gh api -X POST "repos/$REPO/actions/runs/$run/rerun-failed-jobs" >/dev/null
    return 0
  done < <(python3 tools/ci/pick_checks.py --wobblers)
  return 1
}

case "$cmd" in
  build)
    [ $# -ge 1 ] || { echo "usage: train.sh build BRANCH@SHA …" >&2; exit 2; }
    git fetch -q origin main
    NAME="train/$(date -u +%Y%m%d-%H%M)"
    git checkout -q -B "$NAME" origin/main
    RODE=(); DROPPED=()
    for spec in "$@"; do
      BR="${spec%@*}"; SHA="${spec#*@}"
      git fetch -q origin "$BR"
      [ "$(git rev-parse "origin/$BR")" = "$(git rev-parse "$SHA")" ] || echo "  note: $BR moved past $SHA – the train takes $SHA (what the captain read)"
      if git merge -q --no-edit -m "train: $BR @ ${SHA:0:9}" "$SHA" 2>/dev/null; then RODE+=("$BR@${SHA:0:9}")
      else git merge --abort; DROPPED+=("$BR (conflict)"); fi
    done
    [ ${#RODE[@]} -gt 0 ] || { echo "nothing rode: ${DROPPED[*]}" >&2; exit 1; }
    choice origin/main HEAD
    [ "$release" = 0 ] || { echo "STOP: the train touches the version or the release notes – that is a release, it needs the owner's word" >&2; exit 1; }
    if [ "$docs" = 1 ]; then
      if git diff --name-only origin/main HEAD | grep -qx docs/team/backlog.md; then python3 tools/dev/backlog_slim.py --check || { echo "STOP: backlog too big" >&2; exit 1; }; fi
      node web/parity/check.mjs >/dev/null || { echo "STOP: web parity (node web/parity/check.mjs)" >&2; exit 1; }
      echo "  doc checks green"
    fi
    git push -q -u origin "$NAME"
    echo "train $NAME head $(git rev-parse --short=9 HEAD) on main $(git rev-parse --short=9 origin/main)"
    echo "  rode: ${RODE[*]}"; [ ${#DROPPED[@]} -eq 0 ] || echo "  dropped: ${DROPPED[*]}"
    echo "  checks: unit=$unit web=$web docs=$docs – $why"
    case "$unit" in
      full) dispatch unit.yml "$NAME" -f "inputs[scope]=full" ;;
      gate) dispatch unit.yml "$NAME" -f "inputs[scope]=gate" -f "inputs[base]=$(git rev-parse origin/main)" ;;
    esac
    case "$web" in
      full) dispatch web.yml "$NAME" ;;
      groups:*) G="${web#groups:}"; dispatch web.yml "$NAME" -f "inputs[groups]=[\"${G//,/\",\"}\"]" ;;
    esac
    ;;
  land)
    TRAIN="${1:?train branch}"; WAIT="${2:-}"
    git fetch -q origin main "$TRAIN"
    HEAD=$(git rev-parse "origin/$TRAIN")
    BASE=$(git rev-parse origin/main)
    git merge-base --is-ancestor "$BASE" "$HEAD" || { echo "main moved past the train's base – build a new train" >&2; exit 1; }
    choice "$BASE" "$HEAD"
    [ "$release" = 0 ] || { echo "STOP: a release in the train" >&2; exit 1; }
    NEED=(); [ "$unit" = none ] || NEED+=("Unit tests"); [ "$web" = none ] || NEED+=("Web planner")
    retried=0
    for i in $(seq 1 30); do
      set +e; CARD=$(tools/ci/pruefschein.sh "$HEAD"); rc=$?; set -e
      [ ${#NEED[@]} -eq 0 ] && { rc=0; break; }
      if [ $rc -eq 1 ] && [ $retried = 0 ]; then
        RED=$(gh api "repos/$REPO/actions/runs?head_sha=$HEAD&per_page=50" --jq '.workflow_runs[] | select(.conclusion == "failure") | .id')
        for r in $RED; do retry_wobbler "$r" "$BASE" "$HEAD" && retried=1; done
        [ $retried = 1 ] && { sleep 60; continue; }
      fi
      [ $rc -eq 2 ] && [ "$WAIT" = --wait ] && { sleep 60; continue; }
      [ $retried = 1 ] && [ $rc -eq 2 ] && { sleep 60; continue; }
      break
    done
    echo "$CARD"
    for wf in "${NEED[@]}"; do
      echo "$CARD" | grep -Eq "^  $wf( \[partial run\])? +grün" || { echo "no green $wf on the train's head – nothing lands" >&2; exit 1; }
    done
    [ $rc -eq 0 ] || { echo "the card is not all green – nothing lands" >&2; exit 1; }
    [ $retried = 0 ] || echo "  note: a known flaky test ran once more and was green – counted in the flaky item"
    git push origin "$HEAD:refs/heads/main"   # a fast-forward; git refuses anything else
    echo "main = ${HEAD:0:9} (fast-forward). Ship it with Planner ship / Test build – with the approval the rules ask for (planner deploy: the owner's word or his standing go)."
    ;;
  *) sed -n '2,18p' "$0"; exit 2 ;;
esac
