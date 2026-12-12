#!/usr/bin/env bash
# Does a push to main need its checks? Not when a train already ran them in full for this very commit: the train's head
# is fast-forwarded to main, so the push brings the same commit a second time (docs/team/testing.md).
#
# Skips only when the commit has a FULL green run of BOTH unit.yml and web.yml that ran its checks (a partial run of a
# train, or a run that itself skipped, never counts). A merge commit from a pull request never has a train run, so its
# push always runs in full.
#
# Usage: tools/ci/already_green.sh SHA – prints "unit run U, web run W" and exits 0 when the push may skip; exits 1 otherwise.
# Needs: gh (GH_TOKEN), GITHUB_REPOSITORY. GITHUB_RUN_ID (the asking run) is never counted.
set -euo pipefail
SHA="${1:?commit}"; REPO="${GITHUB_REPOSITORY:?}"
SHA=$(git rev-parse --verify -q "$SHA^{commit}" || echo "$SHA") # the API wants the full hash
. "$(dirname "$0")/ran.sh"
U=$(full_green_runs unit.yml "$SHA" "${GITHUB_RUN_ID:-}" | sed -n 1p) # sed reads it all: head would end the pipe early (pipefail)
W=$(full_green_runs web.yml "$SHA" "${GITHUB_RUN_ID:-}" | sed -n 1p) # sed reads it all: head would end the pipe early (pipefail)
[ -n "$U" ] && [ -n "$W" ] || { echo "already_green: ${SHA:0:9} has no full green unit + web run yet (unit: ${U:-none}, web: ${W:-none})" >&2; exit 1; }
echo "unit run $U, web run $W"
