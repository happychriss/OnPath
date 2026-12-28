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
# A red run says in the job log what failed: e2e_failures.py (method, failure text, the app's log lines).
set -uo pipefail
TESTS="${1:-}"; SHARD="${2:-0}"
RESULTS=app/build/outputs/androidTest-results/connected
mkdir -p e2e-out/results
R=0
adb logcat -G 16M || true # a class takes minutes: its first test must still be there at the end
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
if [ $R != 0 ]; then
  adb logcat -d > e2e-out/logcat.txt || true
  python3 "$(dirname "$0")/e2e_failures.py" e2e-out || true
fi
# probe branch only (never on main): the version in the build, the measured lines and the pictures into the job log
./gradlew --no-daemon -q :app:dependencyInsight --configuration debugRuntimeClasspath --dependency org.maplibre.gl:android-sdk-opengl 2>&1 | sed 's/^/DEP|/' | head -30
adb logcat -d -s ONPATH_EDGES | grep 'EDGE|'
pip install -q pillow >/dev/null 2>&1 || pip install -q --break-system-packages pillow >/dev/null 2>&1
adb pull /sdcard/e2e /tmp/e2e-pics >/dev/null 2>&1
python3 - <<'P'
import glob,base64,io
from PIL import Image
for f in sorted(glob.glob('/tmp/e2e-pics/**/edges-*.png',recursive=True)):
    b=io.BytesIO(); Image.open(f).convert('RGB').save(b,'JPEG',quality=93,subsampling=0)
    d=base64.b64encode(b.getvalue()).decode()
    for i in range(0,len(d),60000): print('PIC|'+f.split('/')[-1]+'|%03d|'%(i//60000)+d[i:i+60000],flush=True)
P
exit $R
