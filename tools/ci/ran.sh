#!/usr/bin/env bash
# Shared by green_run.sh, already_green.sh and pruefschein.sh: what a workflow run on a commit really checked.
#
# A push run on main skips its checks when a train already ran them in full for the same commit (job "already green",
# tools/ci/already_green.sh). Such a run ends "success" but checked nothing and holds no artifact, so it never counts
# as the green run of a commit. A push run without such a train (a merged pull request) runs its checks and counts.
#
# ran_checks RUN_ID – exit 0 when the run did its checks. "already green" succeeds on every push, whether it found a train
#   or not; then the job behind it tells ("unit" in unit.yml, "web-build" in web.yml: skipped or green). Other jobs do
#   not: "results" and "warm-cache" also run beside skipped checks. A run without "already green": any green job.
# full_green_runs WORKFLOW_FILE SHA [EXCEPT_RUN] – the commit's successful full runs ("[partial run]" excluded) that
#   ran their checks, newest first, one id per line.
# shipping_run WORKFLOW_FILE SHA [ARTIFACT] – the newest of those runs that still holds ARTIFACT (artifacts are kept
#   3 days); without ARTIFACT the newest. Prints nothing when none does.
# Needs: gh (GH_TOKEN), REPO.

SKIP_JOB="already green" # the `name:` of that job in unit.yml and web.yml (test_ran.py checks it)
CHECK_JOBS='["unit", "web-build"]' # the jobs it lets run or skips, one in each (test_ran.py checks it)

ran_checks() {
  # a count, not `| grep -q`: grep stops reading early and pipefail would turn a found job into a failure
  [ "$(gh api "repos/$REPO/actions/runs/$1/jobs?per_page=100" \
    --jq 'if any(.jobs[]; .name == "'"$SKIP_JOB"'" and .conclusion == "success")
          then [.jobs[] | select((.name | IN('"$CHECK_JOBS"'[])) and .conclusion == "success")] | length
          else [.jobs[] | select(.name != "'"$SKIP_JOB"'" and .conclusion == "success")] | length end')" -gt 0 ]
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

shipping_run() {
  local id
  for id in $(full_green_runs "$1" "$2"); do
    if [ -z "${3:-}" ] || [ "$(gh api "repos/$REPO/actions/runs/$id/artifacts?per_page=100" \
        --jq '[.artifacts[] | select(.name == "'"$3"'" and .expired == false)] | length')" -gt 0 ]; then
      echo "$id"; return 0
    fi
  done
  return 0
}
