#!/usr/bin/env bash
# The merge train (2026-12-06, docs/team/items/2026-12-06-one-check-ships.md): branches with the captain's go ride
# together – one CI run for all of them instead of one each, and main moves only by fast-forward to the commit that run
# checked. For the merge thread; a script, so the waiting costs no tokens.
#
#   tools/ci/train.sh build BRANCH@SHA [BRANCH@SHA …]
#       a train branch train/<UTC time> from origin/main, each branch merged at exactly the SHA the captain read
#       (a conflict drops that branch and says so), pushed, unit.yml + web.yml dispatched on it. Prints the train's head.
#   tools/ci/train.sh land TRAIN_BRANCH [--wait]
#       the train's head green in unit.yml and web.yml (tools/ci/pruefschein.sh) and main still its base → fast-forward
#       main to it. Red → nothing lands; the card names the failing branch's smoke, the train goes again without it.
#       --wait: poll every 60 s (up to 30 min) inside this one call instead of ending the turn.
# Never: a push to main that is not a fast-forward, a release (app/build.gradle.kts or docs/release-notes/** in the diff
# stops it – that needs the owner's word), a re-run of a red run (merge-thread rule).
set -euo pipefail
REPO="${GITHUB_REPOSITORY:-happychriss/OnPath}"
cmd="${1:-}"; shift || true

dispatch() { # workflow ref
  gh api -X POST "repos/$REPO/actions/workflows/$1/dispatches" -f ref="$2" >/dev/null && echo "  $1 dispatched on $2"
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
      elif tools/ci/append_resolve.py && git commit -q --no-edit; then RODE+=("$BR@${SHA:0:9}") # items: both only appended
      else git merge --abort; DROPPED+=("$BR (conflict)"); fi
    done
    if git diff --name-only origin/main HEAD | grep -Eq '^(app/build\.gradle\.kts|docs/release-notes/)'; then
      echo "STOP: the train touches the version or the release notes – that is a release, it needs the owner's word" >&2; exit 1
    fi
    [ ${#RODE[@]} -gt 0 ] || { echo "nothing rode: ${DROPPED[*]}" >&2; exit 1; }
    git push -q -u origin "$NAME"
    echo "train $NAME head $(git rev-parse --short=9 HEAD) on main $(git rev-parse --short=9 origin/main)"
    echo "  rode: ${RODE[*]}"; [ ${#DROPPED[@]} -eq 0 ] || echo "  dropped: ${DROPPED[*]}"
    dispatch unit.yml "$NAME"; dispatch web.yml "$NAME"
    ;;
  land)
    TRAIN="${1:?train branch}"; WAIT="${2:-}"
    git fetch -q origin main "$TRAIN"
    HEAD=$(git rev-parse "origin/$TRAIN")
    git merge-base --is-ancestor origin/main "$HEAD" || { echo "main moved past the train's base – build a new train" >&2; exit 1; }
    for i in $(seq 1 30); do
      set +e; CARD=$(tools/ci/pruefschein.sh "$HEAD"); rc=$?; set -e
      [ $rc -eq 2 ] && [ "$WAIT" = --wait ] && { sleep 60; continue; }
      break
    done
    echo "$CARD"
    for wf in "Unit tests" "Web planner"; do
      echo "$CARD" | grep -q "^  $wf *grün" || { echo "no green $wf on the train's head – nothing lands" >&2; exit 1; }
    done
    [ $rc -eq 0 ] || { echo "the card is not all green – nothing lands" >&2; exit 1; }
    git push origin "$HEAD:refs/heads/main"   # a fast-forward; git refuses anything else
    echo "main = ${HEAD:0:9} (fast-forward). Ship it with Planner ship / Test build – with the approval the rules ask for (planner deploy: the owner's word or his standing go)."
    ;;
  *) sed -n '2,20p' "$0"; exit 2 ;;
esac
