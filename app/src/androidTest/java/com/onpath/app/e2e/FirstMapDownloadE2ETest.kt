package com.onpath.app.e2e

import android.os.SystemClock
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import com.onpath.app.BuildConfig
import com.onpath.app.MainActivity
import com.onpath.app.cells.CellId
import com.onpath.app.cells.CellState
import com.onpath.app.cells.label
import com.onpath.app.debug.Problems
import com.onpath.app.domain.FarView
import com.onpath.app.routing.GeoPoint
import com.onpath.app.ui.MapLoadUi
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * CORE FEATURE "the first map on a fresh install" end to end, with the real TEST map server: no map package, no map
 * area, no routing data on the phone; the position is in Meran; the app starts → the map for here loads from the server
 * and is joined into the map, its wait window's ONE bar (owner 2026-11-19: never back, never standing) is sampled every
 * 250 ms, the routing data loads by itself and a short plan routes. Nothing in the problem list.
 *
 * Downloads real map areas, so it needs a build WITH the TEST map key (`ONPATH_MAP_KEY_TEST` / `onpath.mapKey.test`):
 * without one it is skipped – the normal E2E runs have no key. On GitHub its own job in e2e.yml builds with the key and
 * the world overview and runs only this class.
 */
@RunWith(AndroidJUnit4::class)
class FirstMapDownloadE2ETest : E2EBase() {

    private val meran = GeoPoint(MERAN_LAT, MERAN_LON)

    private var trail0 = ""
    private class Sample(val atMs: Long, val ui: MapLoadUi?, val sign: Boolean, val own: CellState, val generation: Int, val zoom: Double)

    @Test fun freshInstallLoadsTheMapForHereJoinsItAndRoutes() {
        assumeTrue("needs a build with the TEST map key (ONPATH_MAP_KEY_TEST) – downloads real map areas",
            BuildConfig.MAP_SERVER_KEY.isNotEmpty())
        val own = CellId.at(meran) ?: error("no map area at Meran")

        // a fresh install, through the app's own folders (never uninstall / pm clear): no map package, no map area, no routing data
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        ctx.getSharedPreferences("onpath", 0).edit().clear().commit()
        com.onpath.app.data.Prefs(ctx).apply { setupWelcomeSeen = true; vibrationFelt = com.onpath.app.setup.Felt.YES }
        ctx.getSharedPreferences("backup", 0).edit().putBoolean("restoreOffered", true).commit()
        dataDir.deleteRecursively(); dataDir.mkdirs()
        Problems.clear()
        gpsAt(meran.lat, meran.lon); networkPositionAt(meran.lat, meran.lon)
        wakeScreen()
        dismissSystemDialogs()
        val t0 = SystemClock.uptimeMillis()
        scenario = ActivityScenario.launch(MainActivity::class.java)
        showOverLockScreen()

        var blocking = true
        var gen0 = -1
        scenario.onActivity { a -> vm(a).let { blocking = it.blockingMissing.isNotEmpty(); gen0 = it.cells.generation.value } }
        if (blocking) { shot("missing-data"); fail("the missing-data screen shows: this build has no world overview (onpath.overviewAssets) – ${state()}") }
        var installed0 = -1
        scenario.onActivity { installed0 = vm(it).cells.installed.value.size }
        assertTrue("a fresh install has no map area yet ($installed0)", installed0 == 0)

        // the map for here: sampled every 250 ms until the area is there and joined (generation advanced)
        val samples = ArrayList<Sample>()
        var asked = false
        var shotFirst = false
        var shotHalf = false
        val end = t0 + 6 * 60_000L
        var tick = 0
        while (true) {
            // a GPS fix every second, like a real receiver: the one set before the start reaches the app only as an
            // old fix, and the map for here waits for a fresh one ("Waiting for GPS for the detailed map")
            if (tick++ % 4 == 0) device.executeShellCommand(
                "cmd location providers set-test-provider-location gps --location ${meran.lat},${meran.lon} --accuracy 4")
            watchFrames()
            var s: Sample? = null
            scenario.onActivity { a ->
                val v = vm(a)
                // the very first place is never asked, also when the server must build it first (Chriss 2026-11-29 22:28)
                if (v.mapData.hereAsk != null) asked = true
                val now = SystemClock.uptimeMillis()
                val states = v.cells.states.value
                val st = states[own] ?: if (v.cells.installed.value.any { it.id == own }) CellState.Ready("") else CellState.None
                s = Sample(now - t0, v.mapData.mapLoadUi(states, now), v.mapData.backgroundDownloadUi(states) != null, st,
                    v.cells.generation.value, mapView(a)?.let { zoomOf(it) } ?: 0.0)
            }
            val x = s!!
            samples += x
            x.ui?.let { ui ->
                if (ui.kind == MapLoadUi.Kind.FAILED) { shot("failed"); fail("the first map failed: ${ui.reason} – ${trail(samples)}; ${state()}") }
                if (!shotFirst) { shotFirst = true; shot("window-${ui.percent}") }
                if (!shotHalf && ui.percent >= 50) { shotHalf = true; shot("window-${ui.percent}") }
            }
            if (x.own is CellState.Ready && x.generation > gen0 && x.ui == null) break
            if (SystemClock.uptimeMillis() > end) {
                shot("timeout")
                fail("the map for here not there within 6 min: own area ${x.own.label()}, generation $gen0 → ${x.generation} – ${trail(samples)}; ${state()}")
            }
            pause(250, "sampling interval of the wait window's percent")
        }
        val readyMs = samples.last().atMs
        trail0 = trail(samples)
        run {
            val out = ArrayList<String>()
            out += "first map: joined at ${samples.first { it.own is CellState.Ready }.atMs}, window gone at ${samples.last().atMs}"
            out += measure("Wolkenstein, animations off", GeoPoint(46.5553, 11.7601))
            out += measure("Trento, animations off", GeoPoint(46.07, 11.12))
            device.executeShellCommand("settings put global animator_duration_scale 1")
            waitUntil("animations on") { android.animation.ValueAnimator.areAnimatorsEnabled() }
            out += measure("Bruneck, animations on", GeoPoint(46.7960, 11.9360))
            val ev = Problems.events().filter { it.area in setOf("rest", "map") }.reversed(); val e0 = System.currentTimeMillis() - SystemClock.uptimeMillis()
            fail("MEASURED\n" + out.joinToString("\n") + "\n" + ev.joinToString("\n") { "E ${it.time - e0} ${it.area} ${it.message.take(90)}" }.takeLast(50_000))
        }
        // no detailed map yet: the place from farther away (coast, place names); it is there: the normal zoom, by itself (FarView)
        val far = samples.filter { it.own !is CellState.Ready }.map { it.zoom }
        assertTrue("while the map was missing the camera never stood at the far view: $far", far.lastOrNull()?.let { kotlin.math.abs(it - FarView.ZOOM) < 0.1 } == true)
        var zoom = 0.0
        waitUntil("the map goes to the normal zoom once its detailed map is there", 15_000L, onTimeout = { shot("still-far"); "zoom $zoom" }) {
            onMap { m -> zoom = m.cameraPosition.zoom }
            zoom > FarView.POSITION_ZOOM - 0.1
        }
        assertMapDrawn()
        shot("map-ready")

        assertTrue("the very first place was asked about", !asked)
        // the wait window (form A) showed, its ONE bar never went back and never stood longer than 15 s
        val shown = samples.filter { it.ui != null }
        assertTrue("the first-map wait window never showed (sign beside: ${samples.any { it.sign }}) – ${trail(samples)}", shown.isNotEmpty())
        val back = shown.zipWithNext().firstOrNull { (a, b) -> b.ui!!.percent < a.ui!!.percent }
        assertTrue("the percent went back: ${back?.let { (a, b) -> "${a.ui!!.percent} → ${b.ui!!.percent} at ${b.atMs} ms" }} – ${trail(samples)}", back == null)
        val stood = longestStand(shown)
        assertTrue("the percent stood ${stood / 1000} s (≤ 15 s) – ${trail(samples)}", stood <= 15_000)
        android.util.Log.i("FirstMapDownloadE2E", "map for here: ready after ${readyMs / 1000.0} s (asked: $asked), window " +
            "${shown.first().atMs}–${shown.last().atMs} ms, percent ${shown.first().ui!!.percent}→${shown.last().ui!!.percent}, " +
            "longest stand ${stood} ms, late ${shown.any { it.ui!!.late }}; ${trail(samples)}")

        // the routing data loads by itself (our server) – part of the map for here
        val rd5 = File(dataDir, "segments/E10_N45.rd5")
        waitUntil("routing data for Meran loaded", 5 * 60_000L, onTimeout = { shot("no-routing-data"); state() }) {
            var loading = true
            scenario.onActivity { loading = vm(it).mapData.routingLoading }
            rd5.isFile && rd5.length() > 1_000_000 && !loading
        }
        android.util.Log.i("FirstMapDownloadE2E", "routing data there after ${(SystemClock.uptimeMillis() - t0) / 1000.0} s")

        // a short plan in the area routes along the ways (not a straight line)
        // (set through the app's own step: a hold on the real map can land on a path or a symbol, which is not this test's subject)
        val to = GeoPoint(46.6680, 11.1610) // ~800 m west, in the same map area
        assertTrue("the plan's end in the loaded map area", CellId.at(to) == own)
        scenario.onActivity { vm(it).placeAdd.addPoint(meran); vm(it).placeAdd.addPoint(to) }
        waitUntil("two plan points") { waypointCount() == 2 }
        waitNoLoadModal(6 * 60_000L)
        waitUntil("a short plan routes", 2 * 60_000L, onTimeout = { shot("no-route"); state() }) {
            var ok = false
            scenario.onActivity { a -> val v = vm(a); ok = !v.planRun.routing && v.route?.legs?.let { l -> l.isNotEmpty() && l.none { it.straight } } == true }
            ok
        }
        shot("planned")

        // „OK“ in the loading window only hides it: the map loads on (Chriss 2026-11-29 22:10; Pixel 7
        // 2026-11-30 01:34: after it nothing came any more, also with a network)
        val trento = GeoPoint(46.0700, 11.1200)
        val there = CellId.at(trento)!!
        val own0 = pictures() // MapLibre's own (logo, compass)
        scenario.onActivity { a -> vm(a).planEdit.clearPlan(); vm(a).placeAdd.addPoint(trento) }
        fun window(): MapLoadUi? { var u: MapLoadUi? = null; scenario.onActivity { a -> val v = vm(a); u = v.mapData.mapLoadUi(v.cells.states.value, SystemClock.uptimeMillis()) }; return u }
        fun thereState(): CellState { var s: CellState = CellState.None; scenario.onActivity { a -> s = vm(a).cells.state(there) }; return s }
        waitUntil("the loading window for the second area", 20_000L, onTimeout = { shot("no-second-window"); state() }) { window() != null }
        scenario.onActivity { vm(it).mapData.cancelLoadModal() }
        assertTrue("OK closes the window", window() == null)
        waitUntil("the second area loads on after OK", 5 * 60_000L, onTimeout = { shot("second-area-stopped"); "state ${thereState().label()}; ${state()}" }) { thereState() is CellState.Ready }
        // the map store it came with: its neighbours are joined after it (owner 2026-12-25), each join a newer one
        var withArea = "?"
        scenario.onActivity { a -> withArea = vm(a).dataFiles.mapDir().name }
        // from here with the system's animations on (the job turns them off; not during the load: they keep the software
        // renderer busy): the style with the new area, asked 2 s after the join, comes in softly, and the far flight below
        device.executeShellCommand("settings put global animator_duration_scale 1")
        waitUntil("animations on") { android.animation.ValueAnimator.areAnimatorsEnabled() }
        assertTrue("the window stays away", window() == null)
        // the still picture over the new style never keeps the new map back, and it goes
        waitUntil("the map shows the second area, the picture gone", 30_000L, onTimeout = { shot("second-area-not-shown"); "pictures ${pictures()}; ${state()}" }) {
            var shown = false
            onMap { m -> shown = Regex("g\\d{6}").findAll(m.style?.json.orEmpty()).any { it.value >= withArea } }
            shown && pictures() == own0
        }
        shot("second-area-there")

        foundPlacesMenuComesWithItsMap()

        farFlightShowsOnlyTheOverviewThenTheDetails()

        // "perf" (MainStall: the main thread blocked at a frame) is the emulator's speed, not the first map: GitHub's
        // software-rendered emulator stalls on the plan sheet's first frames (first run of the job, 2026-11-20)
        assertMapDrawn()
        aLostFrameIsDrawnAgain()
        val bad = mapProblems()
        assertTrue("problems on the first map: ${bad.joinToString(" | ") { "${it.level} ${it.area}: ${it.message}" }}", bad.isEmpty())
    }

    /**
     * A place found where the map is not on the phone (Chriss 2026-12-30: at 100 % the menu came first, then it hopped, then the map
     * was there): its menu comes once the map store with the area is on the map, at the normal zoom, the wait window gone – and the
     * pin it stands at does not move any more.
     */
    private fun foundPlacesMenuComesWithItsMap() {
        val at = GeoPoint(46.5553, 11.7601)
        val area = CellId.at(at)!!
        waitUntil("nothing loads any more beside the second area", 5 * 60_000L, onTimeout = { state() }) {
            var busy = true
            scenario.onActivity { a -> busy = vm(a).cells.states.value.values.any(com.onpath.app.cells.MapLoadService::loading) || vm(a).mapData.routingLoading }
            !busy
        }
        onMap { m -> mapOf = m }
        val course = ArrayList<String>()
        var joinedAt = -1L; var store = ""; var openAt = -1L; var pinY = 0f; var menu = false; var y = 0f; var zoom = 0.0; var style = ""; var window = false
        fun look() {
            var now = ""
            scenario.onActivity { a ->
                val v = vm(a)
                if (joinedAt < 0 && v.cells.installed.value.any { it.id == area }) { joinedAt = SystemClock.uptimeMillis(); store = v.dataFiles.mapDir().name }
                menu = v.placeMenus.poiMenu != null
                window = v.mapData.loadWindowShown
                mapOf?.let { m ->
                    zoom = m.cameraPosition.zoom
                    style = Regex("g\\d{6}").find(m.style?.json.orEmpty())?.value.orEmpty()
                    y = m.projection.toScreenLocation(org.maplibre.android.geometry.LatLng(at.lat, at.lon)).y
                }
                now = "store=$store style=$style zoom=${"%.1f".format(java.util.Locale.ROOT, zoom)} window=$window menu=$menu y=${y.toInt()}"
            }
            if (course.lastOrNull()?.substringAfter(' ') != now) course += "${if (joinedAt < 0) "-" else "${SystemClock.uptimeMillis() - joinedAt}ms"} $now"
        }
        fun said() = "since the area was joined: ${course.takeLast(40)}"
        scenario.onActivity { a -> vm(a).searchFlow.pickSearchResult(com.onpath.app.search.Place("e2e", "Wolkenstein", "place", at.lat, at.lon, sub = "village")) }
        waitUntil("the found place's menu", 6 * 60_000L, onTimeout = { shot("no-place-menu"); "${said()}; ${state()}" }) { look(); menu }
        openAt = SystemClock.uptimeMillis(); pinY = y
        assertTrue("the menu came before the area was there – ${said()}", joinedAt >= 0)
        assertTrue("the menu stands beside the wait window – ${said()}", !window)
        // the emulator's software renderer may need longer than the window waits for the drawn map: then the menu comes without it
        if (openAt - joinedAt < com.onpath.app.ui.MapReadyHold.MAX_MS) {
            assertTrue("the menu came before the map of the place – ${said()}", style >= store && zoom > 13.9)
            var roads = 0
            onMap { m -> roads = m.queryRenderedFeatures(android.graphics.RectF(0f, 0f, m.width, m.height),
                *m.style!!.layers.map { it.id }.filter { it.startsWith("road") }.toTypedArray()).size }
            assertTrue("the map counted as drawn without its roads – ${said()}", roads > 0)
            while (SystemClock.uptimeMillis() - openAt < 4_000) {
                look()
                assertTrue("the menu's pin moved from ${pinY.toInt()} – ${said()}", kotlin.math.abs(y - pinY) < 8)
                pause(100, "sampling the pin under its open menu")
            }
        }
        android.util.Log.i("FirstMapDownloadE2E", "found place: menu ${openAt - joinedAt} ms after the area was joined; ${said()}")
        shot("place-menu")
        val ev = Problems.events().filter { it.area in setOf("rest", "map", "cells", "plan") }.reversed(); val e0 = ev.firstOrNull()?.time ?: 0L
        val first = "FIRST MAP ${trail0}"
        fail("MEASURED menu ${openAt - joinedAt} ms after the join; ${said()}; $first; EVENTS " + ev.joinToString(" | ") { "${it.time - e0} ${it.area} ${it.message.take(90)}" }.takeLast(45_000))
        scenario.onActivity { a -> vm(a).placeMenus.closeMapOverlays("test") }
    }

    private fun measure(name: String, at: GeoPoint): List<String> {
        val area = CellId.at(at)!!
        waitUntil("nothing loads", 5 * 60_000L) { var b = true; scenario.onActivity { a -> b = vm(a).cells.states.value.values.any(com.onpath.app.cells.MapLoadService::loading) || vm(a).mapData.routingLoading }; !b }
        scenario.onActivity { a -> vm(a).placeMenus.closeMapOverlays("test"); vm(a).searchFlow.pickSearchResult(com.onpath.app.search.Place("m$name", name, "place", at.lat, at.lon, sub = "village")) }
        var joined = -1L; var held = -1L; var heldEnd = -1L; var boxEnd = -1L; var menu = -1L
        val end = SystemClock.uptimeMillis() + 4 * 60_000L
        while (menu < 0 && SystemClock.uptimeMillis() < end) {
            scenario.onActivity { a ->
                val v = vm(a); val n = SystemClock.uptimeMillis()
                if (joined < 0 && v.cells.installed.value.any { it.id == area }) joined = n
                if (held < 0 && v.mapData.drawing) held = n
                if (held >= 0 && heldEnd < 0 && !v.mapData.drawing) heldEnd = n
                if (heldEnd >= 0 && boxEnd < 0 && !v.mapData.loadWindowShown) boxEnd = n
                if (v.placeMenus.poiMenu != null) menu = n
            }
            pause(50, "sampling")
        }
        return listOf("$name: joined $joined, hold +${held - joined}, hold ends +${heldEnd - joined}, box gone +${boxEnd - joined}, menu +${menu - joined}")
    }

    /** Pictures over the map: MapLibre's own and a StillPicture. */
    private fun pictures(): Int { var n = 0; scenario.onActivity { a -> mapView(a)?.let { v -> n = (0 until v.childCount).count { v.getChildAt(it).javaClass == android.widget.ImageView::class.java } } }; return n }

    /**
     * A far flight: on the way no detailed map, at the end all of it (FlightLook, owner 2026-12-25). The flight runs by the clock: when
     * the emulator draws nothing in its first two seconds, the camera is never seen above zoom 10 and the detailed map stays. A red
     * check says so ([course]): every camera move since the start, what is away, and the words on the screen.
     */
    private fun farFlightShowsOnlyTheOverviewThenTheDetails() {
        val moves = java.util.Collections.synchronizedList(ArrayList<String>())
        var t0 = SystemClock.uptimeMillis()
        val onMove = org.maplibre.android.maps.MapLibreMap.OnCameraMoveListener {
            mapOf?.let { m -> moves += "${SystemClock.uptimeMillis() - t0}:${"%.1f".format(java.util.Locale.ROOT, m.cameraPosition.zoom)}" } }
        fun course(): String {
            var layers = ""
            onMap { m -> m.style?.layers.orEmpty().let { l -> layers = "${l.count { it.minZoom > 20f }} of ${l.size} layers away" } }
            val words = device.findObjects(By.text(java.util.regex.Pattern.compile(".+"))).mapNotNull { o -> runCatching { o.text }.getOrNull() } // expected: a word gone meanwhile
            return "camera moves (ms:zoom) ${moves.toList()}; $layers; on the screen $words"
        }
        try {
            fun roads(): Float { var z = -1f; onMap { m -> z = m.style?.getLayer("road-motorway")?.minZoom ?: -1f }; return z }
            val before = roads()
            val still = pictures()
            var low = 99.0
            val far = GeoPoint(27.26, 33.81)
            onMap { m -> mapOf = m; m.addOnCameraMoveListener(onMove) }
            t0 = SystemClock.uptimeMillis()
            scenario.onActivity { it.let(::vm).events.add(com.onpath.app.ui.UiEvent.CenterOn(far, 14.0)) }
            waitUntil("on the way only the overview", 6_000L, onTimeout = { shot("flight-details"); "roads from zoom ${roads()}; ${course()}" }) {
                onMap { m -> low = minOf(low, m.cameraPosition.zoom) }
                roads() > 20f
            }
            waitUntil("arrived", 10_000L, onTimeout = { shot("flight-not-there"); "lowest zoom $low; ${course()}" }) {
                var there = false
                onMap { m -> low = minOf(low, m.cameraPosition.zoom); there = kotlin.math.abs(m.cameraPosition.target!!.latitude - far.lat) < 0.01 && m.cameraPosition.zoom > 13.9 }
                there
            }
            assertTrue("the flight goes out and in again (lowest zoom $low; ${course()})", low < 8)
            waitUntil("the detailed map back, the picture gone", 6_000L, onTimeout = { shot("flight-no-details"); "roads from zoom ${roads()}, pictures ${pictures()}; ${course()}" }) {
                roads() == before && pictures() == still
            }
        } finally {
            onMap { m -> m.removeOnCameraMoveListener(onMove) }
            device.executeShellCommand("settings put global animator_duration_scale 0")
        }
    }

    private var mapOf: org.maplibre.android.maps.MapLibreMap? = null
    /** The camera's zoom now (main thread); null before the map is there. */
    private fun zoomOf(v: org.maplibre.android.maps.MapView): Double? {
        if (mapOf == null) v.getMapAsync { mapOf = it }
        return mapOf?.cameraPosition?.zoom
    }

    /** Longest time the bar stood at one percent while it was not paused (offline / waiting for Wi-Fi stands on purpose). */
    private fun longestStand(shown: List<Sample>): Long {
        var longest = 0L
        var since: Sample? = null
        for (s in shown) {
            val ui = s.ui!!
            if (ui.paused) { since = null; continue }
            val start = since
            if (start == null || start.ui!!.percent != ui.percent) since = s
            else longest = maxOf(longest, s.atMs - start.atMs)
        }
        return longest
    }

    /** The samples where something changed (percent, kind, own area's state), for the messages and the log. */
    private fun trail(samples: List<Sample>): String = samples.filterIndexed { i, s ->
        val p = samples.getOrNull(i - 1)
        p == null || p.ui?.percent != s.ui?.percent || p.ui?.kind != s.ui?.kind || p.own.label() != s.own.label() || p.sign != s.sign
    }.takeLast(60).joinToString(" ") { s ->
        "${s.atMs / 100 / 10.0}s:${s.ui?.let { "${it.kind.name.lowercase()}${it.percent}%" } ?: "-"}${if (s.sign) "+sign" else ""}/${s.own.label()}"
    }
}
