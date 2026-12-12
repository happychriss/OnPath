package com.onpath.app.e2e

import android.app.Instrumentation
import android.content.Intent
import android.content.IntentFilter
import android.net.Uri
import android.util.Log
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import com.onpath.app.data.Geo
import com.onpath.app.data.LastActivity
import com.onpath.app.debug.Problems
import com.onpath.app.domain.AppMode
import com.onpath.app.domain.PlanGaps
import com.onpath.app.routing.Activity
import com.onpath.app.routing.GeoPoint
import com.onpath.app.ui.AppViewModel
import com.onpath.app.ui.plan.PlanGapLine
import com.onpath.strings.Res
import com.onpath.strings.Txt
import com.onpath.strings.activity_group_bike
import com.onpath.strings.plan_activity_chip_desc
import com.onpath.strings.plan_add_as_stop
import com.onpath.strings.plan_make_destination
import com.onpath.strings.plan_open_google_maps
import com.onpath.strings.plan_point_destination
import com.onpath.strings.plan_start_here
import com.onpath.strings.poi_open_google
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.geometry.LatLngBounds
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.regex.Pattern

/**
 * The steps of a restless round in Plan (H5 „wilder Rumklick im Plan-Modus“, owner Chriss 2026-12-11), each a function
 * on its own so a longer flow can take them in order: [planStart] (app + bike + the start by a hold in Meran),
 * [noWayGoal], [poiToGoogleMapsAndBack], [poiAsStop], [sharedPlaceIntoRoute], [nothingLost]. Real taps and holds; the
 * view model is read only to wait and to check. Each step ends with one line `ONPATH_STEP <name> ok` in the log.
 */
class PlanTapSteps(private val h: E2EBase.Hands) {
    /** A POI the steps tap and hold: its id / name as the map's POI layer [layer] carries them. */
    data class Poi(val id: String, val name: String, val lat: Double, val lon: Double, val layer: String) {
        val at: GeoPoint get() = GeoPoint(lat, lon)
    }

    /** Where the finger set the start ([SNAP_M]: a free start is later snapped onto its way) and the settled goal. */
    var start: GeoPoint? = null
    var goal: GeoPoint? = null
    /** The POI [poiAsStop] took (nothingLost checks it). */
    var poi: Poi = FAKE_POI
    /** Where [sharedPlaceIntoRoute] shared a place. */
    var shared: GeoPoint = SHARED

    // E2EBase's helpers, through [h]
    private val device get() = h.device
    private val realRouting get() = h.realRouting
    private fun shot(name: String) = h.shot(name)
    private fun hold(x: Float, y: Float, ms: Int = 900, takeAddMenu: Boolean = true) = h.hold(x, y, ms, takeAddMenu)
    private fun press(x: Float, y: Float, ms: Int) = h.press(x, y, ms)
    private fun clickText(text: String) = h.clickText(text)
    private fun findFresh(s: androidx.test.uiautomator.BySelector, timeoutMs: Long) = h.findFresh(s, timeoutMs)
    private fun drawnPoiSymbol(id: String, lat: Double, lon: Double, layer: String) = h.drawnPoiSymbol(id, lat, lon, layer)
    private fun waitUntil(what: String, timeoutMs: Long = 10_000, onTimeout: () -> String = { "" }, cond: () -> Boolean) = h.waitUntil(what, timeoutMs, onTimeout, cond)
    private fun pause(ms: Long, why: String) = h.pause(ms, why)
    private fun state() = h.state()
    private fun seenDescriptions() = h.seenDescriptions()
    private fun waypointCount() = h.waypointCount()
    private fun mapSize() = h.mapSize()
    private fun onMap(block: (org.maplibre.android.maps.MapLibreMap) -> Unit) = h.onMap(block)
    private val goalWord: String get() = Txt.s(Res.string.plan_point_destination)

    /** An Android emulator (ranchu / goldfish, ro.kernel.qemu), not a real phone. */
    fun onEmulator(): Boolean = android.os.Build.HARDWARE in setOf("ranchu", "goldfish") ||
        device.executeShellCommand("getprop ro.kernel.qemu").trim() == "1"

    private fun stepOk(name: String) = Log.i("ONPATH_STEP", "$name ok")

    /** A fresh app in Plan with the one POI near Meran; bike touring chosen in the picker; the start by a hold in Meran. */
    fun planStart() {
        h.launch(extraData = { dir -> java.io.File(dir, "pois.geojson").writeText(POIS) })
        assertEquals("the app opens in Plan", AppMode.PLAN, read { it.tourSession.mode })
        Problems.clear()
        startByHold(START)
        stepOk("planStart")
    }

    /** In Plan with an empty plan: bike touring chosen in the picker, the start by a hold at [at]. */
    fun startByHold(where: GeoPoint) {
        chooseBikeTouring()
        shot("1-bike")
        val at = onOpenMap(where, 15.0)
        hold(at.first, at.second)
        clickText(Txt.s(Res.string.plan_start_here))
        waitFor("the start by a hold") { waypointCount() == 1 }
        start = point(0)
        assertTrue("the start is where the finger was ($start, held at $where)", Geo.distance(start!!, where) < 150)
        shot("2-start")
    }

    /**
     * The goal by a hold on the Ortler summit (no way for bikes, web/app/test/noway-smoke.mjs): the last leg is drawn red
     * dashed (planned-straight, c = [PlanGapLine.NO_WAY_COLOR]) and the plan sheet's red line names the goal.
     */
    /** [expectedMs] (the full suite): the map and route waits red only when the loading stalls 30 s or after [routeTimeoutMs]. */
    fun noWayGoal(ortler: GeoPoint = ORTLER, routeTimeoutMs: Long = 180_000, expectedMs: Long? = null) {
        val at = onOpenMap(ortler, 14.0)
        hold(at.first, at.second, takeAddMenu = false)
        // with one point a hold sets the goal at once; a menu in doubt would offer the goal row
        if (read { it.placeAdd.holdAddMenu } != null) clickText(Txt.s(Res.string.plan_make_destination))
        waitFor("the goal by a hold on the Ortler") { waypointCount() == 2 }
        assertTrue("the goal is on the Ortler where the finger was (${point(1)})", Geo.distance(point(1), ortler) < 150)
        // a goal in an area without its map yet: the box „Karte für diesen Ort“ loads it (and then the route) – a person waits
        val routed = { read { vm -> !vm.planRun.routing && vm.route?.legs?.lastOrNull()?.let(PlanGapLine::drawnNoWay) == true } }
        if (expectedMs == null) {
            h.waitNoLoadModal(routeTimeoutMs)
            waitUntil("the route worked out, its last leg without a way", routeTimeoutMs, onTimeout = { shot("fail-route"); state() }) { routed() }
        } else {
            h.waitProgressing("no loading window over the map", { h.mapLoadProgress() }, routeTimeoutMs, expectedMs) {
                read { vm -> vm.mapData.mapLoadUi(vm.cells.states.value, android.os.SystemClock.uptimeMillis()) == null }
            }
            h.waitProgressing("the route worked out, its last leg without a way", { h.mapLoadProgress() to read { it.planRun.routing } }, routeTimeoutMs, expectedMs,
                onTimeout = { shot("fail-route"); state() }) { routed() }
        }
        val gap = waitGapLine()
        assertTrue("the red line names the goal (\"$goalWord\" or ${PlanGaps.pointSign(1)}): \"$gap\"",
            gap.contains(goalWord) || gap.contains(PlanGaps.pointSign(1)))
        assertNotNull("the red line \"$gap\" on screen – ${seenTexts()}", findFresh(By.textContains(gap), 10_000))
        val leg = read { it.route!!.legs.last().points }.let { it.first() to it.last() }
        showLeg(leg.first, leg.second)
        waitUntil("the leg without a way drawn red dashed (layer $STRAIGHT_LAYER, c = ${PlanGapLine.NO_WAY_COLOR})", 20_000,
            onTimeout = { shot("fail-noway-drawn"); "drawn: ${straightColours()} – ${state()}" }) {
            PlanGapLine.NO_WAY_COLOR in straightColours()
        }
        // what a person sees: red pixels along the leg on the screen (the map reported the feature drawn, the screen
        // showed only its white casing on the emulator; on the Pixel 7 the red dashes show – 2026-12-11)
        var seen = 0 to 0
        if (!onEmulator()) waitUntil("red pixels along the leg without a way on the screen", 10_000,
            onTimeout = { shot("fail-noway-not-red"); "red ${seen.first} of ${seen.second} samples – ${pixelsAlong(leg.first, leg.second).third}" }) {
            seen = pixelsAlong(leg.first, leg.second).let { it.first to it.second }; seen.first >= 3
        } else {
            // 2026-12-11: MapLibre line-dasharray is not painted by the emulator's SwiftShader – there the leg's white casing (drawn at all) + the red feature (checked above)
            waitUntil("the white casing along the leg without a way on the screen", 10_000,
                onTimeout = { shot("fail-noway-no-casing"); "white ${seen.first} of ${seen.second} samples – ${pixelsAlong(leg.first, leg.second, ::white).third}" }) {
                seen = pixelsAlong(leg.first, leg.second, ::white).let { it.first to it.second }; seen.second >= 20 && seen.first >= seen.second * 0.8
            }
            Log.i("ONPATH_STEP", "noWayGoal: dashes not drawable on the emulator (SwiftShader) – red checked on phones only")
        }
        shot("3-no-way")
        goal = settled(2).last()
        stepOk("noWayGoal")
    }

    /**
     * A tap on the POI's symbol → its details → „Google Maps“: the outgoing VIEW intent is caught by a monitor that answers
     * it itself (nothing opens – no Maps app, no browser) and names the POI's place; back on the map, the plan untouched.
     */
    fun poiToGoogleMapsAndBack(p: Poi = poi) {
        val before = points()
        val symbol = drawnPoiSymbol(p.id, p.lat, p.lon, p.layer)
        press(symbol.first, symbol.second, 60)
        waitFor("the POI details after a tap on its symbol") { read { it.selectedPoi?.id } == p.id }
        assertNotNull("the details show the name „${p.name}“", findFresh(By.text(p.name), 5_000))
        shot("4-details")
        val google = findFresh(By.text(Pattern.compile(Pattern.quote(Txt.s(Res.string.plan_open_google_maps)) + "|" +
            Pattern.quote(Txt.s(Res.string.poi_open_google)))), 5_000)
        if (google == null) { shot("fail-no-google"); fail("no „Google Maps“ in the POI details – ${seenTexts()}") }
        val filter = IntentFilter(Intent.ACTION_VIEW).apply { addDataScheme("geo"); addDataScheme("https") }
        val caught = java.util.concurrent.CopyOnWriteArrayList<Intent>()
        val monitor = object : Instrumentation.ActivityMonitor() {
            override fun onStartActivity(intent: Intent): Instrumentation.ActivityResult? {
                if (filter.match(intent.action, intent.type, intent.scheme, intent.data, intent.categories, "e2e") < 0) return null
                caught += Intent(intent)
                return Instrumentation.ActivityResult(android.app.Activity.RESULT_CANCELED, null)
            }
        }
        val instr = InstrumentationRegistry.getInstrumentation()
        instr.addMonitor(monitor)
        try {
            google!!.click()
            waitUntil("the Google Maps intent leaves the app", 10_000, onTimeout = { shot("fail-google"); state() }) { caught.isNotEmpty() }
            pause(1_000, "proving no second intent follows (the web form only when the app form fails)")
        } finally {
            instr.removeMonitor(monitor)
        }
        assertEquals("one outgoing intent: ${caught.map { it.data }}", 1, caught.size)
        val link = Uri.decode(caught[0].dataString ?: "")
        Log.i("OnPathE2E", "Google Maps intent: $link (package ${caught[0].`package`})")
        // its name and its place: the link's coordinate within a few metres of the POI
        val at = Regex("""(-?\d+\.\d+),(-?\d+\.\d+)""").find(link)?.let { GeoPoint(it.groupValues[1].toDouble(), it.groupValues[2].toDouble()) }
        assertTrue("the link names the POI's place ($link; ${p.name} at ${p.lat}, ${p.lon})", link.contains(p.name) &&
            at != null && Geo.distance(at, p.at) < 30)
        if (read { it.selectedPoi } != null) device.pressBack()
        waitFor("back on the map, no details") { read { it.selectedPoi == null && it.placeMenus.poiMenu == null } }
        assertEquals("the plan is untouched by the details", before, points())
        stepOk("poiToGoogleMapsAndBack")
    }

    /**
     * A POI the map DRAWS near [at] (real map cells: whatever is there – a restaurant, a shop …): the map at [at] (z 16),
     * the named symbol nearest the screen's middle in one of the POI icon layers [POI_LAYERS], with its id.
     */
    fun drawnPoiNear(at: GeoPoint): Poi {
        h.onActivity { h.vm(it).map.followMe = false }
        onMap { m -> m.moveCamera(org.maplibre.android.camera.CameraUpdateFactory.newLatLngZoom(LatLng(at.lat, at.lon), 16.0)) }
        var found: Poi? = null
        waitUntil("a POI symbol drawn near $at", 30_000, onTimeout = { shot("fail-no-poi"); state() }) {
            pause(500, "poll interval while the POIs are drawn")
            val done = CountDownLatch(1)
            h.onActivity { a ->
                val mv = h.mapView(a)!!
                mv.getMapAsync { m ->
                    val cx = mv.width / 2f; val cy = mv.height / 2f
                    found = POI_LAYERS.asSequence().flatMap { layer ->
                        m.queryRenderedFeatures(android.graphics.RectF(mv.width * 0.1f, mv.height * 0.15f, mv.width * 0.8f, mv.height * 0.6f), layer)
                            .mapNotNull { f ->
                                val id = runCatching { f.getStringProperty("id") }.getOrNull() // expected: a feature without id – not taken
                                val name = runCatching { f.getStringProperty("name") }.getOrNull()
                                val pt = f.geometry() as? org.maplibre.geojson.Point
                                if (id.isNullOrBlank() || name.isNullOrBlank() || pt == null) null else Poi(id, name, pt.latitude(), pt.longitude(), layer)
                            }.asSequence()
                    }.minByOrNull { p ->
                        m.projection.toScreenLocation(LatLng(p.lat, p.lon)).let { s -> Math.hypot((s.x - cx).toDouble(), (s.y - cy).toDouble()) }
                    }
                    done.countDown()
                }
            }
            done.await(5, TimeUnit.SECONDS)
            found != null
        }
        Log.i("ONPATH_STEP", "a POI on the map: ${found}")
        return found!!
    }

    /** A hold on the POI's symbol → its menu → „Set as stop“: the POI between the start and the goal. */
    fun poiAsStop(p: Poi = poi) {
        poi = p
        val symbol = drawnPoiSymbol(p.id, p.lat, p.lon, p.layer)
        hold(symbol.first, symbol.second, takeAddMenu = false)
        waitFor("the POI's menu after a hold on its symbol") { read { it.placeMenus.poiMenu?.id } == p.id }
        shot("5-poi-menu")
        takeRow(Txt.s(Res.string.plan_add_as_stop), "the POI's menu")
        waitFor("the POI as a stop") { waypointCount() == 3 }
        val pts = settled(3)
        assertTrue("start, POI, goal: $pts", near(pts[0], start!!, SNAP_M) && near(pts[1], p.at, 30.0) && near(pts[2], goal!!, 5.0))
        shot("6-poi-stop")
        stepOk("poiAsStop")
    }

    /** A place shared from Google Maps (a full link with its coordinate) → its menu opens → „Set as stop“: in the route. */
    fun sharedPlaceIntoRoute(at: GeoPoint = SHARED) {
        shared = at
        val SHARED = at
        val before = points()
        share("Gasthof am Weg\nhttps://www.google.com/maps/search/?api=1&query=${SHARED.lat},${SHARED.lon}")
        waitUntil("the shared place's menu opens there", 30_000, onTimeout = { shot("fail-shared"); state() }) {
            read { vm -> !vm.searchFlow.sharedLookup && vm.placeMenus.poiMenu?.let { near(GeoPoint(it.lat, it.lon), SHARED, 50.0) } == true }
        }
        shot("7-shared-menu")
        takeRow(Txt.s(Res.string.plan_add_as_stop), "the shared place's menu")
        waitFor("the shared place as a stop") { waypointCount() == before.size + 1 }
        val pts = settled(before.size + 1)
        val i = pts.indexOfFirst { near(it, SHARED, 50.0) }
        assertTrue("the shared place is in the plan: $pts", i >= 0)
        val others = pts.filterIndexed { j, _ -> j != i }
        assertTrue("every other point stays where it was, in order: $before → $pts",
            others.size == before.size && others.indices.all { near(others[it], before[it], 5.0) })
        shot("8-shared-stop")
        stepOk("sharedPlaceIntoRoute")
    }

    /** No point lost, in order (start, POI, shared place, goal), still in Plan, the goal's red line, no WARN / ERROR. */
    fun nothingLost() {
        val pts = points()
        assertTrue("start $start, POI, shared place, goal $goal in this order: $pts", pts.size == 4 && near(pts[0], start!!, SNAP_M) &&
            near(pts[1], poi.at, 30.0) && near(pts[2], shared, 50.0) && near(pts[3], goal!!, 5.0))
        assertEquals("still in Plan", AppMode.PLAN, read { it.tourSession.mode })
        val last = waitGapLine()
        assertTrue("the red line still names the goal (\"$goalWord\" or ${PlanGaps.pointSign(3)}): \"$last\"",
            last.contains(goalWord) || last.contains(PlanGaps.pointSign(3)))
        shot("9-end")
        val bad = Problems.snapshot().filter { it.level != Problems.Level.INFO && it.area != "perf" }
        assertTrue("problems on the wild round: ${bad.joinToString(" | ") { "${it.level} ${it.area}: ${it.message}" }}", bad.isEmpty())
        stepOk("nothingLost")
    }

    /**
     * Waits until the route of [n] points is worked out (a free point the route snaps onto its way has moved by then;
     * logged); its points.
     */
    private fun settled(n: Int): List<GeoPoint> {
        waitUntil("the route of $n points worked out", 180_000, onTimeout = { shot("fail-route-$n"); state() }) {
            read { vm -> !vm.planRun.routing && vm.plan.points.size == n && vm.route?.legs?.size == n - 1 }
        }
        val pts = points()
        Log.i("OnPathE2E", "route of $n points settled: $pts (start moved ${Geo.distance(start!!, pts.first()).toInt()} m)")
        return pts
    }

    // ------------------------------------------------------------------------------------------------ helpers


    fun chooseBikeTouring() {
        val (a, sac) = read { it.planRoute.activity to it.planRoute.sac }
        if (a == Activity.BIKE_TOURING) return
        val chip = findFresh(By.desc(Txt.s(Res.string.plan_activity_chip_desc, LastActivity.chipText(a, sac))), 10_000)
        if (chip == null) { shot("fail-no-chip"); fail("no activity chip – ${seenDescriptions()}") }
        chip!!.click()
        // the picker opens on the current group: Rad first (its half reads „Bike“ – the bike cards are hidden till then)
        if (a == Activity.HIKE) {
            val half = findFresh(By.text(Txt.s(Res.string.activity_group_bike)), 5_000)
            if (half == null) { shot("fail-no-bike-half"); fail("no bike half in the picker – ${seenTexts()}") }
            half!!.click()
            pause(400, "the bike cards come up")
        }
        val card = findFresh(By.text(Activity.BIKE_TOURING.line), 5_000)
        if (card == null) { shot("fail-no-bike-card"); fail("no Bike card in the picker – ${seenTexts()}") }
        card!!.click()
        waitFor("bike touring chosen") { read { it.planRoute.activity } == Activity.BIKE_TOURING }
        if (findFresh(By.text(Activity.BIKE_TOURING.line), 1_000) != null) device.pressBack()
    }

    /** Pans the map to [p] at [zoom] and brings it into the open map (clear of the pill and the sheet); its screen point. */
    private fun onOpenMap(p: GeoPoint, zoom: Double): Pair<Float, Float> {
        h.onActivity { h.vm(it).map.followMe = false }
        onMap { m -> m.moveCamera(org.maplibre.android.camera.CameraUpdateFactory.newLatLngZoom(LatLng(p.lat, p.lon), zoom)) }
        pause(800, "the camera move lands")
        val (w, h) = mapSize()
        val s = screenOf(p)
        onMap { m -> m.scrollBy(w * 0.50f - s.first, h * 0.32f - s.second) }
        pause(800, "the camera move lands")
        return screenOf(p)
    }

    /** Screen position (device pixels) of [p], as MapLibre projects it now. */
    fun screenOf(p: GeoPoint): Pair<Float, Float> {
        var r = 0f to 0f
        val done = CountDownLatch(1)
        h.onActivity { a ->
            val mv = h.mapView(a)!!
            val loc = IntArray(2).also { mv.getLocationOnScreen(it) }
            mv.getMapAsync { m -> m.projection.toScreenLocation(LatLng(p.lat, p.lon)).let { s -> r = (loc[0] + s.x) to (loc[1] + s.y) }; done.countDown() }
        }
        done.await(5, TimeUnit.SECONDS)
        return r
    }

    /** The leg [a] → [b] across the open map (its middle at the upper middle, the whole width). */
    fun showLeg(a: GeoPoint, b: GeoPoint) {
        h.onActivity { h.vm(it).map.followMe = false }
        val bounds = LatLngBounds.Builder().include(LatLng(a.lat, a.lon)).include(LatLng(b.lat, b.lon)).build()
        onMap { m -> m.moveCamera(org.maplibre.android.camera.CameraUpdateFactory.newLatLngBounds(bounds, 0)) }
        pause(800, "the camera move lands")
        val mid = GeoPoint((a.lat + b.lat) / 2, (a.lon + b.lon) / 2)
        val (w, h) = mapSize()
        val s = screenOf(mid)
        onMap { m -> m.scrollBy(w * 0.40f - s.first, h * 0.32f - s.second) }
        pause(1_500, "the camera move lands and the lines are drawn")
    }

    /**
     * Samples the SCREEN (UiAutomation screenshot – what a person sees) along the segment [a] → [b] as the map projects
     * it now, inside the open map (clear of the top pills, the button column and the sheet with its red text): every 4 px
     * a 7 × 7 box. Returns (samples with a red-ish pixel R > 150, G < 90, B < 90; samples; colours seen, for messages).
     */
    fun pixelsAlong(a: GeoPoint, b: GeoPoint, isColour: (Int) -> Boolean = { redish(it) }): Triple<Int, Int, String> {
        val shot = InstrumentationRegistry.getInstrumentation().uiAutomation.takeScreenshot() ?: return Triple(0, 0, "no screenshot")
        try {
            val (w, h) = mapSize()
            val p = screenOf(a); val q = screenOf(b)
            val len = Math.hypot((q.first - p.first).toDouble(), (q.second - p.second).toDouble())
            val steps = (len / 4).toInt().coerceIn(1, 2_000)
            var hits = 0; var samples = 0
            val colours = HashMap<Int, Int>()
            for (i in 0..steps) {
                val x = (p.first + (q.first - p.first) * i / steps).toInt(); val y = (p.second + (q.second - p.second) * i / steps).toInt()
                if (x !in (w * 0.05f).toInt()..(w * 0.80f).toInt() || y !in (h * 0.15f).toInt()..(h * 0.60f).toInt()) continue
                if (x + 3 >= shot.width || y + 3 >= shot.height) continue
                samples++
                var hit = false
                for (dx in -3..3) for (dy in -3..3) {
                    val c = shot.getPixel(x + dx, y + dy)
                    if (dx == 0 && dy == 0) colours.merge(c or 0xFF000000.toInt(), 1, Int::plus)
                    if (isColour(c)) hit = true
                }
                if (hit) hits++
            }
            val top = colours.entries.sortedByDescending { it.value }.take(6).joinToString { "#%06X×%d".format(it.key and 0xFFFFFF, it.value) }
            return Triple(hits, samples, "centre colours $top")
        } finally { shot.recycle() }
    }

    /** The colours ("c") of the straight legs MapLibre DRAWS now (layer planned-straight). */
    private fun straightColours(): Set<String> {
        var r = emptySet<String>()
        val done = CountDownLatch(1)
        h.onActivity { a ->
            val mv = h.mapView(a)!!
            mv.getMapAsync { m ->
                r = m.queryRenderedFeatures(android.graphics.RectF(0f, 0f, mv.width.toFloat(), mv.height.toFloat()), STRAIGHT_LAYER)
                    .mapNotNull { f -> runCatching { f.getStringProperty("c") }.getOrNull() }.toSet() // expected: a feature without "c" – not ours
                done.countDown()
            }
        }
        done.await(5, TimeUnit.SECONDS)
        return r
    }

    /** The plan sheet's red line (vm planGapText) once it stands. */
    private fun waitGapLine(): String {
        waitUntil("the red line of the plan", 20_000, onTimeout = { shot("fail-no-gap-line"); "error ${read { it.routeError }} – ${state()}" }) {
            read { it.planGapText() } != null
        }
        return read { it.planGapText() }!!
    }

    /** Taps the menu row [text] (looked for afresh: the planning menu measures before it shows its rows). */
    private fun takeRow(text: String, where: String) {
        val row = findFresh(By.text(text), 15_000)
        if (row == null) { shot("fail-no-row"); fail("no \"$text\" in $where – rows ${read { vm -> vm.placeMenus.poiMenu?.let(vm.placeMenus::placeMenu)?.main }}, ${seenTexts()} – ${state()}") }
        row!!.click()
        pause(300, "the click gets through")
    }

    /** What Google Maps' share sheet sends: ACTION_SEND text/plain to OnPath (ReleaseRundgang.share). */
    private fun share(text: String) {
        h.onActivity { a ->
            a.startActivity(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
                .setPackage(a.packageName).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }

    private fun waitFor(what: String, cond: () -> Boolean) =
        waitUntil(what, 15_000, onTimeout = { shot("fail"); "POI ${read { it.selectedPoi?.id }} / menu ${read { it.placeMenus.poiMenu?.id }} – ${state()}" }, cond)

    private fun seenTexts(max: Int = 40): String = try {
        if (android.os.Build.VERSION.SDK_INT >= 34) InstrumentationRegistry.getInstrumentation().uiAutomation.clearCache()
        device.findObjects(By.text(Pattern.compile(".+", Pattern.DOTALL))).mapNotNull { it.text }.take(max).joinToString(" | ")
    } catch (e: Exception) { "(hierarchy not readable: ${e.javaClass.simpleName})" } // expected: diagnostics only

    private fun point(i: Int): GeoPoint = read { vm -> vm.plan.points[i].let { GeoPoint(it.lat, it.lon) } }
    fun points(): List<GeoPoint> = read { vm -> vm.plan.points.map { GeoPoint(it.lat, it.lon) } }
    private fun near(a: GeoPoint, b: GeoPoint, m: Double) = Geo.distance(a, b) < m

    private fun <T> read(f: (AppViewModel) -> T): T = h.read(f)

    companion object {
        /** The casing's white (#FFFFFF; the map's near-white glacier / rock areas stay below 250). */
        fun white(c: Int): Boolean = android.graphics.Color.red(c) >= 250 && android.graphics.Color.green(c) >= 250 && android.graphics.Color.blue(c) >= 250
        fun redish(c: Int): Boolean = android.graphics.Color.red(c) > 150 && android.graphics.Color.green(c) < 90 && android.graphics.Color.blue(c) < 90

        /** Where the finger sets the start in Meran (east of the POI, clear of its symbol). */
        val START = GeoPoint(46.6714, 11.1760)
        /** Ortler summit: no way for bikes within reach (web/app/test/noway-smoke.mjs). */
        val ORTLER = GeoPoint(46.5091, 10.5446)
        /** The place shared from Google Maps, west of the POI on the way to the Ortler. */
        val SHARED = GeoPoint(46.6712, 11.1590)
        /** A free start is snapped onto its way by the first routed leg from it (seen 47 m on the emulator): the start may move that far. */
        const val SNAP_M = 100.0
        const val STRAIGHT_LAYER = "planned-straight"
        const val POI_ID = "poi-random-1"
        const val POI_NAME = "Restaurant Sissi"
        const val POI_LAT = 46.6700
        const val POI_LON = 11.1655
        val POI = GeoPoint(POI_LAT, POI_LON)
        /** The test's own POI ([POIS], written into the tiny map package). */
        val FAKE_POI = Poi("poi-random-1", "Restaurant Sissi", POI_LAT, POI_LON, "poi-tier1")
        /** The style's symbol layer that draws restaurants (tools/make_style.py pois(): tier 1, from z 12). */
        const val ICON_LAYER = "poi-tier1"
        /** The style's POI icon layers, most important first (tools/make_style.py pois()). */
        val POI_LAYERS = listOf("poi-tier1", "poi-tier2", "poi-tier3")
        val POIS = """{"type":"FeatureCollection","features":[
            {"type":"Feature","geometry":{"type":"Point","coordinates":[$POI_LON,$POI_LAT]},"properties":{"kind":"restaurant","name":"$POI_NAME","id":"$POI_ID"}}
        ]}"""
    }
}
