#!/usr/bin/env bash
# The green full run that covers a commit: a deploy or a test build uses the run that already checked the code, never a
# second run of the same checks (docs/team/testing.md).
#
# Only full runs that ran their checks count: a train's partial run ("[partial run]" in its name, tools/ci/pick_checks.py)
# never ships, and a push run that skipped because the train already checked the commit is passed over for the train's
# run (tools/ci/ran.sh).
#
# Walks back from SHA along main's first parents (at most 40 commits) to the newest commit that has a successful run of
# WORKFLOW, and accepts it only when nothing between it and SHA touches a file that WORKFLOW checks (PATHS, an extended
# regex on the path – the workflow's own `paths:` list). So a docs commit on top of a green planner commit ships that
# planner build; a planner commit without a green run of its own ships nothing.
#
# Usage: tools/ci/green_run.sh WORKFLOW_FILE SHA PATHS_REGEX [ARTIFACT]
#   prints "RUN_ID COMMIT" (the run and the commit it checked) and exits 0; exits 1 with a reason on stderr.
#   ARTIFACT: the run must still hold this artifact (artifacts are kept 3 days).
# Needs: gh (GH_TOKEN), git with main's history (fetch-depth 0), GITHUB_REPOSITORY.
set -euo pipefail
WF="${1:?workflow file, e.g. web.yml}"; SHA="${2:?commit}"; PATHS="${3:?paths regex}"; ARTIFACT="${4:-}"
REPO="${GITHUB_REPOSITORY:?}"
. "$(dirname "$0")/ran.sh"

SHA=$(git rev-parse "$SHA^{commit}")
git merge-base --is-ancestor "$SHA" origin/main || { echo "green_run: $SHA is not on main – only main is shipped" >&2; exit 1; }

for C in $(git rev-list --first-parent -n 40 "$SHA"); do
  RUN=$(full_green_runs "$WF" "$C" | sed -n 1p) # sed reads it all: head would end the pipe early (pipefail)
  if [ -z "$RUN" ]; then
    # no green run here: allowed only when this commit changes nothing the workflow checks
    if git diff --name-only "$C^" "$C" | grep -Eq "$PATHS"; then
      echo "green_run: $C changes files $WF checks and has no green $WF run – run $WF on it first" >&2; exit 1
    fi
    continue
  fi
  if [ -n "$ARTIFACT" ] && ! gh api "repos/$REPO/actions/runs/$RUN/artifacts?per_page=100" \
      --jq ".artifacts[] | select(.name == \"$ARTIFACT\" and .expired == false) | .id" | grep -q .; then
    echo "green_run: run $RUN ($C) no longer holds $ARTIFACT (kept 3 days) – run $WF again" >&2; exit 1
  fi
  echo "$RUN $C"; exit 0
done
echo "green_run: no green $WF run in the last 40 commits of main" >&2; exit 1
