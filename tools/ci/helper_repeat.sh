#!/usr/bin/env bash
# Helper branch only (never on main): both states built first, then run in turns on the same emulator, the flight's drawn frames in the log.
T=app/src/androidTest/java/com/onpath/app/e2e/FirstMapDownloadE2ETest.kt
build() { ./gradlew --no-daemon -q assembleDebug assembleDebugAndroidTest -Ponpath.e2e=true > /tmp/b.txt 2>&1 || { echo "DIAG build $1 failed"; tail -30 /tmp/b.txt; }
  mkdir -p /tmp/apk/$1; find app/build/outputs/apk -name '*.apk' -exec cp {} /tmp/apk/$1/ \; ; ls /tmp/apk/$1 | sed "s/^/DIAG apk $1 /"; }
L=core/src/main/kotlin/com/onpath/app/cells/CellLoadOrder.kt
cp $T /tmp/T.kt
build own
sed -i 's/return restBytes > 0 \&\& restMs >= minMs.*/return restBytes > 0/' $L
grep -c "return restBytes > 0$" $L | sed 's/^/DIAG forced /'
build real
python3 - <<'P'
p='app/src/main/java/com/onpath/app/ui/search/SearchSession.kt'
s=open(p).read()
a='val built = withContext(Dispatchers.IO) { areas.build(plan) }'
assert s.count(a)==1
s=s.replace(a,"""val built = withContext(Dispatchers.IO) {
                val t = android.os.Process.myTid(); val was = android.os.Process.getThreadPriority(t)
                android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_BACKGROUND)
                try { areas.build(plan) } finally { android.os.Process.setThreadPriority(was) }
            }""")
open(p,'w').write(s)
print("DIAG low 1")
P
build low
git fetch -q --depth 1 origin main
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
  grep -hE "DIAGFLY|Own area first|Joined [0-9]+ region|Skipped [0-9]+ frames|bad_alloc" /tmp/l.txt | tail -9 | cut -c1-2600 | sed 's/^/DIAG   /'
  grep -h " OnPath  *: " /tmp/l.txt | tail -22 | cut -c1-190 | sed 's/^/DIAGCELL /'
}
V=(real base own low); S=${1:-1}
for i in 1 2 3 4; do for k in 0 1 2 3; do one ${V[$(( (k + i + S) % 4 ))]} $(( (S - 1) * 4 + i )); done; done
exit 0
