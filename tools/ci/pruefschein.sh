#!/usr/bin/env bash
# The check card ("Prüfschein") of one commit: every CI run on it in a few lines – what ran, green or red, how long, and
# for a red job the failing step and its FAIL lines (2026-12-06, docs/team/items/2026-12-06-one-check-ships.md).
# Every role reads this instead of opening logs or repeating checks: one central control, few tokens.
#
# Usage: tools/ci/pruefschein.sh [COMMIT|BRANCH]   (default: origin/main)
#   GITHUB_REPOSITORY defaults to happychriss/OnPath. Needs gh with read access to Actions.
# Lists every run on the commit, oldest first (a branch run, the main run and a deploy run of the same commit all count).
# Exit code: 0 = every finished run green and none running, 1 = something red, 2 = still running / nothing found.
set -uo pipefail
REPO="${GITHUB_REPOSITORY:-happychriss/OnPath}"
REF="${1:-origin/main}"
. "$(dirname "$0")/ran.sh"
git fetch -q origin 2>/dev/null || true
SHA=$(git rev-parse --verify -q "$REF^{commit}" || git rev-parse --verify -q "origin/$REF^{commit}" || echo "$REF")
echo "Prüfschein $REPO ${SHA:0:9} ($(git log -1 --format='%s' "$SHA" 2>/dev/null | cut -c1-70))"

RUNS=$(gh api "repos/$REPO/actions/runs?head_sha=$SHA&per_page=50" \
  --jq '.workflow_runs | sort_by(.created_at) | .[] |
        [.id, .name, .event, .status, (.conclusion // "-"), .run_started_at, .updated_at, .head_branch] | @tsv') || { echo "  (GitHub not reachable)"; exit 2; }
[ -n "$RUNS" ] || { echo "  no CI run on this commit (docs only? then the newest green run below it counts: tools/ci/green_run.sh)"; exit 2; }

rc=0
while IFS=$'\t' read -r ID NAME EVENT STATUS CONCL START END BRANCH; do
  MIN=$(( ( $(date -d "$END" +%s) - $(date -d "$START" +%s) ) / 60 ))
  case "$STATUS/$CONCL" in
    completed/success) MARK="grün"; [ "$EVENT" = push ] && ! ran_checks "$ID" && MARK="übersprungen (Zug grün)" ;;
    completed/skipped|completed/cancelled) MARK="$CONCL"; ;;
    completed/*) MARK="ROT ($CONCL)"; rc=1 ;;
    *) MARK="läuft ($STATUS)"; [ $rc -eq 0 ] && rc=2 ;;
  esac
  printf '  %-12s %-18s %3s min  %-17s %-28s https://github.com/%s/actions/runs/%s\n' "$NAME" "$MARK" "$MIN" "$EVENT" "${BRANCH:0:28}" "$REPO" "$ID"
  [ "$CONCL" = failure ] || continue
  gh api "repos/$REPO/actions/runs/$ID/jobs?per_page=100" \
    --jq '.jobs[] | select(.conclusion == "failure") | [.id, .name, ([.steps[] | select(.conclusion == "failure") | .name][0] // "?")] | @tsv' |
  while IFS=$'\t' read -r JID JOB STEP; do
    echo "    ✗ $JOB → ${STEP:0:90}"
    gh api "repos/$REPO/actions/jobs/$JID/logs" 2>/dev/null |
      grep -E 'FAIL |FAILED|AssertionError|Exception:|::error::' | grep -v -e 'BUILD FAILED' -e '\[36;1m' |
      sed -E 's/^[0-9T:.-]+Z //' | cut -c1-160 | head -8 | sed 's/^/      /'
  done
done <<< "$RUNS"
exit $rc
