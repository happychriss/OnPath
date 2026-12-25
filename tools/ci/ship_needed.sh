#!/usr/bin/env bash
# Is a green commit on main worth a test build and a test planner ship (.github/workflows/after-train.yml)?
#
# Compares it with what went out last – the nearest test-<hash> or v<version> tag below it; app and planner always ship
# together (docs/team/release-cycle.md) – and says no only when no code of the app or the planner changed since. It
# compares the whole stretch, not the commit alone: a train whose own runs a later push cancelled ships with that push.
# A commit that release.yml is publishing right now ships from there.
#
# Usage: tools/ci/ship_needed.sh SHA
#   prints one line with the reason; exit 0 = ship, 1 = nothing to ship, anything else = the check itself failed.
# Needs: git with main's history and tags, gh (GH_TOKEN), GITHUB_REPOSITORY.
set -uo pipefail
# what the APK, the Wasm engine and the planner are built from …
CODE='^(app/|core/|state/|strings/|web/|tools/routing/jvm-test/stubs/|gradle/|gradlew$|gradle\.properties$|[^/]*\.gradle\.kts$)'
# … without the tests beside it
TESTS='^((app|core|state|web/engine)/src/(test|androidTest|testDebug|testPlay|testkit)/|web/(app/|host/)?test/)'

SHA=$(git rev-parse --verify -q "${1:?commit}^{commit}") || { echo "ship_needed: no commit $1" >&2; exit 2; }
SHORT=${SHA:0:9}

VERSION=$(git show "$SHA:app/build.gradle.kts" | sed -n 's/.*?: "\([0-9][0-9.]*\)".*/\1/p' | head -1)
[ -n "$VERSION" ] || { echo "ship_needed: no version in app/build.gradle.kts of $SHORT" >&2; exit 2; }
if ! git rev-parse --verify -q "refs/tags/v$VERSION" >/dev/null; then
  RELEASES=$(gh api "repos/${GITHUB_REPOSITORY:?}/actions/workflows/release.yml/runs?head_sha=$SHA&event=push&per_page=1" \
    --jq '.workflow_runs | length') || { echo "ship_needed: cannot ask for the release run of $SHORT" >&2; exit 2; }
  [ "$RELEASES" = 0 ] || { echo "$SHORT is the release $VERSION – release.yml ships it"; exit 1; }
fi

LAST=$(git describe --tags --abbrev=0 --match 'test-*' --match 'v[0-9]*' "$SHA" 2>/dev/null) \
  || { echo "nothing went out before $SHORT"; exit 0; }
FILES=$(git diff --name-only --no-renames "$LAST" "$SHA") || { echo "ship_needed: cannot compare with $LAST" >&2; exit 2; }
CHANGED=$(grep -E "$CODE" <<< "$FILES" | grep -vE "$TESTS")
[ -n "$CHANGED" ] || { echo "no app or planner code changed since $LAST"; exit 1; }
echo "$(wc -l <<< "$CHANGED") app / planner files changed since $LAST"
