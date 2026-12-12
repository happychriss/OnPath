package com.onpath.app.e2e

import android.os.SystemClock
import android.util.Log
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.onpath.app.BuildConfig
import com.onpath.app.MainActivity
import com.onpath.app.cells.CellId
import com.onpath.app.cells.CellState
import com.onpath.app.routing.GeoPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.concurrent.ConcurrentHashMap

/**
 * Not a test of the app: measures how long a map area the user asked for takes on a real phone (owner 2026-12-11: „Bei
 * einer fertigen Zelle meist unter einer Sekunde – ist das validiert?“, the threshold of the wait box, `WaitForm`).
 * Per place of a list: the place's map area (z10 cell) is checked on the map server (status only – starts no build);
 * an area not ready there is skipped and logged apart. A ready one is removed from the phone if it is there, then the
 * real app path of a search result runs (`SearchFlow.flyToPlace` → `MapDataFlow.placeSearched`), and the tool records
 * when the area's state first is Requested / Queued / Building / WaitingForWifi / Downloading / Installing / Ready, when it
 * is in the store's installed list (joined), and when the wait window (`mapLoadUi`, polled every 50 ms) is gone. Then two
 * plan points ~3 km apart in that area and the time until the route is computed (not a straight line).
 * Earlier rounds' areas stay on the phone (the store grows like in real use: its size is logged per round).
 * Every number goes to logcat under the tag [TAG] as `ONPATH_MEASURE <set> <cell> <key>=<value> …`;
 * `tools/dev/measure_map_load.sh` runs it and writes the CSV. Skipped unless run with `-e onpathTool 1`. Arguments:
 * `-e measureSet a|b` (the place list), `-e measureSkip N` (start after N places), `-e measureNet <label>` (written into
 * each line), `-e measureMax N` (rounds). Per round also the map cells' own events (download start / finished, join) as `event` lines.
 */
@RunWith(AndroidJUnit4::class)
class MapLoadMeasure : E2EBase() {

    private class Spot(val name: String, val lat: Double, val lon: Double)

    private val setA = listOf(
        Spot("Koeln", 50.9384, 6.9599), Spot("Muenster", 51.9625, 7.6256), Spot("Aachen", 50.7753, 6.0839),
        Spot("Dortmund", 51.5136, 7.4653), Spot("Bielefeld", 52.0302, 8.5325), Spot("Siegen", 50.8748, 8.0243),
        Spot("Muenchen", 48.1372, 11.5756), Spot("Innsbruck", 47.2692, 11.4041), Spot("Verona", 45.4384, 10.9916),
        Spot("Venedig", 45.4408, 12.3155), Spot("Salzburg", 47.8095, 13.0550), Spot("Bozen", 46.4983, 11.3548),
        Spot("Duisburg", 51.4344, 6.7623), Spot("Osnabrueck", 52.2799, 8.0472), Spot("Kassel", 51.3127, 9.4797),
        Spot("Augsburg", 48.3705, 10.8978), Spot("Padua", 45.4064, 11.8768), Spot("Brixen", 46.7151, 11.6566),
    )
    private val setB = listOf(
        Spot("Duesseldorf", 51.2277, 6.7735), Spot("Bonn", 50.7374, 7.0982), Spot("Wuppertal", 51.2562, 7.1508),
        Spot("Paderborn", 51.7189, 8.7575), Spot("Winterberg", 51.1950, 8.5300), Spot("Krefeld", 51.3388, 6.5853),
        Spot("Garmisch", 47.4917, 11.0955), Spot("Trient", 46.0748, 11.1217), Spot("Kufstein", 47.5833, 12.1667),
        Spot("Lienz", 46.8297, 12.7690), Spot("Vicenza", 45.5455, 11.5354), Spot("Rosenheim", 47.8571, 12.1181),
        Spot("Essen", 51.4556, 7.0116), Spot("Arnsberg", 51.3967, 8.0644), Spot("Maastricht", 50.8514, 5.6910),
        Spot("Treviso", 45.6669, 12.2430), Spot("Cortina", 46.5405, 12.1357), Spot("Kempten", 47.7286, 10.3158),
    )

    @Test fun measure() {
        val args = InstrumentationRegistry.getArguments()
        assumeTrue("a tool, not a test: only with -e onpathTool 1", args.getString("onpathTool") == "1")
        assumeTrue("needs a build with the TEST map key", BuildConfig.MAP_SERVER_KEY.isNotEmpty())
        val set = args.getString("measureSet") ?: "a"
        val net = args.getString("measureNet") ?: "wifi"
        val max = args.getString("measureMax")?.toIntOrNull() ?: 10
        val skip = args.getString("measureSkip")?.toIntOrNull() ?: 0
        val spots = (if (set == "b") setB else setA).drop(skip)
        val here = GeoPoint(MERAN_LAT, MERAN_LON)
        val hereCell = CellId.at(here)

        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        ctx.getSharedPreferences("onpath", 0).edit().clear().commit()
        com.onpath.app.data.Prefs(ctx).apply { setupWelcomeSeen = true; vibrationFelt = com.onpath.app.setup.Felt.YES }
        ctx.getSharedPreferences("backup", 0).edit().putBoolean("restoreOffered", true).commit()
        gpsAt(here.lat, here.lon)
        wakeScreen(); dismissSystemDialogs()
        scenario = ActivityScenario.launch(MainActivity::class.java)
        showOverLockScreen(); waitForMap(); dismissSystemDialogs()
        out("start", "build=${BuildConfig.VERSION_NAME} net=$net set=$set here=${hereCell?.id} rd5=${rd5List()}")
        diag("after-launch")
        var mode = com.onpath.app.domain.AppMode.PLAN
        scenario.onActivity { mode = vm(it).tourSession.mode }
        // a search loads maps only in Plan: a tour running on the phone must be ended first (the script says how)
        org.junit.Assert.assertEquals("the app is not in Plan (a tour runs?)", com.onpath.app.domain.AppMode.PLAN, mode)

        // a clean start: every area but the one for here goes (and its region package with it)
        var del = emptyList<CellId>()
        scenario.onActivity { a -> val c = vm(a).cells; del = c.installed.value.map { it.id }.filter { it != hereCell }; c.delete(del, "measure: clean start") }
        if (del.isNotEmpty()) waitUntil("clean start", 120_000) { installedIds().none { it in del } }
        // the map for here (Meran) there and quiet: no job of its own runs into the rounds
        waitUntil("map for here quiet", 6 * 60_000L) { quiet() }

        var rounds = 0
        val seen = HashSet<CellId>()
        for (s in spots) {
            if (rounds >= max) break
            val cell = CellId.at(s.lat, s.lon) ?: continue
            if (cell == hereCell || !seen.add(cell)) continue
            val built: Set<CellId>?
            built = cellsOf().builtOnServer(listOf(cell)) // status only (off the main thread: the test thread)
            if (built == null) { out("skip", "set=$set net=$net place=${s.name} cell=${cell.id} why=status-unknown"); continue }
            if (cell !in built) { out("skip", "set=$set net=$net place=${s.name} cell=${cell.id} why=not-built-on-server"); continue }
            if (cell in installedIds()) {
                scenario.onActivity { vm(it).cells.delete(listOf(cell), "measure: area there before the round") }
                waitUntil("${cell.id} removed", 120_000) { cell !in installedIds() }
            }
            round(set, net, s, cell)
            rounds++
        }
        out("end", "set=$set net=$net rounds=$rounds")
    }

    private fun round(set: String, net: String, s: Spot, cell: CellId) {
        scenario.onActivity { a -> val v = vm(a); v.planEdit.clearPlan(); v.mapData.hideLoadModal() }
        waitUntil("quiet before ${s.name}", 3 * 60_000L) { quiet() }
        val storeBytes = storeBytes()
        val rd5Before = rd5List()
        val firsts = ConcurrentHashMap<String, Long>()
        var gen0 = 0
        scenario.onActivity { gen0 = vm(it).cells.generation.value }
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val t0 = SystemClock.uptimeMillis(); val wall0 = System.currentTimeMillis()
        scope.launch {
            cellsOf().states.collect { m ->
                val st = m[cell] ?: return@collect
                val k = st::class.simpleName ?: "?"
                firsts.putIfAbsent(k, SystemClock.uptimeMillis() - t0)
            }
        }
        scope.launch { cellsOf().installed.collect { l -> if (l.any { it.id == cell }) firsts.putIfAbsent("InstalledList", SystemClock.uptimeMillis() - t0) } }
        scope.launch { cellsOf().generation.collect { g -> if (g > gen0) firsts.putIfAbsent("Generation", SystemClock.uptimeMillis() - t0) } }
        // the user's act: a search result picked (the same path as a tap on a result, without typing)
        val place = com.onpath.app.search.Place(id = "measure-${s.name}", name = s.name, kind = "place", lat = s.lat, lon = s.lon, sub = "town")
        scenario.onActivity { vm(it).searchFlow.flyToPlace(place) }
        var diagDone = false
        var shownAt = -1L; var goneAt = -1L; var joinedAt = -1L; var routingAt = -1L; var sizeB = -1L
        val end = t0 + 10 * 60_000L
        while (SystemClock.uptimeMillis() < end) {
            var ui = false; var joined = false; var routing = true
            scenario.onActivity { a ->
                val v = vm(a); val now = SystemClock.uptimeMillis()
                ui = v.mapData.mapLoadUi(v.cells.states.value, now) != null
                val inst = v.cells.installed.value.firstOrNull { it.id == cell }
                joined = inst != null && v.cells.state(cell) is CellState.Ready && v.cells.generation.value > gen0
                if (inst != null) sizeB = inst.totalBytes
                routing = v.mapData.routingLoading
            }
            val dt = SystemClock.uptimeMillis() - t0
            if (ui && shownAt < 0) shownAt = dt
            if (joined && joinedAt < 0) joinedAt = dt
            if (!routing && routingAt < 0 && dt > 300) routingAt = dt
            if (joinedAt >= 0 && !ui && goneAt < 0 && dt > 300) goneAt = dt
            if (joinedAt >= 0 && goneAt >= 0) break
            if (!diagDone && dt > 5_000) { diagDone = true; if (firsts.isEmpty()) { diag("nothing-after-5s-${s.name}"); shot("nothing-${s.name}"); break } }
            pause(50, "sampling interval")
        }
        scope.cancel()
        val failed = firsts.keys.any { it == "Failed" || it == "Offline" }
        // the route into the area: two points ~3 km apart in it, set once the area is joined
        var routeMs = -1L
        if (joinedAt >= 0) {
            val a = GeoPoint(s.lat, s.lon)
            val b = listOf(GeoPoint(s.lat + 0.02, s.lon + 0.025), GeoPoint(s.lat - 0.02, s.lon - 0.025), GeoPoint(s.lat + 0.02, s.lon - 0.025))
                .firstOrNull { CellId.at(it) == cell } ?: GeoPoint(s.lat - 0.02, s.lon + 0.025)
            val r0 = SystemClock.uptimeMillis()
            scenario.onActivity { vm(it).placeAdd.addPoint(a); vm(it).placeAdd.addPoint(b) }
            val rEnd = r0 + 6 * 60_000L
            while (SystemClock.uptimeMillis() < rEnd) {
                var ok = false
                scenario.onActivity { x -> val v = vm(x); ok = !v.planRun.routing && v.route?.legs?.let { l -> l.isNotEmpty() && l.none { it.straight } } == true }
                if (ok) { routeMs = SystemClock.uptimeMillis() - r0; break }
                pause(50, "sampling interval")
            }
        }
        val phases = listOf("Requested", "Queued", "Building", "WaitingForWifi", "Downloading", "Installing", "Ready", "InstalledList", "Generation", "Failed", "Offline")
            .joinToString(" ") { k -> "${k.lowercase()}=${firsts[k] ?: -1}" }
        out("round", "set=$set net=$net place=${s.name} cell=${cell.id} bytes=$sizeB store_before=$storeBytes $phases " +
            "window_shown=$shownAt joined=$joinedAt window_gone=$goneAt routing_quiet=$routingAt route_after_join=$routeMs " +
            "rd5_before=$rd5Before rd5_after=${rd5List()} failed=$failed")
        // the map cells' own steps in this round (download start / finished / joined, packages too): where the time went
        com.onpath.app.debug.Problems.events().filter { it.area == "cells" && it.time >= wall0 }.sortedBy { it.time }.forEach { e ->
            out("event", "set=$set net=$net cell=${cell.id} t=${e.time - wall0} ${e.message.replace('\n', ' ').take(300)}")
        }
        scenario.onActivity { vm(it).planEdit.clearPlan() }
    }

    private fun cellsOf(): com.onpath.app.cells.MapCells { var c: com.onpath.app.cells.MapCells? = null; scenario.onActivity { c = vm(it).cells }; return c!! }
    private fun installedIds(): Set<CellId> { var s = emptySet<CellId>(); scenario.onActivity { a -> s = vm(a).cells.installed.value.map { it.id }.toSet() }; return s }
    private fun storeBytes(): Long { var n = 0L; scenario.onActivity { a -> n = vm(a).cells.installed.value.sumOf { it.totalBytes } }; return n }
    private fun rd5List(): String = File(dataDir, "segments").listFiles { f -> f.name.endsWith(".rd5") }?.map { it.name.removeSuffix(".rd5") }?.sorted()?.joinToString("+").orEmpty().ifEmpty { "none" }

    /** Nothing loads: no area asked / building / downloading, no routing data on its way. */
    private fun quiet(): Boolean {
        var q = false
        scenario.onActivity { a ->
            val v = vm(a)
            q = v.cells.states.value.values.none { it is CellState.Requested || it is CellState.Queued || it is CellState.Building ||
                it is CellState.Downloading || it is CellState.Installing || it is CellState.Downloaded } &&
                v.cells.removing().isEmpty() && !v.mapData.routingLoading
        }
        return q
    }

    private fun diag(what: String) {
        var d = ""
        scenario.onActivity { a -> val v = vm(a); d = "blocking=${v.blockingMissing.size} downloads=${v.cells.downloadsAvailable} " +
            "states=${v.cells.states.value.size} installed=${v.cells.installed.value.size} modal=${v.mapData.loadModalOpen}" }
        out("diag", "$what $d ${state().replace('\n', ' ')}")
    }

    private fun out(kind: String, line: String) = Log.i(TAG, "ONPATH_MEASURE $kind $line")

    companion object { const val TAG = "ONPATH_MEASURE" }
}
