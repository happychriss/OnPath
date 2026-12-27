package com.onpath.app.ui

import com.onpath.app.cells.CellId
import com.onpath.app.cells.CellState
import com.onpath.app.data.RoutingDataLoader
import com.onpath.app.data.RoutingDataLoader.Phase
import com.onpath.app.domain.AppMode
import com.onpath.app.domain.StepShares
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The wait window for the map of a place (form A, owner 2026-11-19, [MapWait]): what happens, the regions, the routing data
 * in the same window, offline / failed, the rows. The bar's movement itself: [PercentStallTest].
 */
class MapWaitTest {
    /** Other tests teach the process another download and join speed. */
    @get:org.junit.Rule val speeds = com.onpath.app.ui.progress.StartSpeeds()
    private val mb = 1_048_576L
    private val a = CellId(543, 361)
    private val b = CellId(544, 361)
    private fun routing(done: Long, total: Long, phase: Phase = Phase.LOADING) =
        RoutingDataLoader.Status(listOf("E10_N45.rd5:E11_N46"), phase, done, total, 1.0 * mb)

    @Test fun preparingCountsTheServersTimeDown() {
        val w = MapWait()
        val first = w.update(listOf(a), mapOf(a to CellState.Queued(3, 240)), emptyMap(), null, null, 0)!!
        assertEquals(MapLoadUi.Kind.PREPARING, first.kind)
        val later = w.update(listOf(a), mapOf(a to CellState.Queued(3, 240)), emptyMap(), null, null, 60_000)!!
        assertTrue("moves by the server's time: ${later.percent}", later.percent > first.percent)
        assertTrue("inside the prepare share", later.percent < 30)
        assertTrue("the server's time left: ${later.secondsLeft}", (later.secondsLeft ?: 0) >= 170)
        assertEquals("Map for your area", later.title)
        assertEquals(listOf("being prepared", "load", "add to the map"), later.steps.map { it.label })
        assertTrue("the server builds: the window says why it takes minutes", later.building)
        assertEquals(MapLoadUi.BUILD_NEW_TEXT, later.window.note)
        assertEquals("the server's time at the bar's right end, never in the text (Fassung C)", com.onpath.app.domain.TimeLeft.buildLabel(later.secondsLeft!!, false), later.window.barLabel)
        assertNull("no time in the line", later.window.line)
        assertEquals("New map for this area", later.window.title)
    }

    /**
     * Owner's variant A 2026-12-04 (item route-not-ready rule 3): the map counts as done only when it is joined – visible –, never at
     * „downloaded“; the window then still says „einfügen“. During a tour (the join is held until after it) downloaded is all there is.
     */
    @Test fun theMapIsDoneOnlyWhenJoined() {
        val w = MapWait()
        w.update(listOf(a), mapOf(a to CellState.Downloading(5 * mb, 9 * mb)), emptyMap(), null, null, 0)
        val dl = w.update(listOf(a), mapOf(a to CellState.Downloaded), emptyMap(), null, null, 1_000)
        assertTrue("downloaded is not the end", dl != null && dl.percent < 100)
        assertEquals(MapLoadUi.Kind.FINISHING, dl!!.kind)
        val joined = w.update(listOf(a), mapOf(a to CellState.Ready("v")), emptyMap(), null, null, 2_000)
        assertEquals("joined: the last picture at 100 %", 100, joined!!.percent)
        assertNull(w.update(listOf(a), mapOf(a to CellState.Ready("v")), emptyMap(), null, null, 3_000))
        val tour = MapWait()
        tour.update(listOf(a), mapOf(a to CellState.Downloading(5 * mb, 9 * mb)), emptyMap(), null, null, 0)
        assertEquals("held for the tour: downloaded is the end", 100, tour.update(listOf(a), mapOf(a to CellState.Downloaded), emptyMap(), null, null, 1_000, held = true)!!.percent)
        // ready on the server, 40 s loaded, 15 s joined in: one bar, no jump over a build that never was, the line says the megabytes
        val r = MapWait()
        val uis = (0 until 57).map { t -> r.update(listOf(a), mapOf(a to when { t < 2 -> CellState.Requested; t < 42 -> CellState.Downloading((t - 2) * mb, 40 * mb)
            else -> CellState.Installing }), mapOf(b to 300 * mb), null, null, t * 1000L)!! }
        val seen = uis.map { drawn(it.window) }
        assertOneBar("a ready map", seen)
        assertTrue("no jump: $seen", seen[3] <= 0.1f && seen.zipWithNext().all { (x, y) -> y - x <= 0.06f })
        assertTrue("half the bytes, not more than half the bar: ${seen[22]}", seen[22] in 0.3f..0.5f)
        assertEquals("20 of 40 MB", uis[22].window.count)
        // of a larger load the bar and the line say the one sum ([LoadSum]), not only the area waited for
        val l = MapWait()
        val large = (0..40).map { t -> l.update(listOf(a), mapOf(a to CellState.Downloading(t.coerceAtMost(10) * mb, 10 * mb)), emptyMap(), null, null, t * 1000L,
            whole = LoadAmount(100 * mb, t * mb))!! }
        assertOneBar("the whole load", large.map { drawn(it.window) })
        assertEquals("40 of 100 MB", large.last().window.count)
        assertTrue("its own area is long here: ${large.last().percent}", large.last().percent in 25..45)
    }

    /** The area is there when the 1 s is over (Chriss 2026-12-11): nothing comes, also not the wait's last picture at 100 %. */
    @Test fun thereBeforeTheBoxOpens_nothingComes() {
        val w = MapWait()
        w.update(listOf(a), mapOf(a to CellState.Requested), emptyMap(), null, null, 0)
        assertEquals(100, w.update(listOf(a), mapOf(a to CellState.Ready("1")), emptyMap(), null, null, 350)!!.percent)
        assertNull(w.update(listOf(a), mapOf(a to CellState.Ready("1")), emptyMap(), null, null, 400))
        assertNull("there from the start", MapWait().update(listOf(a), mapOf(a to CellState.Ready("1")), emptyMap(), null, null, 0))
    }

    /** Device test 2026-11-30: 15 min in the window, 18 min in the one the sign opens – it measured afresh. The run goes on, the time never rises. */
    @Test fun sentToTheBackgroundTheSameRunGoesOn() {
        val states = mapOf<CellId, CellState>(a to CellState.Queued(1, 840))
        val window = MapWaits({ StepShares.DEFAULT }, learn = {})
        val back = MapWaits({ StepShares.DEFAULT }, learn = {})
        var before: MapLoadUi? = null
        for (t in 0..10) before = window.tick("modal", t * 1000L) { it.update(listOf(a), states, emptyMap(), null, null, t * 1000L) }
        assertTrue("a time stands: ${before!!.secondsLeft}", before!!.secondsLeft != null)
        window.handOver(back, "background")
        // tapped a minute later, more areas by now, the server still says 14 minutes
        val more = states + (b to CellState.Queued(2, 840))
        val after = back.tick("background", 70_000) { it.update(listOf(a, b), more, emptyMap(), null, null, 70_000) }!!
        assertTrue("${before!!.secondsLeft} → ${after.secondsLeft}", after.secondsLeft!! <= before!!.secondsLeft!! - 55)
        assertTrue("the bar does not go back", after.percent >= before!!.percent)
        // the window starts anew for another place
        val fresh = window.tick("modal", 71_000) { it.update(listOf(b), mapOf(b to CellState.Requested), emptyMap(), null, null, 71_000) }!!
        assertTrue(fresh.percent <= after.percent)
    }

    @Test fun offlinePausesAndSaysWhy() {
        val w = MapWait()
        w.update(listOf(a), mapOf(a to CellState.Downloading(4 * mb, 10 * mb)), emptyMap(), null, null, 0)
        val off = w.update(listOf(a), mapOf(a to CellState.Offline("No connection")), emptyMap(), null, null, 10_000)!!
        val still = w.update(listOf(a), mapOf(a to CellState.Offline("No connection")), emptyMap(), null, null, 70_000)!!
        assertEquals(MapLoadUi.Kind.OFFLINE, off.kind)
        assertEquals("the bar stands, grey, with its number", off.percent, still.percent)
        assertEquals(MapLoadUi.OFFLINE_TEXT, off.line)
        assertTrue(off.paused)
        // in the middle of a build: it stands where it was and goes on from there
        val n = MapWait()
        fun at(t: Int, s: CellState) = n.update(listOf(a), mapOf(a to s), emptyMap(), null, null, t * 1000L)!!.window
        val before = (0..60).map { drawn(at(it, newMapAt(it))) }.last()
        val gone = at(61, CellState.Offline("x"))
        assertEquals(before, drawn(gone), 1e-6f)
        assertNull(gone.runningPiece)
        assertTrue(drawn(at(62, newMapAt(62))) >= before)
    }

    /** Field bug 2026-11-27: Madrid on Wi-Fi while the map server rebuilt (429) – the window said „Keine Internetverbindung“. */
    @Test fun aBusyServerIsSaidAsSuchNeverAsNoInternet() {
        val w = MapWait()
        w.update(listOf(a), mapOf(a to CellState.Queued(1, 60)), emptyMap(), null, null, 0)
        val busy = "The map server is busy – trying again later."
        val s = w.update(listOf(a), mapOf(a to CellState.Offline(busy, serverSide = true)), emptyMap(), null, null, 10_000)!!
        assertEquals(MapLoadUi.Kind.SERVER, s.kind)
        assertEquals("the server's own words", busy, s.line)
        assertTrue("it waits like offline: the bar stands", s.paused)
        // a real offline cell beside it: then the phone is offline – that is the fact to say
        val both = MapWait().update(listOf(a, b), mapOf(a to CellState.Offline(busy, serverSide = true), b to CellState.Offline("No connection")),
            emptyMap(), null, null, 0)!!
        assertEquals(MapLoadUi.Kind.OFFLINE, both.kind)
    }

    @Test fun aSearchedPlaceIsNotYourArea() {
        assertEquals("Map for your area", MapLoadUi(MapLoadUi.Kind.LOADING, 10, null).title)
        assertEquals("Map for this place", MapLoadUi(MapLoadUi.Kind.LOADING, 10, null, here = false).title)
        assertEquals("The map for this place could not be loaded", MapLoadUi(MapLoadUi.Kind.FAILED, 10, null, here = false).title)
    }

    @Test fun failureIsPlainAndOnlyWhenNothingElseGoesOn() {
        val f = MapWait().update(listOf(a), mapOf(a to CellState.Failed("This area could not be prepared (tippecanoe exit 1).", true)),
            emptyMap(), null, null, 0)!!
        assertEquals(MapLoadUi.Kind.FAILED, f.kind)
        assertTrue(f.retryable)
        assertFalse(f.line!!.contains("tippecanoe"))
        assertEquals("The map for your area could not be loaded", f.title)
        val going = MapWait().update(listOf(a, b), mapOf(a to CellState.Failed("x"), b to CellState.Queued(1, 60)), emptyMap(), null, null, 0)!!
        assertEquals(MapLoadUi.Kind.PREPARING, going.kind)
        val offline = MapWait().update(listOf(a, b), mapOf(a to CellState.Offline("x"), b to CellState.Queued(1, 60)), emptyMap(), null, null, 0)!!
        assertEquals(MapLoadUi.Kind.OFFLINE, offline.kind)
    }

    @Test fun regionsSizesAndTheEnd() {
        val w = MapWait()
        val ui = w.update(listOf(a, b), mapOf(a to CellState.Downloading(6 * mb, 12 * mb), b to CellState.Building("base", 0.0, 60)),
            emptyMap(), null, null, 0)!!
        assertEquals(2, ui.regions)
        assertEquals("the built area has no size yet", LoadAmount(12 * mb, 6 * mb, unknownAreas = 1), ui.amount)
        assertEquals("one region loads while the other is prepared: loading runs (Chriss 2026-11-29)", MapLoadUi.Kind.LOADING, ui.kind)
        assertEquals("1 map area · 9 MB", MapLoads.askText(1, LoadAmount(9 * mb)))
        assertEquals(100, w.update(listOf(a, b), mapOf(a to CellState.Ready("v"), b to CellState.Ready("v")), emptyMap(), null, null, 1000)!!.percent)
        assertNull(w.update(listOf(a, b), mapOf(a to CellState.Ready("v"), b to CellState.Ready("v")), emptyMap(), null, null, 2000))
    }

    /** Map and routing data: one row „loading map“; the routing file's rewrite is part of the join. */
    @Test fun routingDataIsPartOfTheLoadingStep() {
        val w = MapWait()
        val ui = w.update(listOf(a), mapOf(a to CellState.Downloading(5 * mb, 10 * mb)), emptyMap(), routing(2 * mb, 10 * mb), null, 0)!!
        assertTrue(ui.routing)
        assertEquals(LoadAmount(20 * mb, 7 * mb), ui.amount)
        assertEquals(listOf("prepared", "loading map", "add to the map"), ui.steps.map { it.label })
        assertEquals("loading", ui.steps[1].short)
        // the map is in, the routing file is still written: the join step
        val joining = w.update(listOf(a), mapOf(a to CellState.Ready("v")), emptyMap(),
            routing(10 * mb, 10 * mb).copy(writing = true, written = 0.5), null, 5_000)!!
        assertEquals(MapLoadUi.Kind.FINISHING, joining.kind)
        // all there
        assertEquals(100, w.update(listOf(a), mapOf(a to CellState.Ready("v")), emptyMap(), null, null, 6_000)!!.percent)
        assertNull(w.update(listOf(a), mapOf(a to CellState.Ready("v")), emptyMap(), null, null, 7_000))
    }

    @Test fun onlyRoutingData() {
        val ui = MapWait().update(emptyList(), emptyMap(), emptyMap(), routing(3 * mb, 10 * mb), null, 0)!!
        assertEquals(0, ui.regions)
        assertEquals(MapLoadUi.Kind.LOADING, ui.kind)
        assertEquals(listOf("loading map", "add to the map"), ui.steps.map { it.label })
        assertEquals("for the user it is the map", "Map for this area", ui.title)
        val off = MapWait().update(emptyList(), emptyMap(), emptyMap(), routing(0, 200 * mb, Phase.OFFLINE), null, 0)!!
        assertEquals(MapLoadUi.Kind.OFFLINE, off.kind)
        val failed = MapWait().update(emptyList(), emptyMap(), emptyMap(), routing(0, 200 * mb, Phase.FAILED), null, 0)!!
        assertEquals(MapLoadUi.Kind.FAILED, failed.kind)
        assertTrue(failed.retryable)
        assertNull(MapWait().update(emptyList(), emptyMap(), emptyMap(), null, null, 0))
    }

    /** The learned shares decide where each step's part of the bar ends: a slow joiner's join takes more of the bar. Nothing built: its share is only the asking. */
    @Test fun learnedSharesWeighTheSteps() {
        val slowJoin = StepShares.bounded(0.2, 0.3, 0.5)
        val ui = MapWait(slowJoin).update(listOf(a), mapOf(a to CellState.Installing), emptyMap(), null, null, 0)!!
        assertTrue("join begins at 40 %: ${ui.percent}", ui.percent in 39..42)
        val def = MapWait().update(listOf(a), mapOf(a to CellState.Installing), emptyMap(), null, null, 0)!!
        assertTrue("join begins at 73 %: ${def.percent}", def.percent in 71..74)
    }

    @Test fun planIsRecalculatedWhenRoutingDataArrives() {
        assertTrue(RoutingLoads.recalcOnArrival(AppMode.PLAN, onTour = false, points = 2))
        assertFalse(RoutingLoads.recalcOnArrival(AppMode.PLAN, onTour = false, points = 1))
        assertFalse(RoutingLoads.recalcOnArrival(AppMode.PLAN, onTour = true, points = 3))
        assertFalse(RoutingLoads.recalcOnArrival(AppMode.NAVIGATE, onTour = false, points = 3))
    }
}
