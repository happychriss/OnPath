#!/usr/bin/env bash
# Shared by green_run.sh, already_green.sh and pruefschein.sh: what a workflow run on a commit really checked.
#
# A push run on main skips its checks when a train already ran them in full for the same commit (job "already green",
# tools/ci/already_green.sh). Such a run ends "success" but checked nothing and holds no artifact, so it never counts
# as the green run of a commit.
#
# ran_checks RUN_ID – exit 0 when some job other than "already green" succeeded in the run.
# full_green_runs WORKFLOW_FILE SHA [EXCEPT_RUN] – the commit's successful full runs ("[partial run]" excluded) that
#   ran their checks, newest first, one id per line.
# Needs: gh (GH_TOKEN), REPO.

SKIP_JOB="already green" # the `name:` of that job in unit.yml and web.yml (test_ran.py checks it)

ran_checks() {
  # a count, not `| grep -q`: grep stops reading early and pipefail would turn a found job into a failure
  [ "$(gh api "repos/$REPO/actions/runs/$1/jobs?per_page=100" \
    --jq '[.jobs[] | select(.name != "'"$SKIP_JOB"'" and .conclusion == "success")] | length')" -gt 0 ]
}

full_green_runs() {
  local id
  for id in $(gh api "repos/$REPO/actions/workflows/$1/runs?head_sha=$2&per_page=30" \
      --jq '[.workflow_runs[] | select(.conclusion == "success" and (.display_title | contains("[partial run]") | not))]
            | sort_by(.created_at) | reverse | .[].id'); do
    [ "$id" = "${3:-}" ] && continue
    ran_checks "$id" && echo "$id"
  done
  return 0
}
