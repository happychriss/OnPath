#!/usr/bin/env bash
# The emulator job's test run (e2e.yml). A comma list in the runner's `class` argument runs only its first class
# (seen 2026-12-05 in first-map and 2026-12-07 in the test build's probe), so a list runs one class (or Class#method)
# after the other. Each run clears the results folder: its JUnit XML is kept in e2e-out/results/<n>/, where the job's
# check ("every requested test class ran") reads it.
#
# Usage: tools/ci/e2e_run.sh "<a,b,…>" SHARD   – an empty list = every class but the release walk and the newcomer,
#   in shard SHARD of 4: both carry @OwnJob and are left out by `notAnnotation` (a `notClass` comma list honoured only
#   its first class – NewcomerE2ETest ran keyless in shard 0, red in every scheduled run 2026-12-06 … 12-09). Exit 1 when a run failed (all runs are still made).
# The first-map classes (FirstMapDownloadE2ETest, NewcomerE2ETest) need the TEST map key: in a mixed list they are left
# out here – e2e.yml's own first-map job runs them (backlog item 2026-12-05, a mixed list ran Newcomer keyless).
set -uo pipefail
TESTS="${1:-}"; SHARD="${2:-0}"
RESULTS=app/build/outputs/androidTest-results/connected
mkdir -p e2e-out/results
R=0
adb logcat -G 32M || true
if [ -n "$TESTS" ]; then
  n=0
  IFS=',' read -ra WANT <<< "$TESTS"
  for t in "${WANT[@]}"; do
    t="${t// /}"; [ -n "$t" ] || continue
    if [[ "$t" =~ (^|\.)(FirstMapDownloadE2ETest|NewcomerE2ETest)(#.*)?$ ]]; then
      echo "::notice::$t runs in the first-map job (it needs the TEST map key), not here"; continue
    fi
    n=$((n + 1))
    echo "::group::$t"
    ./gradlew --no-daemon connectedDebugAndroidTest -Ponpath.e2e=true "-Pandroid.testInstrumentationRunnerArguments.class=$t" || R=1
    mkdir -p "e2e-out/results/$n" && cp -r "$RESULTS/." "e2e-out/results/$n/" 2>/dev/null || true
    echo "::endgroup::"
  done
else
  ./gradlew --no-daemon connectedDebugAndroidTest -Ponpath.e2e=true \
    -Pandroid.testInstrumentationRunnerArguments.notAnnotation=com.onpath.app.e2e.OwnJob \
    -Pandroid.testInstrumentationRunnerArguments.numShards=4 "-Pandroid.testInstrumentationRunnerArguments.shardIndex=$SHARD" || R=1
  cp -r "$RESULTS/." e2e-out/results/ 2>/dev/null || true
fi
# scratch (helper branch only): what failed, its log and picture go into the job log
grep -rhE "<testcase|<failure|<skipped" -A14 e2e-out/results --include=*.xml | cut -c1-700 | sed 's/^/E2EXML /' || true
for m in $(python3 - <<'P'
import glob, xml.etree.ElementTree as E
for f in glob.glob('e2e-out/results/**/*.xml', recursive=True):
    for c in E.parse(f).iter('testcase'):
        if c.find('failure') is not None or c.find('error') is not None: print(c.get('name'))
P
); do
  adb logcat -d 2>/dev/null | awk -v m="$m" '$0 ~ "started: " m {p=1} p{print} $0 ~ "finished: " m {p=0}' \
    | grep -viE 'gles|EGL|gfxstream|HWUI' | grep -E 'OnPath|TestRunner|AndroidRuntime|Choreographer|ANR' | cut -c1-360 | sed 's/^/E2ELOG /' | tail -2500
done
[ $R = 0 ] && adb logcat -d 2>/dev/null | grep -E 'OnPath|TestRunner' | grep -viE 'gles|EGL|gfxstream|HWUI' | cut -c1-260 | sed 's/^/E2EALL /' | tail -20000
adb shell ls -la /sdcard/e2e | sed 's/^/E2EPIC /' || true
exit $R
