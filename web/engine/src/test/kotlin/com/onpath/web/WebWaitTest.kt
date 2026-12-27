package com.onpath.web

import com.onpath.app.domain.RouteShares
import com.onpath.app.domain.StepShares
import com.onpath.app.domain.WaitStepState
import com.onpath.strings.Res
import com.onpath.strings.Txt
import com.onpath.strings.maps_build_new_few
import com.onpath.strings.wait_build_few
import com.onpath.strings.wait_build_late
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.After
import org.junit.Before
import org.junit.Test

/**
 * The planner's wait window (WebWait, owner 2026-11-19 „A, aber nie mehr als 3 Häkchen“): a new place's map, its routing
 * data and the route as steps of ONE bar – never back, never standing, at most 3 rows, 100 only at the end; the learned
 * shares stored and read back.
 */
class WebWaitTest {
    @Before fun en() { Txt.setLanguage("en") }
    /** Tests here switch to German; the next class must not inherit it ([Txt] is global). */
    @After fun backToEn() { Txt.setLanguage("en") }

    private fun fresh() = WebWait(StepShares.DEFAULT, RouteShares.DEFAULT_CHECK, WebWait.ROUTE_PART)

    @Test fun theBuildNoticeFromTheFirstPictureLikeTheApp() {
        // 3 areas loading, 1 still built by the server (the app's MapLoadUi.buildNote, Chriss 2026-12-04 wording B)
        fun areas(eta: Int?) = (0 until 3).map { WebWait.Area("a$it", "ready", 1.0, null) } + WebWait.Area("b", "building", 0.1, eta)
        val u = fresh().tick(WebWait.Tick(0, areas(520), dlDone = 0, dlTotal = 60_000_000, map = true))
        // Chriss 2026-12-05 (nachher2): the app's words – its own title, one text, no rows, no second number; Chriss
        // 2026-12-06 (Fassung C): the text without a number, the server's minutes only at the bar's right end
        assertEquals(Txt.s(Res.string.maps_build_new_few), u.note)
        assertTrue("the server's 520 s at the bar: ${u.barLabel}", claimedS(u)!! >= 520)
        assertEquals("Detailed maps for this area", u.title)
        assertTrue("no step rows while built", u.steps.isEmpty())
        assertNull("no second number", u.line)
        val none = fresh().tick(WebWait.Tick(0, areas(null), dlDone = 0, dlTotal = 60_000_000, map = true))
        assertEquals(Txt.s(Res.string.maps_build_new_few), none.note)
        assertNull("no estimate: no label at the bar", claimedS(none))
        val one = fresh().tick(WebWait.Tick(0, listOf(WebWait.Area("b", "queued", 0.0, 300)), map = true))
        assertEquals(Txt.s(Res.string.maps_build_new_few), one.note)
        assertTrue("the server's 300 s at the bar: ${one.barLabel}", claimedS(one)!! >= 300)
        assertEquals(null, fresh().tick(WebWait.Tick(0, areas(520).map { it.copy(state = "ready") }, map = true)).note)
    }

    /**
     * Field 2026-12-05 (Pixel 7, Kuusamo, the app's MapWaitBuildBarTest): a never-built area opened the build window with its
     * bar at about 40 % – the learned shares came from loads the server had ready, and the routing data there at once counted
     * as a share of „laden“ + „einfügen“ done. The planner's window the same: it starts empty and moves with the build's time.
     */
    @Test fun aNewBuildStartsEmptyAndMovesWithTheBuildTime() {
        val w = WebWait(StepShares(0.1833, 0.3257, 0.4910), RouteShares.DEFAULT_CHECK, WebWait.ROUTE_PART)
        val seen = ArrayList<Int>()
        for (t in 0..456) {
            val ms = t * 500L
            val area = if (ms < 3_000) WebWait.Area("c", "requested", 0.0, null) else WebWait.Area("c", "queued", 0.0, 146)
            val done = if (ms < 1_000) 0L else 1_900_000L
            seen += w.tick(WebWait.Tick(ms, listOf(area), dlDone = done, dlTotal = 1_900_000L, map = true, routing = true,
                join = if (ms < 1_000) 0.0 else null)).percent
        }
        assertTrue("starts (near) empty – nothing is built yet: ${seen.take(16)}", seen.take(16).all { it <= 10 })
        assertTrue("never back: $seen", seen.zipWithNext().all { (a, b) -> b >= a })
        assertTrue("half the build: about half the bar: ${seen[152]}", seen[152] in 30..65)
    }

    /**
     * Captain 2026-12-05: an area only refreshed (older than 35 days – the doorman answers „ready“ + updating and serves the
     * old map at once, queue.js statusFor) never shows the build window: the window word for word as before.
     */
    @Test fun anAreaOnlyRefreshedKeepsTheWindowAsBefore() {
        val refreshed = listOf(WebWait.Area("old", "ready", 1.0, null), WebWait.Area("new", "ready", 0.4, null))
        val u = fresh().tick(WebWait.Tick(0, refreshed, dlDone = 0, dlTotal = 20_000_000, map = true))
        assertNull(u.note)
        assertEquals("Map for your area", u.title)
        assertFalse("its step rows as before", u.steps.isEmpty())
    }

    @Test fun mapThenRouteIsOneBarThatNeverGoesBackNorStands() {
        val w = fresh()
        val seen = ArrayList<Int>()
        val titles = LinkedHashSet<String>()
        var t = 0L
        // 10 s routing data download (10 MB), 3 s written, then 3 legs of 5 s each and a 3 s check – every half second
        fun tick(tk: WebWait.Tick) { val u = w.tick(tk); seen += u.percent; titles += u.title; assertTrue(u.steps.size <= 3); t += 500 }
        // a plan's wait: the route is part of it from the start (its legs not known yet)
        while (t < 10_000) tick(WebWait.Tick(t, dlDone = t * 1000, dlTotal = 10_000_000, routing = true, join = 0.0, route = WebWait.Route(0, 0, false, null)))
        val routeAt = t
        while (t < routeAt + 3_000) tick(WebWait.Tick(t, dlDone = 10_000_000, dlTotal = 10_000_000, routing = true, join = 0.5,
            route = WebWait.Route(0, 3, false, null)))
        val legsAt = t
        while (t < legsAt + 15_000) tick(WebWait.Tick(t, dlDone = 10_000_000, dlTotal = 10_000_000, routing = true,
            route = WebWait.Route(((t - legsAt) / 5000).toInt(), 3, false, null)))
        val checkAt = t
        while (t < checkAt + 3_000) tick(WebWait.Tick(t, dlDone = 10_000_000, dlTotal = 10_000_000, routing = true,
            route = WebWait.Route(3, 3, true, null)))
        assertTrue("never back: $seen", seen.zipWithNext().all { (a, b) -> b >= a })
        assertTrue("never 100 before the end: $seen", seen.all { it < 100 })
        // never standing: no number longer than 10 s (the app's PercentStallTest), a tick each half second
        assertTrue("never standing: $seen", seen.windowed(21).all { it.first() < it.last() })
        assertEquals(listOf("Map for your area", "Calculating the route"), titles.toList())
        assertEquals(100, w.full(t)!!.percent)
    }

    /** What the page draws of the bar, 0..1. */
    private fun drawn(u: WebWait.Ui): Float = if (u.pieces == 0) u.percent / 100f
        else (if (u.pieceFill >= 0f) u.pieceFill * u.pieces else u.piecesDone.toFloat()) / u.pieces

    /**
     * One bar over building, loading and joining that never falls (Chriss 2026-12-27, the app's MapWaitOneBarTest) – alone, and with
     * a route after it as the second of two pieces.
     */
    @Test fun aNewMapsBarNeverFallsAlsoIntoTheRoute() {
        for (withRoute in listOf(false, true)) {
            val w = fresh()
            val seen = ArrayList<WebWait.Ui>()
            for (t in 0L until 160_000L step 500) {
                val s = (t / 1000).toInt()
                val area = when { s < 2 -> WebWait.Area("c", "requested", 0.0, null); s < 100 -> WebWait.Area("c", "queued", 0.0, 100 - s); else -> WebWait.Area("c", "ready", 1.0, null) }
                val route = if (!withRoute) null else WebWait.Route(if (s < 150) 0 else 1, if (s < 130) 0 else 2, false, null)
                if (s >= 130 && !withRoute) break
                seen += w.tick(WebWait.Tick(t, listOf(area), dlDone = (s - 100).coerceIn(0, 20) * 1_000_000L, dlTotal = 20_000_000L, map = true, routing = true,
                    join = if (s < 120) 0.0 else if (s < 130) (s - 120) / 10.0 else null, route = route))
            }
            val bar = seen.map(::drawn)
            bar.zipWithNext().forEachIndexed { i, (a, b) -> assertTrue("route $withRoute: falls at ${i / 2} s, $a → $b", b >= a) }
            val map = seen.filter { !it.route }
            assertTrue("moves through the build, the load and the join", map.map(::drawn).windowed(40).all { it.first() < it.last() })
            assertTrue("no calm bar in the map part", map.all { it.pieces == 0 || it.pieceFill >= 0f })
            if (withRoute) assertTrue("the route: the second of two pieces, calm", seen.last().let { it.maps && it.pieces == 2 && it.piecesDone == 1 && it.pieceFill < 0f })
        }
    }

    /** A map the server has ready starts near empty: no jump over a build that never was. */
    @Test fun aReadyMapDoesNotJumpAtTheStart() {
        val w = fresh()
        w.tick(WebWait.Tick(0, listOf(WebWait.Area("c", "requested", 0.0, null)), dlTotal = 20_000_000L, map = true, routing = true, join = 0.0))
        val u = w.tick(WebWait.Tick(500, listOf(WebWait.Area("c", "ready", 1.0, null)), dlDone = 0, dlTotal = 20_000_000L, map = true, routing = true, join = 0.0))
        assertTrue("${u.percent}", u.percent <= 6)
    }

    @Test fun aLegThatTakesLongCreepsOnAndSaysSo() {
        val w = fresh()
        val seen = ArrayList<Int>()
        var late = false
        var t = 0L
        while (t < 600_000) { // ten minutes in one leg (the router says nothing within a leg)
            val u = w.tick(WebWait.Tick(t, route = WebWait.Route(0, 1, false, null)))
            seen += u.percent; late = late || u.late; t += 500
        }
        assertTrue("never back: ${seen.distinct()}", seen.zipWithNext().all { (a, b) -> b >= a })
        // an overrun borrows a whole percent every fifth of the wait so far (the app's OneBar): still moving after minutes
        assertTrue("still moving after minutes: ${seen.takeLast(600).distinct()}", seen.takeLast(600).distinct().size > 1)
        assertTrue(seen.last() < 100)
        assertTrue("says it takes longer: ${seen.distinct()}", late)
    }

    /**
     * The most seconds the window claims are left: the label at the bar's right end ("7 min" = 420 – whole minutes rounded
     * up); null = no label. Chriss 2026-12-06, Fassung C: the time left stands only there – the line never carries one.
     */
    private fun claimedS(u: WebWait.Ui): Int? {
        assertFalse("no time left in the line (Fassung C): ${u.line}", u.line?.contains(" left") == true)
        assertFalse("no time left in the note (Fassung C): ${u.note}", u.note?.let { Regex("\\d+ min").containsMatchIn(it) } == true)
        val label = u.barLabel
        // words while the server builds without a time or past it (Chriss): no seconds with them
        if (label == Txt.s(Res.string.wait_build_few) || label == Txt.s(Res.string.wait_build_late)) { assertNull("$label", u.barLeftS); return null }
        assertEquals("the label and its seconds come together: $label / ${u.barLeftS}", label == null, u.barLeftS == null)
        return label?.let { Regex("^About (\\d+) min( left)?$").find(it)!!.groupValues[1].toInt() * 60 }
    }

    /**
     * Runs a wait every half second: [map] ms of map download (0 = none), then [legMs] for each of [legs] legs (the router
     * says nothing within a leg), then [checkMs] of check; returns (time, window, seconds really left) at each tick.
     */
    private fun run(w: WebWait, map: Long, legs: Int, legMs: Long, checkMs: Long): List<Triple<Long, WebWait.Ui, Long>> {
        val out = ArrayList<Triple<Long, WebWait.Ui, Long>>()
        val end = map + legs * legMs + checkMs
        var t = 0L
        while (t < end) {
            val inMap = t < map
            val r = t - map
            val done = if (inMap) 0 else minOf(legs, (r / legMs).toInt())
            val dl = if (map == 0L) 0L else 10_000_000L
            val tk = WebWait.Tick(t, dlDone = if (inMap) dl * t / map else dl, dlTotal = dl, routing = map > 0,
                route = WebWait.Route(done, if (inMap) 0 else legs, done >= legs, null))
            out += Triple(t, w.tick(tk), (end - t) / 1000)
            t += 500
        }
        return out
    }

    private fun assertHonest(what: String, seen: List<Triple<Long, WebWait.Ui, Long>>) {
        // the bar's label is never less than the wait really needs (whole minutes, rounded up)
        val lies = seen.filter { (_, u, left) -> claimedS(u)?.let { it + 5 < left } == true }
        assertTrue("$what: the time left claims less than is left: " +
            lies.take(6).joinToString { (t, u, left) -> "${t / 1000} s: \"${u.barLabel}\" (really $left s)" }, lies.isEmpty())
    }

    @Test fun aSingleLongLegAfterAQuickMapClaimsNoShortTime() {
        // the owner's München → Hilden (2026-11-19, „bereit in 5 s“ – then it hangs): the routing data in 6 s (the map
        // part's steps, 70 % of the bar), then ONE leg of 600 km the router works on for two minutes without a word
        val seen = run(fresh(), map = 6_000, legs = 1, legMs = 120_000, checkMs = 4_000)
        assertHonest("map 6 s, one leg 120 s", seen)
    }

    @Test fun aSingleLongLegAloneClaimsNoShortTime() {
        // the same leg with the routing data already here: the bar creeps on time – that is no measure of the leg
        assertHonest("one leg 120 s", run(fresh(), map = 0, legs = 1, legMs = 120_000, checkMs = 4_000))
        // a route part learned from short routes (MIN: the route only 10 % of the bar) changes nothing
        assertHonest("one leg 120 s, learned part", run(WebWait(StepShares.DEFAULT, RouteShares.DEFAULT_CHECK, WebWait.MIN_PART),
            map = 6_000, legs = 1, legMs = 120_000, checkMs = 4_000))
    }

    @Test fun theRoutePartWithoutAnEstimateSaysNoNumberLikeTheApp() {
        // the app's RouteWaitUi (captain 2026-12-06, Fassung C everywhere): „läuft seit 0:42“ is a running number too – gone
        WebWait.estimate(-1.0)
        val seen = run(fresh(), map = 0, legs = 3, legMs = 20_000, checkMs = 3_000)
        assertHonest("three legs of 20 s", seen)
        assertTrue("no number in the route part's line: ${seen.map { it.second.line }.distinct()}",
            seen.filter { it.first >= 1_000L }.none { it.second.line?.contains(Regex("\\d")) == true })
        assertTrue("the route part has no label at the bar (its legs are no measure)", seen.all { it.second.barLabel == null })
    }

    @Test fun aLongRunsEstimateStandsAtTheBar() {
        // the run head's estimate (the app's RouteEstimate from LongRule.runS), captain 2026-12-06 (Fassung C everywhere):
        // its upper end (90 s × 1.5 = 135 s) less the time run, at the bar's right end – the line carries no number
        WebWait.estimate(90.0)
        try {
            val u = fresh().let { w -> w.tick(WebWait.Tick(0, route = WebWait.Route(0, 1, false, null))); w.tick(WebWait.Tick(42_000, route = WebWait.Route(0, 1, false, null))) }
            assertEquals("the time left at the bar: 93 s → 2 min", "About 2 min left", u.barLabel)
            assertEquals(93, u.barLeftS)
            assertFalse("no number in the line: ${u.line}", u.line?.contains(Regex("\\d")) == true)
            // a short run (4 s estimate): no time anywhere
            WebWait.estimate(4.0)
            val v = fresh().let { w -> w.tick(WebWait.Tick(0, route = WebWait.Route(0, 1, false, null))); w.tick(WebWait.Tick(3_000, route = WebWait.Route(0, 1, false, null))) }
            assertNull(v.barLabel)
            assertFalse("no number in the line: ${v.line}", v.line?.contains(Regex("\\d")) == true)
        } finally { WebWait.estimate(-1.0) }
    }

    @Test fun aLegLongerThanTheOnesBeforeDropsTheNumber() {
        // a short leg (5 s), then a long one (90 s): the pace of the short one would say "5 s" – past it the window says
        // it takes longer instead of a number it cannot keep
        val w = fresh()
        val seen = ArrayList<Triple<Long, WebWait.Ui, Long>>()
        var t = 0L
        while (t < 99_000) {
            val done = when { t < 5_000 -> 0; t < 95_000 -> 1; else -> 2 }
            seen += Triple(t, w.tick(WebWait.Tick(t, route = WebWait.Route(done, 2, done >= 2, null))), (99_000 - t) / 1000)
            t += 500
        }
        val late = seen.filter { it.first in 15_000..90_000 }
        assertTrue("no number in the long leg past the short one's time: ${late.map { it.second.barLabel }.distinct()}",
            late.all { claimedS(it.second) == null })
    }

    @Test fun anAreaWithoutTheServersEstimateShowsNoTime() {
        // the flash before the worker's first report (2026-11-19): an area asked for, the server's answer not in yet –
        // the prepare step's 3 minutes are only the assumed default (PrepareProgress.DEFAULT_S), no measurement
        val w = fresh()
        var t = 0L
        val before = ArrayList<WebWait.Ui>()
        while (t < 10_000) {
            before += w.tick(WebWait.Tick(t, areas = listOf(WebWait.Area("10-1-1", if (t < 5_000) "requested" else "queued", 0.0, null)),
                dlTotal = 1_000_000, map = true))
            t += 500
        }
        assertTrue("no time before the server's estimate: ${before.map { it.barLabel }.distinct()}", before.all { claimedS(it) == null })
        // the server says 60 s: the build window (Chriss 2026-12-05, nachher2) – one text without a number, no line, the
        // minutes only at the bar's right end (Chriss 2026-12-06, Fassung C)
        val after = ArrayList<WebWait.Ui>()
        while (t < 14_000) {
            after += w.tick(WebWait.Tick(t, areas = listOf(WebWait.Area("10-1-1", "building", 0.1, 60)), dlTotal = 1_000_000, map = true))
            t += 500
        }
        assertTrue("the one text, never a number in it: ${after.map { it.note }.distinct()}", after.all { it.note == com.onpath.app.ui.MapLoadUi.BUILD_NEW_TEXT })
        assertTrue("the server's time at the bar once it came: ${after.map { it.barLabel }.distinct()}", after.all { claimedS(it) != null })
        assertEquals("and in the JSON for loadoverlay.ts", after.last().barLabel, Regex("\"barLabel\":\"([^\"]*)\"").find(WebWait.json(after.last()))?.groupValues?.get(1))
        assertTrue("while built no second number: ${after.map { it.line }.distinct()}", after.all { it.line == null })
    }

    /** No area is being built (owner 2026-12-05: the old window stays for it): a measured map + routing data load says its time at the bar (Fassung C), not in the line. */
    @Test fun noAreaBuiltTheLineSaysTheTime() {
        val w = fresh()
        var t = 0L
        val seen = ArrayList<WebWait.Ui>()
        while (t < 20_000) {
            seen += w.tick(WebWait.Tick(t, areas = listOf(WebWait.Area("10-1-1", "ready", 1.0, null)), dlDone = t * 500, dlTotal = 10_000_000, map = true, routing = true))
            t += 500
        }
        assertTrue("a time at the bar: ${seen.map { it.barLabel }.distinct()}", seen.any { claimedS(it) != null })
        assertTrue("the old title and rows, no build text", seen.all { it.title == "Map for your area" && it.steps.isNotEmpty() && it.note == null })
    }

    @Test fun twoAreasOneWithoutAnEstimateShowNoTime() {
        // one area's estimate is not the other's: the step's time left is unknown while one has none
        val w = fresh()
        var t = 0L
        val lines = ArrayList<WebWait.Ui>()
        while (t < 6_000) {
            lines += w.tick(WebWait.Tick(t, areas = listOf(WebWait.Area("a", "building", 0.5, 20), WebWait.Area("b", "requested", 0.0, null)),
                dlTotal = 1_000_000, map = true))
            t += 500
        }
        assertTrue("no time while an area has no estimate: ${lines.map { it.barLabel }.distinct()}", lines.all { claimedS(it) == null })
    }

    @Test fun mapTilesAloneShowNoTime() {
        // the page's first map (CI 2026-11-20: „about 5 seconds left“ before the map server's answer): tiles are counted
        // as they load at an assumed size, their number grows as the map asks for more – no measure of what is left
        val w = fresh()
        var t = 0L
        val lines = ArrayList<WebWait.Ui>()
        while (t < 20_000) { lines += w.tick(WebWait.Tick(t, dlDone = t * 500, dlTotal = 10_000_000, map = true)); t += 500 }
        assertTrue("no number for map tiles: ${lines.map { it.barLabel }.distinct()}", lines.all { claimedS(it) == null })
    }

    @Test fun routingDataAloneShowsItsTime() {
        // the routing data by its real bytes at the measured rate (no route after it in this wait): the number stays
        val w = fresh()
        var t = 0L
        val lines = ArrayList<WebWait.Ui>()
        while (t < 20_000) { lines += w.tick(WebWait.Tick(t, dlDone = t * 500, dlTotal = 10_000_000, routing = true)); t += 500 }
        assertTrue("a number for the routing data, at the bar: ${lines.map { it.barLabel }.distinct()}", lines.any { claimedS(it) != null })
    }

    @Test fun atMostThreeRowsMovingAlongTheLegs() {
        val w = fresh()
        val u = w.tick(WebWait.Tick(0, route = WebWait.Route(2, 5, false, listOf("A → B", "B → C", "C → D", "D → E", "E → F"))))
        assertEquals(listOf("B → C", "C → D", "D → E"), u.steps.map { it.label })
        assertEquals(listOf(WaitStepState.DONE, WaitStepState.NOW, WaitStepState.LATER), u.steps.map { it.state })
        val c = w.tick(WebWait.Tick(500, route = WebWait.Route(5, 5, true, null)))
        assertEquals("checking", c.steps.last().label)
        assertEquals(3, c.steps.size)
    }

    @Test fun theMapStepsUseTheAppsWords() {
        val w = fresh()
        // no area built yet (asked for, the server's answer not in): the old window – its title and the prepare words
        val u = w.tick(WebWait.Tick(0, areas = listOf(WebWait.Area("10-1-1", "requested", 0.0, null)), dlTotal = 1_000_000, map = true))
        assertEquals("Map for your area", u.title)
        assertEquals(listOf("being prepared", "load"), u.steps.map { it.label })
        // while the server builds it: the build window, no rows (Chriss 2026-12-05, nachher2)
        val b = fresh().tick(WebWait.Tick(0, areas = listOf(WebWait.Area("10-1-1", "building", 0.2, 120)), dlTotal = 1_000_000, map = true))
        assertEquals("Detailed maps for this area", b.title)
        assertTrue(b.steps.isEmpty())
        val v = w.tick(WebWait.Tick(1000, areas = listOf(WebWait.Area("10-1-1", "ready", 1.0, null)), dlDone = 0, dlTotal = 1_000_000,
            map = true, routing = true))
        assertEquals(listOf("prepared", "loading map + routing data"), v.steps.map { it.label })
        val off = w.tick(WebWait.Tick(1500, dlTotal = 1_000_000, map = true, paused = true))
        assertTrue(off.paused); assertTrue(off.line!!.startsWith("No internet"))
    }

    /** Paused (no network) while an area is built: the old window – its title, its line, no build text (the app's MapLoadUi.newBuild). */
    @Test fun pausedWhileBuiltShowsTheOldWindow() {
        val w = fresh()
        w.tick(WebWait.Tick(0, areas = listOf(WebWait.Area("10-1-1", "building", 0.2, 120)), dlTotal = 1_000_000, map = true))
        val off = w.tick(WebWait.Tick(1500, areas = listOf(WebWait.Area("10-1-1", "building", 0.2, 120)), dlTotal = 1_000_000, map = true, paused = true))
        assertTrue(off.paused)
        assertEquals("Map for your area", off.title)
        assertNull(off.note)
        assertTrue(off.line, off.line!!.startsWith("No internet"))
        assertTrue("its rows", off.steps.isNotEmpty())
    }

    /** The built area failed: the build window goes – the old title, no build text. */
    @Test fun failedWhileBuiltShowsTheOldWindow() {
        val w = fresh()
        assertEquals("Detailed maps for this area", w.tick(WebWait.Tick(0, areas = listOf(WebWait.Area("10-1-1", "building", 0.2, 120)), map = true)).title)
        val f = w.tick(WebWait.Tick(1500, areas = listOf(WebWait.Area("10-1-1", "failed", 0.0, null)), map = true))
        assertEquals("Map for your area", f.title)
        assertNull(f.note)
        assertTrue("its rows", f.steps.isNotEmpty())
    }

    @Test fun learnedSharesAreStoredAndReadBack() {
        val w = fresh()
        var t = 0L
        while (t < 6_000) { w.tick(WebWait.Tick(t, areas = listOf(WebWait.Area("a", "building", t / 6000.0, 6)), dlTotal = 1000, map = true)); t += 500 }
        while (t < 8_000) { w.tick(WebWait.Tick(t, areas = listOf(WebWait.Area("a", "ready", 1.0, null)), dlDone = (t - 6000) / 2, dlTotal = 1000, map = true)); t += 500 }
        while (t < 14_000) { w.tick(WebWait.Tick(t, areas = listOf(WebWait.Area("a", "ready", 1.0, null)), dlDone = 1000, dlTotal = 1000, map = true,
            route = WebWait.Route(if (t < 12_000) 0 else 1, 1, t >= 12_000, null))); t += 500 }
        val l = w.end(t, finished = true)
        assertTrue("prepare took longer than its start share: ${l.shares}", l.shares.prepare > StepShares.DEFAULT.prepare)
        val back = StepShares.decode(WebWait.encodeShares(l.shares))
        assertEquals(l.shares.prepare, back.prepare, 1e-4); assertEquals(l.shares.download, back.download, 1e-4)
        assertEquals(round4(l.check), RouteShares.decode(WebWait.encodeCheck(l.check)), 1e-9)
        assertEquals(round4(l.routePart), WebWait.decodePart(WebWait.encodePart(l.routePart)), 1e-9)
        // cancelled: nothing learned
        val c = fresh().apply { tick(WebWait.Tick(0, dlTotal = 10, map = true)) }.end(10_000, finished = false)
        assertEquals(StepShares.DEFAULT, c.shares)
    }

    private fun round4(v: Double) = Math.round(v * 10_000) / 10_000.0

    @Test fun storedFormsAreRobust() {
        assertEquals("0.3000", WebWait.fixed4(0.3)); assertEquals("0.0500", WebWait.fixed4(0.05)); assertEquals("1.0000", WebWait.fixed4(1.0))
        assertEquals(StepShares.DEFAULT, StepShares.decode(WebWait.encodeShares(StepShares.DEFAULT)))
        assertEquals(WebWait.ROUTE_PART, WebWait.decodePart("garbage"), 0.0)
        assertEquals(WebWait.MAX_PART, WebWait.decodePart("p1:0.99"), 0.0)
        // the JSON exports with damaged stored values: start values, no throw
        WebWait.start("x", "y", "z")
        val j = WebWait.tick(0.0, "bad line\n10-1-1\trequested\t0.5\t-1", 0.0, 100.0, true, false, -1.0, 0, -1, false, "", 0, false)
        assertTrue(j, j.startsWith("{\"title\":\"Map for your area\",\"route\":false,\"percent\":"))
        // the same damaged line while the server builds the area: the build window's title (Chriss 2026-12-05)
        WebWait.start("x", "y", "z")
        val b = WebWait.tick(0.0, "bad line\n10-1-1\tbuilding\t0.5\t-1", 0.0, 100.0, true, false, -1.0, 0, -1, false, "", 0, false)
        assertTrue(b, b.startsWith("{\"title\":\"Detailed maps for this area\",\"route\":false,\"percent\":"))
        val e = WebWait.end(500.0, true)
        assertTrue(e, e.contains("\"shares\":\"v1:") && e.contains("\"check\":\"r1:") && e.contains("\"part\":\"p1:"))
        assertEquals("{\"full\":null}", WebWait.end(600.0, true))
    }

    @Test fun legNamesAsTheApp() {
        assertEquals(listOf("Algund → Meran", "Meran → Algund"), WebWait.legLabels(mapOf(0 to "Algund", 1 to "Meran"), 3, 2))
        assertNull(WebWait.legLabels(mapOf(0 to "Algund", 1 to "Meran", 2 to "Lana"), 3, 1)) // a leg from the cache: counted
        assertNull(WebWait.legLabels(mapOf(0 to "Algund", 2 to "Lana"), 3, 2)) // a point without a name: counted
        assertEquals(listOf("Algund → Algund"), WebWait.legLabels(mapOf(0 to "Algund"), 2, 1)) // a round trip's closing point
    }

    // ---- the three faces of waiting (Chriss 2026-11-29, the app's WaitForm – one rule, one place for the limits) ----

    @Test fun aWaitUnderPoint4SecondsShowsNothing() {
        assertEquals("NOTHING", WebWaitFaces.form(0.0, false, false, false))
        assertEquals("NOTHING", WebWaitFaces.form(399.0, false, false, false))
    }

    @Test fun aWaitBetweenPoint4And5SecondsShowsOnlyThePill() {
        assertEquals("LOOP", WebWaitFaces.form(400.0, false, false, false))
        assertEquals("LOOP", WebWaitFaces.form(4_999.0, false, false, false))
    }

    @Test fun aLongerWaitShowsOnlyTheBox() {
        assertEquals("BOX", WebWaitFaces.form(5_000.0, false, false, false))
        assertEquals("BOX", WebWaitFaces.form(64_394.0, false, false, false))
    }

    @Test fun noPillOverAMenuOrBesideAQuestionNothingForBackgroundLoads() {
        assertEquals("NOTHING", WebWaitFaces.form(2_000.0, false, true, false))
        assertEquals("BOX", WebWaitFaces.form(6_000.0, false, true, false))
        assertEquals("NOTHING", WebWaitFaces.form(2_000.0, false, false, true))
        assertEquals("NOTHING", WebWaitFaces.form(60_000.0, true, false, false))
    }

    @Test fun aMapInTheBackgroundShowsTheAppsSign() {
        // the app's MapBackground (F-PLAN-33): green and turning while it loads, still for 10 s once seen loading, then grey
        WebBgSign.reset()
        val loading = WebBgSign.label("building\nready", false, 1_000.0).split('\t')
        assertEquals(listOf("GREEN", "true", "true"), loading.drop(1))
        assertEquals("GREEN", WebBgSign.label("ready\nready", false, 2_000.0).split('\t')[1])
        assertEquals("GREY", WebBgSign.label("ready\nready", false, 12_001.0).split('\t')[1])
        // no network / the server / failed: orange, a tap opens the window – unless the map's notice says it already
        assertEquals(listOf("ORANGE", "false", "true"), WebBgSign.label("offline\nready", false, 13_000.0).split('\t').drop(1))
        assertEquals("", WebBgSign.label("failed", true, 14_000.0))
        assertEquals("", WebBgSign.label("", false, 15_000.0))
        assertTrue(WebBgSign.label("server", false, 16_000.0).isNotEmpty())
        // held by the server's day limit (or builds off): it waits for the server, as the app's sign; „hour“ goes on by itself
        val waits = WebBgSign.label("server", false, 17_000.0)
        for (w in listOf("day", "off")) assertEquals(waits, WebBgSign.label("queued $w\nready", false, 18_000.0))
        for (s in listOf("queued hour", "queued", "queued day\nbuilding")) assertEquals(s, "true", WebBgSign.label(s, false, 19_000.0).split('\t')[2])
    }

    @Test fun aMapTheUserWaitsForOpensTheBoxAt1sWithoutThePill() {
        // the app's MapLoadUi.asked (Chriss 2026-12-11): WaitForm.of(…, map = true) – nothing up to 1 s, then the box, never the loop
        assertEquals("NOTHING", WebWaitFaces.form(400.0, false, false, false, false, true))
        assertEquals("NOTHING", WebWaitFaces.form(999.0, false, false, false, false, true))
        assertEquals("BOX", WebWaitFaces.form(1_000.0, false, false, false, false, true))
        assertEquals("BOX", WebWaitFaces.form(1_000.0, false, false, false, true, true)) // offline too
        assertEquals("NOTHING", WebWaitFaces.form(3_000.0, false, false, true, false, true)) // a question goes first
    }

    @Test fun aPausedWaitOpensTheBoxAfterPauseMsNotBefore() {
        // offline / the server busy: the user can do something about it – the box after WaitForm.PAUSE_MS (1 s), the pill before
        assertEquals("NOTHING", WebWaitFaces.form(399.0, false, false, false, true))
        assertEquals("LOOP", WebWaitFaces.form(999.0, false, false, false, true))
        assertEquals("BOX", WebWaitFaces.form(1_000.0, false, false, false, true))
        assertEquals("LOOP", WebWaitFaces.form(1_000.0, false, false, false, false))
        assertEquals("NOTHING", WebWaitFaces.form(3_000.0, false, false, true, true)) // a question goes first
    }

    @Test fun theLimitsAreTheAppsNotThePagesOwn() {
        assertEquals("${com.onpath.app.ui.progress.WaitForm.LOOP_MS},${com.onpath.app.ui.progress.WaitForm.BOX_MS}", WebWaitFaces.limits())
        assertEquals("400,5000", WebWaitFaces.limits())
    }

    @Test fun thePillStandsInTheMiddleAndNeverOnTheOwnPosition() {
        // a map of 1080 px, y 300..1300, pill 480 x 120 (the app's WaitFormTest)
        assertEquals(740, WebWaitFaces.pillTop(300, 1300, 1080, 480, 120, false, 0.0, 0.0, 40))
        assertEquals(800 - 40 - 120, WebWaitFaces.pillTop(300, 1300, 1080, 480, 120, true, 540.0, 800.0, 40))
        assertEquals(340 + 40, WebWaitFaces.pillTop(300, 400, 1080, 480, 120, true, 540.0, 340.0, 40))
    }

    /**
     * The doorman's reason a queued area waits (map-hosting.md: `wait` hour / day / off + `retry_at`) reaches the
     * window's state as the app's MapLoadUi.serverWait / retryAtMs – passed on, nothing shown (no note, no line from it).
     */
    @Test fun theServersWaitReasonIsPassedOnNotShown() {
        val at = 1_796_548_442_000L
        val plain = fresh().tick(WebWait.Tick(0, listOf(WebWait.Area("a", "queued", 0.0, 300)), map = true))
        assertNull(plain.serverWait); assertNull(plain.retryAtMs)
        val held = fresh().tick(WebWait.Tick(0, listOf(WebWait.Area("a", "queued", 0.0, 300, "hour", at),
            WebWait.Area("b", "queued", 0.0, null, "day", at + 1000)), map = true))
        assertEquals("day", held.serverWait); assertEquals(at + 1000, held.retryAtMs)
        // "hour": the window itself as before (stage 2: day / off pause it – theServerHoldsTheAreas…)
        val hour = fresh().tick(WebWait.Tick(0, listOf(WebWait.Area("a", "queued", 0.0, 300, "hour", at),
            WebWait.Area("b", "queued", 0.0, null, "hour", at + 1000)), map = true))
        val same = fresh().tick(WebWait.Tick(0, listOf(WebWait.Area("a", "queued", 0.0, 300), WebWait.Area("b", "queued", 0.0, null)), map = true))
        assertEquals(same, hour.copy(serverWait = null, retryAtMs = null))
        // the page's lines: the 5th and 6th field; four fields (an older page) read as before
        WebWait.start("x", "y", "z")
        val j = WebWait.tick(0.0, "10-1-1\tqueued\t0\t-1\toff\t-1", 0.0, 100.0, true, false, -1.0, 0, -1, false, "", 0, false)
        assertTrue(j, j.contains("\"serverWait\":\"off\"") && j.contains("\"retryAt\":null"))
        WebWait.end(10.0, false)
        WebWait.start("x", "y", "z")
        val d = WebWait.tick(0.0, "10-1-1\tqueued\t0\t-1\tday\t$at", 0.0, 100.0, true, false, -1.0, 0, -1, false, "", 0, false)
        assertTrue(d, d.contains("\"serverWait\":\"day\"") && d.contains("\"retryAt\":$at"))
        WebWait.end(10.0, false)
        WebWait.start("x", "y", "z")
        val old = WebWait.tick(0.0, "10-1-1\tqueued\t0\t120", 0.0, 100.0, true, false, -1.0, 0, -1, false, "", 0, false)
        assertTrue(old, old.contains("\"serverWait\":null"))
        WebWait.end(10.0, false)
    }

    /** 2026-12-06 09:14:02 Berlin (UTC+60 min): the doorman's example `retry_at`. */
    private val nineFourteen = 1_796_544_842_000L

    /** Stage 2, wait=hour (Chriss 2026-12-05 17:27–17:32): the known build window with the server's time – as the app. */
    @Test fun theServerHoldsTheAreasForAnHourTheBuildWindowWithItsTime() {
        Txt.setLanguage("de")
        val u = fresh().tick(WebWait.Tick(0, listOf(WebWait.Area("a", "queued", 0.0, 600, "hour", nineFourteen, 60)), map = true))
        assertEquals("Detailkarten für diese Gegend", u.title)
        assertEquals(Txt.s(Res.string.maps_build_new_few), u.note)
        assertTrue("the server's time at the bar, in German: ${u.barLabel}", u.barLabel!!.matches(Regex("Etwa \\d+ Min\\.")) && u.barLeftS!! >= 600)
        assertFalse(u.paused); assertNull(u.line); assertNull(u.serverHold)
    }

    /** wait=day: the paused window (grey bar), his words with retry_at's local time (the page's zone); the bar stands. */
    @Test fun theServerHoldsTheAreasForTheDayPausedWithTheLocalTime() {
        Txt.setLanguage("de")
        val text = "Kartenserver hat sein Tageslimit erreicht – weiter ab 9:14 Uhr. Fertige Karten laden weiter."
        val w = fresh()
        val area = WebWait.Area("a", "queued", 0.0, null, "day", nineFourteen, 60)
        val u = w.tick(WebWait.Tick(0, listOf(area), map = true))
        assertEquals(text, u.serverHold); assertEquals(text, u.line)
        assertTrue(u.paused); assertNull(u.note)
        assertEquals("Karte für deine Gegend", u.title)
        assertTrue("its step rows, as the app's paused window", u.steps.isNotEmpty())
        assertEquals("the bar stands", u.percent, w.tick(WebWait.Tick(120_000, listOf(area), map = true)).percent)
        // the next day: the time only, no day (as the app)
        assertEquals(text, fresh().tick(WebWait.Tick(0, listOf(area.copy(retryAtMs = nineFourteen + 86_400_000L)), map = true)).line)
        // the page's line: the 7th field is the browser's UTC offset at retry_at (minutes); JSON says paused + serverHold
        WebWait.start("x", "y", "z")
        val j = WebWait.tick(0.0, "10-1-1\tqueued\t0\t-1\tday\t$nineFourteen\t60", 0.0, 100.0, true, false, -1.0, 0, -1, false, "", 0, false)
        assertTrue(j, j.contains("\"line\":\"$text\"") && j.contains("\"paused\":true") && j.contains("\"serverHold\":true"))
        WebWait.end(10.0, false)
        Txt.setLanguage("en")
        assertEquals("Map server reached its daily limit – resumes at 9:14. Finished maps keep loading.", fresh().tick(WebWait.Tick(0, listOf(area), map = true)).line)
    }

    /** wait=off: the paused window with his words. */
    @Test fun theServerBuildsNoNewAreasPaused() {
        Txt.setLanguage("de")
        val u = fresh().tick(WebWait.Tick(0, listOf(WebWait.Area("a", "queued", 0.0, null, "off", null)), map = true))
        assertEquals("Neue Gebiete werden gerade nicht gebaut – fertige Karten laden weiter.", u.line)
        assertTrue(u.paused); assertNull(u.note); assertEquals("Karte für deine Gegend", u.title)
        Txt.setLanguage("en")
        assertEquals("New areas are not being built right now – finished maps keep loading.",
            fresh().tick(WebWait.Tick(0, listOf(WebWait.Area("a", "queued", 0.0, null, "off", null)), map = true)).line)
        // no hold for a page without the reason
        assertFalse(WebWait.tick(0.0, "10-1-1\tqueued\t0\t300", 0.0, 100.0, true, false, -1.0, 0, -1, false, "", 0, false).also { WebWait.end(1.0, false) }
            .contains("\"serverHold\":true"))
    }
}
