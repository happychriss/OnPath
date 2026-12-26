#!/usr/bin/env bash
# Helper branch only (never on main): both states built first, then run in turns on the same emulator, the flight's drawn frames in the log.
T=app/src/androidTest/java/com/onpath/app/e2e/FirstMapDownloadE2ETest.kt
build() { ./gradlew --no-daemon -q assembleDebug assembleDebugAndroidTest -Ponpath.e2e=true > /tmp/b.txt 2>&1 || { echo "DIAG build $1 failed"; tail -30 /tmp/b.txt; }
  mkdir -p /tmp/apk/$1; find app/build/outputs/apk -name '*.apk' -exec cp {} /tmp/apk/$1/ \; ; ls /tmp/apk/$1 | sed "s/^/DIAG apk $1 /"; }
build new
python3 - <<'P'
p='app/src/main/java/com/onpath/app/ui/search/SearchSession.kt'
s=open(p).read()
a='val built = withContext(Dispatchers.IO) { areas.build(plan) }'
assert s.count(a)==1
s=s.replace(a,"""val built = withContext(Dispatchers.IO) {
                val t = android.os.Process.myTid(); val was = android.os.Process.getThreadPriority(t)
                if (cur != null) android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_BACKGROUND)
                try { areas.build(plan) } finally { android.os.Process.setThreadPriority(was) }
            }""")
open(p,'w').write(s)
P
build fix
cp $T /tmp/T.kt
git fetch -q --depth 1 origin claude/project-thread-dt6lv3
git checkout -q FETCH_HEAD -- app core state strings
rm -f app/src/main/java/com/onpath/app/ui/RoutePost.kt app/src/main/java/com/onpath/app/ui/OwnFirstWait.kt core/src/main/kotlin/com/onpath/app/cells/CellState.kt
cp /tmp/T.kt $T
build base
one() {
  for p in $(adb shell pm list packages | tr -d '\r' | grep onpath | cut -d: -f2); do adb uninstall "$p" > /dev/null; done
  for a in /tmp/apk/$1/*.apk; do adb install -r -t "$a" > /dev/null; done
  adb logcat -c
  I=$(adb shell pm list instrumentation | tr -d '\r' | grep onpath | head -1 | sed 's/instrumentation:\([^ ]*\).*/\1/')
  timeout 200 adb shell am instrument -w -e class com.onpath.app.e2e.FirstMapDownloadE2ETest "$I" > /tmp/g.txt 2>&1
  adb logcat -d > /tmp/l.txt
  if grep -q "^OK (" /tmp/g.txt; then echo "DIAG $1 #$2 green"; else echo "DIAG $1 #$2 RED"; grep -m3 -E "Error|Exception|FAIL" /tmp/g.txt | cut -c1-400 | sed 's/^/DIAG   why: /'; fi
  grep -hE "DIAGFLY|MainStall|Skipped [0-9]+ frames|bad_alloc" /tmp/l.txt | tail -9 | cut -c1-2600 | sed 's/^/DIAG   /'
  grep -h " OnPath  *: " /tmp/l.txt | tail -22 | cut -c1-190 | sed 's/^/DIAGCELL /'
}
for i in $(seq 1 11); do case $((i % 3)) in 0) O="new base fix";; 1) O="base fix new";; 2) O="fix new base";; esac; for v in $O; do one $v $i; done; done
exit 0
