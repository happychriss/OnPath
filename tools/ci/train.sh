#!/usr/bin/env bash
# The merge train (docs/team/testing.md „The order of a change“): branches with the captain's go ride together – one CI
# run for all of them, and main moves only by fast-forward to the commit that run checked. For the merge thread; a script,
# so the waiting costs no tokens.
#
#   tools/ci/train.sh build [--full] BRANCH@SHA [BRANCH@SHA …]
#       a train branch train/<UTC time> from origin/main, each branch merged at exactly the SHA the captain read
#       (a conflict drops that branch and says so), pushed. Then only what the change can break
#       (tools/ci/pick_checks.py): unit.yml full or the gate's selection, web.yml full or only the touched smoke groups,
#       nothing for docs – the doc checks (backlog size, web parity) run here. Prints the train's head and the choice.
#       --full: unit.yml and web.yml in full, whatever the change.
#   tools/ci/train.sh land TRAIN_BRANCH [--wait] [--full] [--no-retry | --retry]
#       the runs the choice asked for green on the train's head and main still its base → fast-forward main to it.
#       When every red job's failure is a known flaky test (tools/ci/wobblers.txt) that no branch of the train touched,
#       those jobs run once more (only with --retry); red again, or any other red → nothing lands, the card says what
#       failed. --no-retry is the default until the owner has settled the refused job re-run: a script does not do on
#       its own what the permission check refused a thread. --full: the train was built with --full.
#       --wait: poll every 60 s (up to 30 min) inside this one call instead of ending the turn; after a partial check it
#       also waits for main's full runs and says MAIN RED at once when one is red.
#   tools/ci/train.sh main-check [SHA]
#       the full runs on main's commit (after a train with a partial check): green, or MAIN RED – tell the captain.
# Never: a push to main that is not a fast-forward, a release or a change to how we ship (held_back() below refuses the
# train in build and land – that needs the owner's word), a second re-run of a job.
set -euo pipefail
REPO="${GITHUB_REPOSITORY:-happychriss/OnPath}"
cmd="${1:-}"; shift || true
FULL=0; RETRY=0; ARGS=()
for a in "$@"; do
  case "$a" in
    --full) FULL=1 ;;
    --no-retry) RETRY=0 ;;
    --retry) RETRY=1 ;;
    *) ARGS+=("$a") ;;
  esac
done
set -- ${ARGS[@]+"${ARGS[@]}"}

dispatch() { # workflow ref [-f inputs[...]=... …]
  local wf="$1" ref="$2"; shift 2
  gh api -X POST "repos/$REPO/actions/workflows/$wf/dispatches" -f ref="$ref" "$@" >/dev/null && echo "  $wf dispatched on $ref $*"
}

# Files a train never carries: the version line and the release notes (a push of them IS the release), and the workflows
# that ship (release, planner ship, pre-release) with the actions they use. Those need the owner's own word.
HELD='^(app/build\.gradle\.kts|docs/release-notes/.*|\.github/workflows/(release|planner-ship|prerelease)\.yml|\.github/actions/.*)$'
held_back() { # BASE HEAD → exit 1 with the files when the train touches one
  local hit
  hit=$(git diff --name-only "$1" "$2" | grep -E "$HELD" || true)
  [ -z "$hit" ] && return 0
  { echo "STOP: the train touches what only the owner's own word may change (release or how we ship) – nothing pushed:"
    printf '  %s\n' $hit
    echo "  take that branch out of the train; it goes to main only with the owner's word."; } >&2
  exit 1
}

choice() { # BASE HEAD → sets unit, web, docs, release, why
  eval "$(python3 tools/ci/pick_checks.py --diff "$1" "$2")"
  if [ "$FULL" = 1 ]; then unit=full; web=full; why="--full: everything, whatever the change"; fi
}

# The red jobs of a run, each a known flaky test (tools/ci/wobblers.txt) that no branch of the train touched → each of
# those jobs once more. One red job that is not → no re-run at all: a rare real failure must not slip through beside it.
retry_wobblers() { # RUN_ID BASE HEAD → 0 when the re-runs were started
  local run="$1" base="$2" head="$3" touched jobs jid attempt log hit pat file
  touched=$(git diff --name-only "$base...$head")
  jobs=$(gh api "repos/$REPO/actions/runs/$run/jobs?per_page=100" --jq '.jobs[] | select(.conclusion == "failure") | "\(.id) \(.run_attempt)"')
  [ -n "$jobs" ] || return 1
  local -a again=()
  while read -r jid attempt; do
    [ "$attempt" = 1 ] || { echo "  job $jid already ran twice – look at it"; return 1; }
    log=$(gh api "repos/$REPO/actions/jobs/$jid/logs" 2>/dev/null | grep -E 'FAIL|FAILED|AssertionError|Exception|TimeoutError' || true)
    hit=""
    while IFS=$'\t' read -r pat file; do
      [ -n "$pat" ] && echo "$log" | grep -qF -- "$pat" || continue
      if echo "$touched" | grep -qxF -- "$file"; then echo "  $pat: the train touches $file – no re-run, look at it"; return 1; fi
      hit="$pat"; break
    done < <(python3 tools/ci/pick_checks.py --wobblers)
    [ -n "$hit" ] || { echo "  job $jid: a failure that is not a known flaky test – no re-run, look at it"; return 1; }
    again+=("$jid:$hit")
  done <<< "$jobs"
  for j in "${again[@]}"; do
    echo "  known flaky test, untouched by the train: ${j#*:} – job ${j%%:*} once more"
    gh api -X POST "repos/$REPO/actions/jobs/${j%%:*}/rerun" >/dev/null
  done
  return 0
}

# After a train with a partial run, main's push starts the full runs: their result, so a red main is seen at once.
main_check() { # SHA
  local sha="$1" card rc
  for i in $(seq 1 40); do
    set +e; card=$(tools/ci/pruefschein.sh "$sha"); rc=$?; set -e
    [ $rc -eq 2 ] && { sleep 60; continue; }
    break
  done
  echo "$card" | grep -E '^  (Unit tests|Web planner) ' | grep -v 'partial run' | grep -E ' push ' || true
  if echo "$card" | grep -E ' push ' | grep -v 'partial run' | grep -q 'ROT'; then
    echo "MAIN RED: the full run on main ${sha:0:9} is red – tell the captain now" >&2; return 1
  fi
  [ $rc -eq 0 ] && echo "main ${sha:0:9}: the full runs are green" || { echo "main ${sha:0:9}: the full runs did not finish in 40 min" >&2; return 1; }
}

case "$cmd" in
  build)
    [ $# -ge 1 ] || { echo "usage: train.sh build [--full] BRANCH@SHA …" >&2; exit 2; }
    git fetch -q origin main
    NAME="train/$(date -u +%Y%m%d-%H%M)"
    git checkout -q -B "$NAME" origin/main
    RODE=(); DROPPED=()
    for spec in "$@"; do
      BR="${spec%@*}"; SHA="${spec#*@}"
      git fetch -q origin "$BR"
      [ "$(git rev-parse "origin/$BR")" = "$(git rev-parse "$SHA")" ] || echo "  note: $BR moved past $SHA – the train takes $SHA (what the captain read)"
      if git merge -q --no-edit -m "train: $BR @ ${SHA:0:9}" "$SHA" 2>/dev/null; then RODE+=("$BR@${SHA:0:9}")
      elif tools/ci/append_resolve.py && git commit -q --no-edit; then RODE+=("$BR@${SHA:0:9}") # items: both only appended
      else git merge --abort; DROPPED+=("$BR (conflict)"); fi
    done
    [ ${#RODE[@]} -gt 0 ] || { echo "nothing rode: ${DROPPED[*]}" >&2; exit 1; }
    held_back origin/main HEAD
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
    [ -z "$warn" ] || echo "  note: $warn"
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
    held_back "$BASE" "$HEAD"
    choice "$BASE" "$HEAD"
    [ "$release" = 0 ] || { echo "STOP: a release in the train" >&2; exit 1; }
    NEED=(); [ "$unit" = none ] || NEED+=("Unit tests"); [ "$web" = none ] || NEED+=("Web planner")
    retried=0
    for i in $(seq 1 30); do
      set +e; CARD=$(tools/ci/pruefschein.sh "$HEAD"); rc=$?; set -e
      [ ${#NEED[@]} -eq 0 ] && { rc=0; break; }
      if [ $rc -eq 1 ] && [ $retried = 0 ] && [ "$RETRY" = 1 ]; then
        RED=$(gh api "repos/$REPO/actions/runs?head_sha=$HEAD&per_page=50" --jq '.workflow_runs[] | select(.conclusion == "failure") | .id')
        for r in $RED; do retry_wobblers "$r" "$BASE" "$HEAD" && retried=1; done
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
    [ -z "$warn" ] || echo "  note: $warn"
    if [ "$unit" = gate ] || [ "${web%%:*}" = groups ]; then
      echo "  the train ran a partial check: main's full runs follow"
      if [ "$WAIT" = --wait ]; then main_check "$HEAD"; else echo "  then: tools/ci/train.sh main-check ${HEAD:0:9}"; fi
    fi
    ;;
  main-check)
    git fetch -q origin main
    main_check "$(git rev-parse "${1:-origin/main}")"
    ;;
  *) sed -n '2,23p' "$0"; exit 2 ;;
esac
