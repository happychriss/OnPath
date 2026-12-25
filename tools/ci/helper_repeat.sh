#!/usr/bin/env bash
# Helper branch only (never on main): the first-map test N times on this code, then on the base, reasons in the log.
run() { # name, times
  for i in $(seq 1 "$2"); do
    adb logcat -c; ok=green
    ./gradlew --no-daemon -q connectedDebugAndroidTest -Ponpath.e2e=true -Pandroid.testInstrumentationRunnerArguments.class=com.onpath.app.e2e.FirstMapDownloadE2ETest > /tmp/g.txt 2>&1 || ok=RED
    adb logcat -d > /tmp/l.txt
    echo "DIAG $1 #$i $ok"
    grep -h "map for here: ready" /tmp/l.txt | cut -c1-230 | sed 's/^/DIAG   /'
    [ $ok = RED ] && { python3 - <<'PY'
import glob, xml.etree.ElementTree as E
for f in glob.glob('app/build/outputs/androidTest-results/connected/**/*.xml', recursive=True):
    for c in E.parse(f).getroot().iter('testcase'):
        for x in c.findall('failure'): print('DIAG   why:', x.text[:300].replace('\n',' '))
PY
      grep -h " OnPath  *: " /tmp/l.txt | tail -28 | cut -c1-200 | sed 's/^/DIAGCELL /'; }
  done
}
run new 6
git fetch -q --depth 1 origin claude/project-thread-dt6lv3
git checkout -q FETCH_HEAD -- app core state strings && git rm -q --cached app/src/main/java/com/onpath/app/ui/RoutePost.kt app/src/main/java/com/onpath/app/ui/OwnFirstWait.kt core/src/main/kotlin/com/onpath/app/cells/CellState.kt
rm -f app/src/main/java/com/onpath/app/ui/RoutePost.kt app/src/main/java/com/onpath/app/ui/OwnFirstWait.kt core/src/main/kotlin/com/onpath/app/cells/CellState.kt
run base 6
exit 0
