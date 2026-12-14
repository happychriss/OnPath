#!/usr/bin/env bash
# JVM smoke test of BRouterEngine.kt (real Kotlin code, Android Context/AssetManager stubbed).
# Usage: run.sh <segmentsDirContaining_E10_N45.rd5> [workDir]
# Needs a kotlin-compiler-embeddable jar (Gradle's lib dir has one); set GRADLE_LIB if not found.
# Env: KTTEST=<file.kt> runs another test main (default KtTest.kt; ViaTest.kt = via-point tests;
#      SnapTest.kt = plan points moved onto the way; TimeP4Test.kt = route times without / with way attributes; RerouterJvmTest.kt = re-routing while navigating, pass/fail;
#      StopSkipJvmTest.kt = re-routing and the next stop (Hilden bike ride 2026-10-28, needs E5_N50.rd5): via / skip / ask, pass/fail);
#      RerouteStopJvmTest.kt = a re-route never drops a stop without the question (bug G02: Hike Vellau → Gasthof Hochmuth →
#      Leiteralm, 138 walk-offs on the way to the inn, needs E10_N45.rd5, DUMP=1 every case), pass/fail;
#      DetourHintJvmTest.kt = the red line "② macht 4,2 km Umweg" only where the T level causes the detour (Meran, needs
#      E10_N45.rd5, see its header), pass/fail;
#      IslandTest.kt = a point on a way without a connection (Köln Dom, needs E5_N50.rd5) still gets a route, pass/fail;
#      ShortDetourTest.kt = a short trip with a long detour is retried via the midpoint (Hilden bike 0.73 km straight, BRouter
#      2.05 km → ≤ 1.3 km, needs E5_N50.rd5; AB_N=100 JAVA_XMX=1g = A/B on random 0.4–2 km trips, also needs E10_N45.rd5), pass/fail;
#      JVM_TRACE=1 prints the app's trace level (Planner);
#      SpurStopJvmTest.kt = a stop on a path that BRouter's via correction cuts is still visited (TU Dortmund steps, bike,
#      needs E5_N50.rd5; Planner + WaypointSnap.missesMatched + OnPathHints.matched), pass/fail;
#      SpurSpliceJvmTest.kt = the owner's 70.6 km hike (Dortmund → Hilden, needs E5_N50.rd5, JAVA_XMX=1g): the cut stop is
#      routed to only around it and spliced in (Planner.splice) – planner time, length vs the old way, pass/fail;
#      BikeCuesTest.kt = bike junction cues on town routes (Hilden, needs E5_N50.rd5): hints with their ways, cues before / after at 14 / 20 / 25 km/h (DUMP=1 lists every hint);
#      HildenVoiceTest.kt = the owner's Hilden park tour: no cue on the crossing step, no "track" in the park (needs E5_N50.rd5), pass/fail;
#      JogHildenTest.kt = the owner's Hilden bike plan 2026-11-07: the right onto a road 19 m before a left is said, the 18 m
#      crossing piece stays quiet (needs E5_N50.rd5, DUMP=1 also the hike), pass/fail;
#      VoiceTimingTest.kt = five Hilden bike routes ridden at 15 / 20 / 25 km/h with a phone's delays (fix age, speech start):
#      every turn's own "now" heard ≥ 2 s before it (closer turns named as "danach"), none swallowed (needs E5_N50.rd5,
#      DUMP=1 every sentence, CASE=<name prefix>, SPEEDS=15,20), pass/fail;
#      ItterPathTest.kt = bike routes stay on a compacted foot / cycle path (Hilden Itter, needs E5_N50.rd5), pass/fail;
#      TownMiddleJvmTest.kt = a named start beside the way (a town's middle): never „① not reachable“, „only by …“ only when
#      that really gets there (needs E5_N50.rd5), pass/fail;
#      FerryTest.kt = no route over a ferry that does not take bikes / people on foot (RAW_TAP=1, FERRY_CASES=<file>);
#      FerryHintTest.kt = routes over a Rhine ferry show the amber ferry hint (needs E5_N50.rd5), pass/fail;
#      LongFerryTest.kt = the 22.6 km IJsselmeer ferry Enkhuizen ⇄ Stavoren is taken, no 109 km ride around (RAW_TAP=1,
#      needs E5_N50.rd5), pass/fail;
#      HintInventory.kt = candidate route hints (ford, barriers, access, ...) counted on random routes (RAW_TAP=1);
#      SafetyTest.kt = trail safety (SAC / via_ferrata / bike limits) metres per class, SAFETY_TAG=label;
#      CancelLatencyJvmTest.kt = rule 1: from the gate's cancel of a long background leg (München → Verona bike, needs
#      E10_N45.rd5, JAVA_XMX=512m) until the user's route has the router, at several moments of the search, pass/fail;
#      SearchProgressTest.kt = the wait bar within one leg: BRouterEngine.searchProgress polled during the 98 km Ruhr leg, pass/fail;
#      StoredLegsTest.kt = a saved route loaded after a restart takes its legs from the phone's leg store (LegFiles; needs E5_N50.rd5
#      see its header), pass/fail;
#      LongBikeRuhrTest.kt = the owner's ~98 km bike plan Hilden → Nordkirchen: whole plan vs only the new legs per edit
#      (needs E5_N50.rd5, docs/design/long-bike-routes.md); MEMCLASS=<MB> patches BRouter's node-cache limit (default 64);
#      NO_VIA_CORRECTION=1 compiles the engine with BRouter's correctMisplacedViaPoints off (for comparison);
#      TrackToPlanJvm.kt = a GPX track as a plan with few route points (TRACK_GPX=<file>, the file outside the repo);
#      MultiDayTourTest.kt = stage 0 of the multi-day tours: a ~560 km bike tour as a plan, its code size, first routing,
#      map cells along the corridor (docs/design/multi-day-tours.md, see its header); TTP_MAX_CALLS=<n> raises
#      TrackToPlan.MAX_CALLS for a comparison run;
#      GpxCompare.kt = compare with a reference GPX line (another app's plan, a ride; see its header, needs RAW_TAP=1).
#      ASSETS_DIR=<dir with brouter/*.brf + lookups.dat> routes with other profiles (A/B; default: the app's assets);
#      JAVA_XMX=<heap> (default 192m, phone-like); RAW_TAP=1 hands the full BRouter way tags of every found track to
#      RawTap.kt (routing unchanged). Give every parallel run its own workDir: the profiles are copied there (files/).
set -euo pipefail
HERE=$(cd "$(dirname "$0")" && pwd); ROOT=$(cd "$HERE/../../.." && pwd)
SEG=${1:?segments dir}; W=${2:-$(mktemp -d)}
# Prefer the Gradle version the wrapper uses, else the newest installed one (version sort, so 10.x > 9.x).
GV=$(sed -n 's#.*/gradle-\([0-9][0-9.]*\)-\(bin\|all\)\.zip.*#\1#p' "$ROOT/gradle/wrapper/gradle-wrapper.properties")
KCE=$(ls ~/.gradle/wrapper/dists/gradle-"$GV"-*/*/*/lib/kotlin-compiler-embeddable-*.jar 2>/dev/null | tail -1 || true)
[ -n "$KCE" ] || KCE=$(ls ~/.gradle/wrapper/dists/*/*/*/lib/kotlin-compiler-embeddable-*.jar | sort -V | tail -1)
L=${GRADLE_LIB:-$(dirname "$KCE")}
KCP=$(ls $L/kotlin-compiler-embeddable-*.jar $L/kotlin-stdlib-[0-9]*.jar $L/kotlin-reflect-*.jar $L/kotlin-script-runtime-*.jar $L/kotlinx-coroutines-core-jvm-*.jar $L/annotations-*.jar $L/kotlin-daemon-embeddable-*.jar | tr '\n' ':')
STD=$(ls $L/kotlin-stdlib-[0-9]*.jar)
LIBS=$(ls "$ROOT"/app/libs/*.jar | tr '\n' ':')
mkdir -p "$W/stub" "$W/kt"
javac -d "$W/stub" $(find "$HERE/stubs" -name '*.java')
# BRouter's turn instructions are read from its own package (package-private fields): compile next to the jars
LIBS_EARLY=$(ls "$ROOT"/app/libs/*.jar | tr '\n' ':')
javac -cp "$LIBS_EARLY" -d "$W/stub" "$ROOT/app/src/main/java/btools/router/OnPathHints.java"
# the app's Kotlin sources live in :app (app/src/main/java) and :core (core/src/main/kotlin, tools/dev/core_move.py): one
# merged view of symlinks (a file in both: :core wins, it is linked last), so the lists below do not care where a file is
APPSRC="$W/appsrc"; rm -rf "$APPSRC"
for B in app/src/main/java core/src/main/kotlin; do
  [ -d "$ROOT/$B/com/onpath/app" ] || continue
  (cd "$ROOT/$B/com/onpath/app" && find . -name '*.kt') | while read -r F; do mkdir -p "$APPSRC/$(dirname "$F")"; ln -sf "$ROOT/$B/com/onpath/app/$F" "$APPSRC/$F"; done
done
R="$APPSRC/routing"
N="$APPSRC/navigation"; D="$APPSRC/data"
T=${KTTEST:-$HERE/KtTest.kt}; TN=$(basename "$T" .kt)
ASSETS=${ASSETS_DIR:-$ROOT/app/src/main/assets}
sed "s#/home/user/build/routing-test/segments#$SEG#; s#/home/user/build/routing-test/kt-files#$W/files#; s#/home/user/onpath/app/src/main/assets#$ASSETS#; s#@JVMTEST_DIR@#$HERE#" "$T" > "$W/$TN.kt"
cp "$R/BRouterEngine.kt" "$W/BRouterEngine.kt"
EXTRA=()
if [ -n "${RAW_TAP:-}" ]; then
  sed -i 's#^\(\s*\)val els = track.nodes$#&\n\1RawTap.tap(track)#' "$W/BRouterEngine.kt"
  grep -q 'RawTap.tap(track)' "$W/BRouterEngine.kt"
  EXTRA+=("$HERE/RawTap.kt")
fi
if [ -n "${NO_VIA_CORRECTION:-}" ]; then
  sed -i 's#kv\["correctMisplacedViaPoints"\] = "1"#kv["correctMisplacedViaPoints"] = "0"#' "$W/BRouterEngine.kt"
  grep -q 'correctMisplacedViaPoints"\] = "0"' "$W/BRouterEngine.kt"
fi
if [ -n "${MEMCLASS:-}" ]; then
  # BRouter's node cache limit in MB (RoutingContext.memoryclass, default 64) – for the long-route measurements
  sed -i "s#^\(\s*\)rc.keyValues = keyValues(activity, sacLimit)\$#&\n\1rc.memoryclass = $MEMCLASS#" "$W/BRouterEngine.kt"
  grep -q "rc.memoryclass = $MEMCLASS" "$W/BRouterEngine.kt"
fi
cp "$R/TrackToPlan.kt" "$W/TrackToPlan.kt"
if [ -n "${TTP_MAX_CALLS:-}" ]; then
  sed -i "s#const val MAX_CALLS = 60#const val MAX_CALLS = $TTP_MAX_CALLS#" "$W/TrackToPlan.kt"
  grep -q "MAX_CALLS = $TTP_MAX_CALLS" "$W/TrackToPlan.kt"
fi
rm -rf "$W/kt"; mkdir -p "$W/kt"
# the app's texts come from the :strings module (Compose resources): a JVM stand-in with the English texts
python3 "$HERE/strings_stub.py" "$ROOT" "$W/StringsStub.kt" > /dev/null
EXTRA+=("$W/StringsStub.kt" "$W/StringsStubRes.kt")
# EXTRA_KT="<file.kt> …" compiles more sources with the test (e.g. compare/PlannerV3.kt for LegsVsWholeTest.kt, an :app
# file such as data/LegFiles.kt); a :core file there is skipped – all of :core is compiled anyway (below)
for f in ${EXTRA_KT:-}; do case "$(realpath "$f")" in "$ROOT"/core/src/main/kotlin/*) ;; *) EXTRA+=("$f") ;; esac; done
# every :core source (pure Kotlin, no Android) – a file new there needs no change here (the hand-kept list broke when
# PlanWire / PlanGaps / PlanReach … came, 2026-12-07). Not: TrackToPlan.kt (the copy above), debug/ (ProblemsStub.kt
# prints to stderr instead; only SafeLaunch.kt's helpers are pure). gson + coroutines come with Gradle's lib dir, org.json
# (built into Android) from the Gradle cache.
CORE=$(find "$ROOT/core/src/main/kotlin" -name '*.kt' ! -name TrackToPlan.kt \( ! -path '*/app/debug/*' -o -name SafeLaunch.kt \) | sort)
JSON=$(ls ~/.gradle/caches/modules-2/files-2.1/org.json/json/*/*/json-*.jar 2>/dev/null | grep -v sources | sort -V | tail -1)
[ -n "$JSON" ] || { echo "org.json jar missing in ~/.gradle/caches (run any Gradle build of :core once)" >&2; exit 1; }
DEPS="$(ls $L/gson-*.jar | tail -1):$(ls $L/kotlinx-coroutines-core-jvm-*.jar | tail -1):$JSON"
java -cp "$KCP" org.jetbrains.kotlin.cli.jvm.K2JVMCompiler -no-stdlib -no-reflect -jvm-target 17 \
  -cp "$STD:$W/stub:$LIBS:$DEPS" -d "$W/kt" $CORE "$W/BRouterEngine.kt" "$W/TrackToPlan.kt" \
  "$HERE/ProblemsStub.kt" ${EXTRA[@]+"${EXTRA[@]}"} "$W/$TN.kt"
java -Xmx${JAVA_XMX:-192m} -cp "$STD:$W/stub:$LIBS:$DEPS:$W/kt" "${TN}Kt"
