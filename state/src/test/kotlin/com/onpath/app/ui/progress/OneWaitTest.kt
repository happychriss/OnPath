package com.onpath.app.ui.progress

import com.onpath.app.domain.LoadStep
import com.onpath.app.domain.WaitStep
import com.onpath.app.domain.WaitStepState
import com.onpath.app.domain.WaitSteps
import com.onpath.app.ui.MapLoadUi
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.Locale

/**
 * The one owner of the wait sign on the Plan map ([OneWait], owner's variant A 2026-12-04, item route-not-ready rule 3): the
 * five rules – one sign at a time, none goes again within a second, a new routing run resets nothing, the map counts as done
 * only when joined, earlier steps never empty while a later one runs.
 */
class OneWaitTest {
    private val before = Locale.getDefault()
    @Before fun german() = Locale.setDefault(Locale.GERMANY)
    @After fun back() = Locale.setDefault(before)

    private val mapLoading = MapLoadUi(MapLoadUi.Kind.LOADING, 30, 40, regions = 3, routing = true, asked = true, route = true, multiDay = true)
    private val mapJoining = mapLoading.copy(kind = MapLoadUi.Kind.FINISHING, percent = 90)
    private fun route(pct: Int = 20) = RouteWaitUi(pct, WaitSteps.of(listOf("A → B" to null, "prüfen" to null), 0), null, elapsedS = 3)
    private fun signs(w: OneWait, from: Long, to: Long, step: Long = 100, input: (Long) -> OneWait.In): List<OneWait.Shown> =
        (from..to step step).map { t -> w.next(input(t), t) }

    /** (1) never two signs: the pill, the box and the chip exclude each other – the chip is silent for the whole wait. */
    @Test fun neverTwoSignsAtOnce() {
        val w = OneWait()
        for (s in signs(w, 0, 20_000) { OneWait.In(route = route()) }) {
            assertFalse("a pill beside the box: $s", s.sign == OneWait.Sign.BOX && s.pill != null)
            assertTrue("the chip speaks during the wait: $s", s.chipSilent)
            if (s.sign == OneWait.Sign.PILL) assertNull(s.window)
        }
        val after = w.next(OneWait.In(), 30_000)
        assertEquals(OneWait.Sign.NONE, after.sign)
        assertFalse("after the wait the chip takes over", after.chipSilent)
    }

    /** „Im Hintergrund laden“: the box goes, loading and routing go on – and the chip takes over at once. */
    @Test fun toTheBackgroundTheChipTakesOver() {
        val w = OneWait()
        w.next(OneWait.In(map = mapLoading), 0)
        assertEquals(OneWait.Sign.BOX, w.next(OneWait.In(map = mapLoading), 500).sign)
        w.toBackground()
        val s = w.next(OneWait.In(map = mapLoading, route = route()), 600)
        assertEquals(OneWait.Sign.NONE, s.sign)
        assertFalse(s.chipSilent)
        for (t in 700L..30_000L step 100) assertEquals("not back while the same wait goes on", OneWait.Sign.NONE, w.next(OneWait.In(map = mapJoining), t).sign)
        w.next(OneWait.In(), 40_000) // that wait is over
        w.next(OneWait.In(map = mapLoading), 50_000)
        assertEquals("a new wait opens its box again", OneWait.Sign.BOX, w.next(OneWait.In(map = mapLoading), 50_500).sign)
    }

    /** (2) no sign disappears again within less than a second – a pill of 0.5 s stays its second, a box too. */
    @Test fun noSignGoesWithinASecond() {
        val w = OneWait()
        assertEquals(OneWait.Sign.NONE, w.next(OneWait.In(route = route()), 0).sign)
        assertEquals(OneWait.Sign.PILL, w.next(OneWait.In(route = route()), 500).sign)
        assertEquals("the run ended at 0.6 s: the pill stays", OneWait.Sign.PILL, w.next(OneWait.In(), 600).sign)
        assertEquals(OneWait.Sign.PILL, w.next(OneWait.In(), 1_400).sign)
        assertEquals(OneWait.Sign.NONE, w.next(OneWait.In(), 1_600).sign)
        // every sign shown lasts ≥ 1 s, whatever the input does
        val v = OneWait()
        var shownSince = -1L; var last = OneWait.Sign.NONE
        for (t in 0L..30_000L step 50) {
            val on = (t / 700) % 3 != 2L // on 1.4 s, off 0.7 s
            val s = v.next(OneWait.In(route = if (on) route() else null), t).sign
            if (s != last) {
                if (last != OneWait.Sign.NONE && s.ordinal < last.ordinal) assertTrue("$last went after ${t - shownSince} ms", t - shownSince >= OneWait.MIN_SHOW_MS)
                shownSince = t; last = s
            }
        }
    }

    /** (3) a new routing run (an edit, routing data arriving) does not reset the display: the box stays, its clock goes on. */
    @Test fun aNewRoutingRunDoesNotResetTheDisplay() {
        val w = OneWait()
        for (t in 0L..6_000L step 100) w.next(OneWait.In(route = route(40)), t)
        assertEquals(OneWait.Sign.BOX, w.next(OneWait.In(route = route(40)), 6_100).sign)
        // the old run ends, a new one starts 300 ms later at 0 % – today the box vanished for 5 s here
        for (t in 6_200L..6_400L step 100) assertEquals(OneWait.Sign.BOX, w.next(OneWait.In(), t).sign)
        for (t in 6_500L..12_000L step 100) assertEquals("at $t", OneWait.Sign.BOX, w.next(OneWait.In(route = route(5)), t).sign)
    }

    /** The flow's bar never goes back – also when a new run starts at 0 or a step's own number drops. */
    @Test fun theBarNeverGoesBack() {
        val w = OneWait()
        var last = 0
        w.next(OneWait.In(map = mapLoading.copy(percent = 5), day = 1), 0)
        val script = listOf(mapLoading.copy(percent = 10) to null, mapLoading.copy(percent = 60) to null, mapJoining.copy(percent = 95) to route(10),
            null to route(50), null to route(0), null to route(80))
        script.forEachIndexed { i, (m, r) ->
            val s = w.next(OneWait.In(map = m, route = r, day = 1), 1_000L * (i + 1))
            val p = s.window!!.percent
            assertTrue("step $i: $p < $last", p >= last); last = p
        }
    }

    /** (4) the map part counts as done only when joined (the map window gives null then): 100 % downloaded is still „einfügen“. */
    @Test fun theMapPartIsDoneOnlyWhenJoined() {
        val w = OneWait()
        w.next(OneWait.In(map = mapLoading, day = 1), 0)
        val s = w.next(OneWait.In(map = mapJoining.copy(percent = 100), route = route(), day = 1), 1_000)
        assertEquals(WaitStepState.NOW, s.window!!.steps[1].state)
        assertEquals(WaitStepState.LATER, s.window!!.steps[2].state)
        val joined = w.next(OneWait.In(map = null, route = route(), day = 1), 2_000)
        assertEquals(listOf(WaitStepState.DONE, WaitStepState.DONE, WaitStepState.NOW), joined.window!!.steps.map { it.state })
        assertEquals("the box stays open until the route is computed too", OneWait.Sign.BOX, joined.sign)
    }

    /** The box closes only when the maps are joined AND the route is computed: the last picture at 100 %, all ticked, then nothing. */
    @Test fun closesOnlyWhenJoinedAndRouted() {
        val w = OneWait()
        w.next(OneWait.In(map = mapLoading, day = 1), 500)
        // route done before the maps: the box stays for the maps
        assertEquals(OneWait.Sign.BOX, w.next(OneWait.In(map = mapJoining, route = route(), day = 1), 1_000).sign)
        assertEquals(OneWait.Sign.BOX, w.next(OneWait.In(map = mapJoining, day = 1), 2_000).sign)
        val done = w.next(OneWait.In(), 3_000)
        assertEquals("the done picture", OneWait.Sign.BOX, done.sign)
        assertEquals(100, done.window!!.percent)
        assertTrue(done.window!!.steps.all { it.state == WaitStepState.DONE })
        assertEquals(OneWait.Sign.NONE, w.next(OneWait.In(), 3_000 + OneWait.GAP_MS + 1).sign)
    }

    /** (5) never an earlier step empty while a later one runs – the phase only goes forward. */
    @Test fun earlierStepsNeverEmpty() {
        val w = OneWait()
        w.next(OneWait.In(map = mapLoading, day = 1), 0)
        val inputs = listOf(mapLoading, mapJoining, mapLoading /* a next batch loads */, mapJoining, null)
        inputs.forEachIndexed { i, m ->
            val rows = w.next(OneWait.In(map = m, route = if (m == null) route() else null, day = 1), 1_000L * (i + 1)).window!!.steps
            val now = rows.indexOfFirst { it.state == WaitStepState.NOW }
            if (now > 0) assertTrue("step $i: $rows", rows.take(now).all { it.state == WaitStepState.DONE })
            if (i >= 1) assertTrue("never back to the loading row: $rows", rows[0].state == WaitStepState.DONE)
        }
    }

    /** The plain map window (no route) and the route's own window keep their faces; the steps rule holds in the map window too. */
    @Test fun theMapWindowsStepsNeverShowEarlierRowsEmpty() {
        val many = MapLoadUi(MapLoadUi.Kind.FINISHING, 80, null, regions = 5, done = emptySet())
        assertEquals(listOf(WaitStepState.DONE, WaitStepState.DONE, WaitStepState.NOW), many.steps.map { it.state })
        val loading = MapLoadUi(MapLoadUi.Kind.LOADING, 50, null, regions = 5, done = emptySet())
        assertEquals(listOf(WaitStepState.DONE, WaitStepState.NOW, WaitStepState.LATER), loading.steps.map { it.state })
    }

    /** Variant A's words: „Tag 1 wird vorbereitet“, three rows at most, „Weitere Kartendaten lade ich im Hintergrund.“ */
    @Test fun theDaysBoxSaysItsWords() {
        val w = OneWait()
        w.next(OneWait.In(map = mapLoading, day = 1), 0)
        val s = w.next(OneWait.In(map = mapLoading, day = 1), 500)
        val win = s.window!!
        assertEquals("Tag 1 wird vorbereitet", win.title)
        assertEquals(listOf("lädt Karte + Routendaten", "einfügen", "Route berechnen"), win.steps.map(WaitStep::label))
        assertEquals("Weitere Kartendaten lade ich im Hintergrund.", win.note)
        assertEquals(OneWait.Content.FLOW, s.content)
        assertTrue(win.steps.size <= WaitSteps.MAX)
        // a plain route that needs maps keeps the existing title
        val plain = OneWait().also { it.next(OneWait.In(map = mapLoading.copy(multiDay = false)), 0) }
        val r = plain.next(OneWait.In(map = mapLoading.copy(multiDay = false)), 500)
        assertEquals("Karten entlang der Route", r.window!!.title)
    }

    /**
     * Captain 2026-12-05: the build notice („Für 1 von 4 Kartenbereichen … etwa 9 Minuten“) and „dauert etwas länger…“ stand in the
     * day's box exactly as in the map window – same note, same line, same hint and mobile line.
     */
    @Test fun theBuildNoticeAndTheLateLineAsInTheMapWindow() {
        val building = mapLoading.copy(regions = 4, regionsDone = 3, building = true, buildingAreas = 1, buildEtaS = 540, secondsLeft = 600)
        val w = OneWait()
        w.next(OneWait.In(map = building, day = 1), 0)
        val s = w.next(OneWait.In(map = building, day = 1), 500).window!!
        assertEquals(building.window.note, s.note)
        assertTrue(s.note!!, s.note!!.contains(MapLoadUi.buildNoteOf(4, 1, 540)) && s.note!!.startsWith(MapLoadUi.MULTIDAY_TEXT))
        assertEquals(building.window.line, s.line)
        val late = building.copy(late = true, failed = 1, mobile = true)
        val l = w.next(OneWait.In(map = late, day = 1), 1_000).window!!
        assertEquals("dauert etwas länger…", l.line)
        assertEquals(late.window.line, l.line)
        assertEquals(late.window.note, l.note)
        assertEquals(late.window.hint, l.hint)
        assertEquals(late.window.mobileLine, l.mobileLine)
        // a plain route that needs maps (no other days): the notice alone
        val one = MapLoadUi(MapLoadUi.Kind.PREPARING, 8, null, regions = 1, asked = true, route = true, building = true)
        val p = OneWait().also { it.next(OneWait.In(map = one), 0) }.next(OneWait.In(map = one), 500).window!!
        assertEquals(MapLoadUi.BUILD_TEXT, p.note)
    }

    /** A searched place, then „Hierhin“: the map's own window, then the route's – one box on, never a flow title for a place. */
    @Test fun aPlacesMapThenItsRouteIsOneBoxOn() {
        val place = MapLoadUi(MapLoadUi.Kind.LOADING, 40, 20, regions = 1, asked = true, here = false)
        val w = OneWait()
        w.next(OneWait.In(map = place), 0)
        assertEquals(OneWait.Content.MAP, w.next(OneWait.In(map = place), 500).content)
        val r = w.next(OneWait.In(route = route()), 1_000)
        assertEquals(OneWait.Sign.BOX, r.sign)
        assertEquals(OneWait.Content.ROUTE, r.content)
        // done: the route's box goes soon (≥ 1 s shown), it does not stand 1.5 s
        w.next(OneWait.In(), 1_500)
        assertEquals(OneWait.Sign.NONE, w.next(OneWait.In(), 1_000 + OneWait.ROUTE_HOLD_MS + 100).sign)
    }

    /** „Abbrechen“ / „Schließen“: the box goes at once – no last picture, no second. */
    @Test fun cancelClosesAtOnce() {
        val w = OneWait()
        for (t in 0L..6_000L step 100) w.next(OneWait.In(route = route()), t)
        w.stop()
        assertEquals(OneWait.Sign.NONE, w.next(OneWait.In(), 6_100).sign)
    }

    /** A question goes first: no sign beside it; the map wait the user asked for opens its box at 0.4 s without a pill; the route alone pills first. */
    @Test fun theFacesFollowWaitForm() {
        val w = OneWait()
        assertEquals(OneWait.Sign.NONE, w.next(OneWait.In(map = mapLoading), 0).sign)
        assertEquals(OneWait.Sign.NONE, w.next(OneWait.In(map = mapLoading), 300).sign)
        assertEquals(OneWait.Sign.BOX, w.next(OneWait.In(map = mapLoading), 400).sign)
        val q = OneWait()
        assertEquals(OneWait.Sign.NONE, q.next(OneWait.In(route = route(), question = true), 6_000).sign)
        val r = OneWait()
        r.next(OneWait.In(route = route()), 0)
        assertEquals(OneWait.Sign.PILL, r.next(OneWait.In(route = route()), 1_000).sign)
        assertNotNull(r.next(OneWait.In(route = route()), 1_100).pill)
        for (t in 1_200L..4_900L step 100) r.next(OneWait.In(route = route()), t)
        assertEquals(OneWait.Content.ROUTE, r.next(OneWait.In(route = route()), 5_000).content)
        // a failure at once
        assertEquals(OneWait.Sign.BOX, OneWait().next(OneWait.In(map = mapLoading.copy(kind = MapLoadUi.Kind.FAILED, asked = false)), 0).sign)
        // the setup / Settings over it: nothing shows, the wait is kept
        val b = OneWait()
        b.next(OneWait.In(map = mapLoading), 0)
        b.next(OneWait.In(map = mapLoading), 500)
        for (t in 1_000L..19_500L step 500) assertEquals(OneWait.Sign.NONE, b.next(OneWait.In(map = mapLoading, blocked = true), t).sign)
        assertEquals(OneWait.Sign.BOX, b.next(OneWait.In(map = mapLoading), 20_000).sign)
        assertEquals(LoadStep.DOWNLOAD, mapLoading.step)
    }
}
