#!/usr/bin/env bash
# The emulator job's test run (e2e.yml). A comma list in the runner's `class` argument runs only its first class
# (seen 2026-12-05 in first-map and 2026-12-07 in the test build's probe), so a list runs one class (or Class#method)
# after the other. Each run clears the results folder: its JUnit XML is kept in e2e-out/results/<n>/, where the job's
# check ("every requested test class ran") reads it.
#
# Usage: tools/ci/e2e_run.sh "<a,b,…>" SHARD   – an empty list = every class but the release walk and the newcomer,
#   in shard SHARD of 4. Exit 1 when a run failed (all runs are still made).
set -uo pipefail
TESTS="${1:-}"; SHARD="${2:-0}"
RESULTS=app/build/outputs/androidTest-results/connected
mkdir -p e2e-out/results
R=0
if [ -n "$TESTS" ]; then
  n=0
  IFS=',' read -ra WANT <<< "$TESTS"
  for t in "${WANT[@]}"; do
    t="${t// /}"; [ -n "$t" ] || continue
    n=$((n + 1))
    echo "::group::$t"
    ./gradlew --no-daemon connectedDebugAndroidTest -Ponpath.e2e=true "-Pandroid.testInstrumentationRunnerArguments.class=$t" || R=1
    mkdir -p "e2e-out/results/$n" && cp -r "$RESULTS/." "e2e-out/results/$n/" 2>/dev/null || true
    echo "::endgroup::"
  done
else
  ./gradlew --no-daemon connectedDebugAndroidTest -Ponpath.e2e=true \
    -Pandroid.testInstrumentationRunnerArguments.notClass=com.onpath.app.e2e.ReleaseRundgang,com.onpath.app.e2e.NewcomerE2ETest \
    -Pandroid.testInstrumentationRunnerArguments.numShards=4 "-Pandroid.testInstrumentationRunnerArguments.shardIndex=$SHARD" || R=1
  cp -r "$RESULTS/." e2e-out/results/ 2>/dev/null || true
fi
exit $R
