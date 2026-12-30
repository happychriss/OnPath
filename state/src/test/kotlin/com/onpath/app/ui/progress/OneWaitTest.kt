package com.onpath.app.ui.progress

import com.onpath.app.domain.LoadStep
import com.onpath.app.domain.WaitStep
import com.onpath.app.domain.WaitStepState
import com.onpath.app.domain.WaitSteps
import com.onpath.app.ui.LoadAmount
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

    /** „OK“: the box goes, loading and routing go on – and the chip takes over at once. */
    @Test fun toTheBackgroundTheChipTakesOver() {
        val w = OneWait()
        w.next(OneWait.In(map = mapLoading), 0)
        assertEquals(OneWait.Sign.BOX, w.next(OneWait.In(map = mapLoading), WaitForm.MAP_MS).sign)
        w.toBackground()
        val s = w.next(OneWait.In(map = mapLoading, route = route()), 1_100)
        assertEquals(OneWait.Sign.NONE, s.sign)
        assertFalse(s.chipSilent)
        for (t in 1_200L..30_000L step 100) assertEquals("not back while the same wait goes on", OneWait.Sign.NONE, w.next(OneWait.In(map = mapJoining), t).sign)
        w.next(OneWait.In(), 40_000) // that wait is over
        w.next(OneWait.In(map = mapLoading), 50_000)
        assertEquals("a new wait opens its box again", OneWait.Sign.BOX, w.next(OneWait.In(map = mapLoading), 51_000).sign)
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

        // a held spot is measured, its point is set, the route runs: one pill from the hold on, the box 5 s after the hold (Chriss 2026-12-29)
        val h = OneWait()
        for (t in 0L..7_000L step 100) {
            val s = h.next(if (t < 1_500) OneWait.In(measuring = true) else OneWait.In(route = route(5)), t).sign
            val want = when { t < WaitForm.LOOP_MS -> OneWait.Sign.NONE; t < WaitForm.BOX_MS -> OneWait.Sign.PILL; else -> OneWait.Sign.BOX }
            assertEquals("hold, at $t", want, s)
        }
        // the measure ends in the question stop / goal: the pill goes at once and nothing of it comes back
        val q = OneWait()
        for (t in 0L..700L step 100) q.next(OneWait.In(measuring = true), t)
        for (t in 800L..3_000L step 100) assertEquals("question, at $t", OneWait.Sign.NONE, q.next(OneWait.In(), t).sign)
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

    /** (4) the map part counts as done only when joined (the map window gives null then): 100 % downloaded is still „Karte laden“. */
    @Test fun theMapPartIsDoneOnlyWhenJoined() {
        val w = OneWait()
        w.next(OneWait.In(map = mapLoading, day = 1), 0)
        val s = w.next(OneWait.In(map = mapJoining.copy(percent = 100), route = route(), day = 1), 1_000)
        assertEquals(listOf(WaitStepState.NOW, WaitStepState.LATER), s.window!!.steps.map { it.state })
        val joined = w.next(OneWait.In(map = null, route = route(), day = 1), 2_000)
        assertEquals(listOf(WaitStepState.DONE, WaitStepState.NOW), joined.window!!.steps.map { it.state })
        assertEquals("the box stays open until the route is computed too", OneWait.Sign.BOX, joined.sign)
    }

    /** The box closes only when the maps are joined AND the route is computed: the last picture at 100 %, all ticked, then nothing. */
    @Test fun closesOnlyWhenJoinedAndRouted() {
        val w = OneWait()
        w.next(OneWait.In(map = mapLoading, day = 1), 0)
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
            // the join counts to „Karte laden“: no tick while a batch is still joined, and never back once everything is in
            assertEquals("step $i: $rows", if (m == null) WaitStepState.DONE else WaitStepState.NOW, rows[0].state)
        }
    }

    /** The plain map window (no route) and the route's own window keep their faces; the steps rule holds in the map window too. */
    @Test fun theMapWindowsStepsNeverShowEarlierRowsEmpty() {
        val many = MapLoadUi(MapLoadUi.Kind.FINISHING, 80, null, regions = 5, done = emptySet())
        assertEquals(listOf(WaitStepState.DONE, WaitStepState.DONE, WaitStepState.NOW), many.steps.map { it.state })
        val loading = MapLoadUi(MapLoadUi.Kind.LOADING, 50, null, regions = 5, done = emptySet())
        assertEquals(listOf(WaitStepState.DONE, WaitStepState.NOW, WaitStepState.LATER), loading.steps.map { it.state })
    }

    /** Variant A's words: „Tag 1 wird vorbereitet“, the two rows (Chriss), the trip's other maps. */
    @Test fun theDaysBoxSaysItsWords() {
        val w = OneWait()
        w.next(OneWait.In(map = mapLoading, day = 1), 0)
        val s = w.next(OneWait.In(map = mapLoading, day = 1), 1_000)
        val win = s.window!!
        assertEquals("Tag 1 wird vorbereitet", win.title)
        assertEquals(listOf("Karte laden", "Route berechnen"), win.steps.map(WaitStep::label))
        assertEquals(MapLoadUi.MULTIDAY_TEXT, win.note)
        assertEquals(OneWait.Content.FLOW, s.content)
        assertTrue(win.steps.size <= WaitSteps.MAX)
        // a plain route that needs maps keeps the existing title
        val plain = OneWait().also { it.next(OneWait.In(map = mapLoading.copy(multiDay = false)), 0) }
        val r = plain.next(OneWait.In(map = mapLoading.copy(multiDay = false)), 1_000)
        assertEquals("Karten entlang der Route", r.window!!.title)
    }

    /**
     * Chriss 2026-12-05 16:51: a day while the server builds an area shows the same build window as everywhere – „Karten für
     * eine neue Gegend“, the build text, the bar, no rows, no second time line, how much it is at most; once nothing is built any more (only
     * loading or the route) „Tag N wird vorbereitet“ with its two rows again. A pause or a failure stays as it was.
     */
    @Test fun aDayWhileTheServerBuildsShowsTheBuildWindow() {
        val one = MapLoadUi(MapLoadUi.Kind.PREPARING, 8, 720, regions = 1, asked = true, route = true, multiDay = true,
            building = true, buildingAreas = 1, buildEtaS = 720, amount = com.onpath.app.ui.LoadAmount(0, unknownAreas = 1))
        val w = OneWait()
        w.next(OneWait.In(map = one, day = 2), 0)
        val s = w.next(OneWait.In(map = one, day = 2), 1_000).window!!
        assertEquals(MapLoadUi.BUILD_TITLE, s.title)
        // exactly the build window without a day: the build text alone, no multi-day sentence in front
        val noDay = OneWait().also { it.next(OneWait.In(map = one), 0) }.next(OneWait.In(map = one), 1_000).window!!
        assertEquals(noDay.note, s.note)
        assertEquals(one.buildText, s.note)
        assertEquals(emptyList<WaitStep>(), s.steps)
        assertNull(s.line)
        assertEquals(one.amount!!.text, s.count)
        assertTrue(s.bar)
        // the build is over, the area loads: the day's box again with its two rows and its line
        val loads = one.copy(kind = MapLoadUi.Kind.LOADING, percent = 40, building = false)
        val d = w.next(OneWait.In(map = loads, day = 2), 1_000).window!!
        assertEquals("Tag 2 wird vorbereitet", d.title)
        assertEquals(listOf("Karte laden", "Route berechnen"), d.steps.map(WaitStep::label))
        assertEquals(loads.line, d.line)
        assertEquals(MapLoadUi.MULTIDAY_TEXT, d.note)
        // paused while building: as before – the day's box, its rows, the pause line, no build words
        val paused = one.copy(kind = MapLoadUi.Kind.OFFLINE)
        val p = OneWait().also { it.next(OneWait.In(map = paused, day = 2), 0) }.next(OneWait.In(map = paused, day = 2), 1_000).window!!
        assertEquals("Tag 2 wird vorbereitet", p.title)
        assertEquals(listOf("Karte laden", "Route berechnen"), p.steps.map(WaitStep::label))
        assertEquals(paused.line, p.line)
        assertEquals(MapLoadUi.MULTIDAY_TEXT, p.note)
        // failed while building: the map's own failure window, as before
        val failed = one.copy(kind = MapLoadUi.Kind.FAILED, reason = "x")
        val f = OneWait().also { it.next(OneWait.In(map = failed, day = 2), 0) }.next(OneWait.In(map = failed, day = 2), 1_000).window!!
        assertEquals(failed.window, f)
    }

    /**
     * Captain 2026-12-05: the day's box as the map window – same note, same hint and mobile line. Since Chriss 2026-12-05 16:51
     * a day while the server builds (here 1 of 4 areas, 9 min) is the build window itself: its title, the build text, no rows,
     * no line – also when it runs late; hint and mobile line stay.
     */
    @Test fun theBuildNoticeAndTheLateLineAsInTheMapWindow() {
        val building = mapLoading.copy(regions = 4, regionsDone = 3, building = true, buildingAreas = 1, buildEtaS = 540, secondsLeft = 600)
        val w = OneWait()
        w.next(OneWait.In(map = building, day = 1), 0)
        val s = w.next(OneWait.In(map = building, day = 1), 1_000).window!!
        assertEquals("Neue Karte für diese Gegend", s.title)
        assertEquals("one text, no number in it (Fassung C)", MapLoadUi.BUILD_NEW_TEXT, s.note)
        assertEquals("the countdown at the bar's right end", "Etwa 10 Min.", s.barLabel)
        assertNull(s.line)
        assertEquals(emptyList<WaitStep>(), s.steps)
        val late = building.copy(late = true, failed = 1, mobile = true)
        val l = w.next(OneWait.In(map = late, day = 1), 1_000).window!!
        assertNull(l.line)
        assertEquals(late.buildText, l.note)
        assertEquals("late: words, no number it cannot keep", "Dauert noch etwas", l.barLabel)
        assertEquals(late.window.hint, l.hint)
        assertEquals(late.window.mobileLine, l.mobileLine)
        // a plain route that needs maps (no other days): the new build window – its title, the one text, no rows, no line
        val one = MapLoadUi(MapLoadUi.Kind.PREPARING, 8, null, regions = 1, asked = true, route = true, building = true)
        val p = OneWait().also { it.next(OneWait.In(map = one), 0) }.next(OneWait.In(map = one), 1_000).window!!
        assertEquals("Neue Karte für diese Gegend", p.title)
        assertEquals(MapLoadUi.BUILD_NEW_TEXT, p.note)
        assertEquals(emptyList<WaitStep>(), p.steps)
        assertEquals(null, p.line)
        assertEquals("no estimate: words, never nothing (Chriss 2026-12-26)", "Ein paar Minuten", p.barLabel)
    }

    /** A searched place, then „Hierhin“: the map's own window, then the route's – one box on, never a flow title for a place. */
    @Test fun aPlacesMapThenItsRouteIsOneBoxOn() {
        val place = MapLoadUi(MapLoadUi.Kind.LOADING, 40, 20, regions = 1, asked = true, here = false)
        val w = OneWait()
        w.next(OneWait.In(map = place), 0)
        assertEquals(OneWait.Content.MAP, w.next(OneWait.In(map = place), 1_000).content)
        val r = w.next(OneWait.In(route = route()), 1_500)
        assertEquals(OneWait.Sign.BOX, r.sign)
        assertEquals(OneWait.Content.ROUTE, r.content)
        // done: the route's box goes soon (≥ 1 s shown), it does not stand 1.5 s
        w.next(OneWait.In(), 2_000)
        assertEquals(OneWait.Sign.NONE, w.next(OneWait.In(), 1_500 + OneWait.ROUTE_HOLD_MS + 100).sign)
        // a map alone, held until it was drawn: nothing is left to say, its box goes as soon
        val m = OneWait()
        m.next(OneWait.In(map = place), 0)
        m.next(OneWait.In(map = place), 1_000)
        assertTrue("the ring turns", m.next(OneWait.In(map = place.copy(percent = 100, drawing = true)), 2_000).window!!.busy)
        assertEquals(OneWait.Sign.BOX, m.next(OneWait.In(), 2_000 + OneWait.ROUTE_HOLD_MS - 100).sign)
        assertEquals(OneWait.Sign.NONE, m.next(OneWait.In(), 2_000 + OneWait.ROUTE_HOLD_MS + 100).sign)
    }

    /**
     * Chriss 2026-12-05 („Im Prinzip reicht es doch Karte laden und Route berechnen.“): every box of this owner has exactly
     * two rows in every phase – prepare, download, join, route, done –; a map alone says „Karte laden“ (+ „Route berechnen“
     * once a run is on), a failure keeps its face.
     */
    @Test fun exactlyTwoStepsInEveryPhase() {
        val w = OneWait()
        val prepare = mapLoading.copy(kind = MapLoadUi.Kind.PREPARING, percent = 5)
        w.next(OneWait.In(map = prepare, day = 2), 0)
        val phases = listOf(prepare to null, mapLoading to null, mapJoining to null, mapJoining.copy(percent = 100) to route(), null to route(60), null to null)
        phases.forEachIndexed { i, (m, r) ->
            val win = w.next(OneWait.In(map = m, route = r, day = 2), 1_000L + 1_000L * i).window!!
            assertEquals("phase $i", listOf("Karte laden", "Route berechnen"), win.steps.map(WaitStep::label))
            assertEquals("Tag 2 wird vorbereitet", win.title)
        }
        // a plain route that needs maps (no trip): the same two rows
        val plain = mapLoading.copy(multiDay = false)
        val p = OneWait().also { it.next(OneWait.In(map = plain), 0) }.next(OneWait.In(map = plain.copy(kind = MapLoadUi.Kind.FINISHING)), 1_000).window!!
        assertEquals(listOf("Karte laden", "Route berechnen"), p.steps.map(WaitStep::label))
        // a place's map alone: „Karte laden“ running through the join, never „einfügen“; with a run on, „Route berechnen“ after it
        val place = MapLoadUi(MapLoadUi.Kind.FINISHING, 90, 12, regions = 1, asked = true, here = false)
        val m = OneWait()
        m.next(OneWait.In(map = place), 0)
        val alone = m.next(OneWait.In(map = place), 1_000)
        assertEquals(OneWait.Content.MAP, alone.content)
        assertEquals(listOf(WaitStep("Karte laden", WaitStepState.NOW)), alone.window!!.steps)
        assertEquals("the window's other lines stay", place.window.copy(steps = alone.window!!.steps), alone.window)
        val withRun = m.next(OneWait.In(map = place, route = route()), 1_500).window!!
        assertEquals(listOf(WaitStep("Karte laden", WaitStepState.NOW), WaitStep("Route berechnen", WaitStepState.LATER)), withRun.steps)
        val failed = place.copy(kind = MapLoadUi.Kind.FAILED)
        assertEquals(failed.window, OneWait().next(OneWait.In(map = failed), 0).window)
    }

    /**
     * „Karte laden“ is the maps' one bar over building, loading and joining (Chriss 2026-12-27): it goes on through the insert into
     * the map store (12–27 s on the S10), and „Karte laden“ gets its tick only when everything is joined.
     */
    @Test fun theMapPieceIsTheMapsOneBar() {
        val w = OneWait()
        var now = 0L
        fun at(t: Long, percent: Int, got: Long, m: MapLoadUi = mapLoading): WaitWindowUi? {
            var win: WaitWindowUi? = null
            while (now <= t) { win = w.next(OneWait.In(map = m.copy(percent = percent, secondsLeft = 30, amount = LoadAmount(100, got)), day = 1), now).window; now += 500 }
            return win
        }
        val asked = at(4_000, 20, 0)!!
        assertEquals("two pieces, building fills the first", Triple(2, 0, 0.1f), Triple(asked.pieces, asked.piecesDone, asked.pieceFill))
        assertEquals(0.15f, at(5_000, 30, 40)!!.pieceFill, 1e-4f)
        assertEquals(0.3f, at(16_000, 60, 80)!!.pieceFill, 1e-4f)
        assertEquals("never back", 0.3f, at(16_500, 50, 80)!!.pieceFill, 1e-4f)
        for (s in 0..27) {
            val win = at(17_000L + s * 1_000L, 60 + s, 100, mapJoining)!!
            assertEquals("second $s of the insert: no tick at „Karte laden“", WaitStepState.NOW, win.steps[0].state)
            assertEquals("second $s: the bar goes on", (60 + s) / 200f, win.pieceFill, 1e-4f)
            assertEquals("the time left at the bar's right end", com.onpath.app.domain.TimeLeft.barLabel(30), win.barLabel)
        }
        val joined = w.next(OneWait.In(map = null, route = route(), day = 1), 45_000).window!!
        assertEquals(WaitStepState.DONE, joined.steps[0].state)
        assertEquals("the first piece is full with the join", 1, joined.piecesDone)
    }

    /** „Abbrechen“ / „Schließen“: the box goes at once – no last picture, no second. */
    @Test fun cancelClosesAtOnce() {
        val w = OneWait()
        for (t in 0L..6_000L step 100) w.next(OneWait.In(route = route()), t)
        w.stop()
        assertEquals(OneWait.Sign.NONE, w.next(OneWait.In(), 6_100).sign)
    }

    /** A question goes first: no sign beside it; the map wait the user asked for opens its box at 1 s without a pill (Chriss 2026-12-11); the route alone pills first. */
    @Test fun theFacesFollowWaitForm() {
        val w = OneWait()
        for (t in listOf(0L, 300L, 400L, 999L)) assertEquals("$t: nothing, no pill", OneWait.Sign.NONE, w.next(OneWait.In(map = mapLoading), t).sign)
        assertEquals(OneWait.Sign.BOX, w.next(OneWait.In(map = mapLoading), 1_000).sign)
        val quick = OneWait()
        for (t in 0L..900L step 100) quick.next(OneWait.In(map = mapLoading), t)
        for (t in 1_000L..6_000L step 100) assertEquals("a map there within 1 s never shows a box", OneWait.Sign.NONE, quick.next(OneWait.In(), t).sign)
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
        // the map came in while the search was open: no box with its last picture after it (Chriss 2026-12-28)
        for (t in 20_500L..30_000L step 500) assertEquals(OneWait.Sign.NONE, b.next(OneWait.In(blocked = true), t).sign)
        for (t in 30_500L..33_000L step 500) assertEquals("at $t", OneWait.Sign.NONE, b.next(OneWait.In(), t).sign)
        assertEquals(LoadStep.DOWNLOAD, mapLoading.step)
    }

    /**
     * Captain 2026-12-05 (review pictures): a place's map while the server builds it showed „● Karte laden“ under the build
     * text – [OneWait]'s map window put the rows back. The approved picture (Chriss 2026-12-05, nachher2): title, one text, the
     * bar, no step rows – also with a route run seen.
     */
    @Test fun aPlaceBuiltHasNoStepRowsInTheMapWindow() {
        val built = MapLoadUi(MapLoadUi.Kind.PREPARING, 8, 720, regions = 1, here = false, asked = true, building = true, buildEtaS = 720)
        val w = OneWait()
        w.next(OneWait.In(map = built), 0)
        val s = w.next(OneWait.In(map = built), 1_000)
        assertEquals(OneWait.Content.MAP, s.content)
        assertEquals("Neue Karte für diese Gegend", s.window!!.title)
        assertEquals(MapLoadUi.BUILD_NEW_TEXT, s.window!!.note)
        // the app folds that text behind the question of the first map (owner); every other window stays as it is
        val folded = FirstMapWhy.folded(s.window!!)
        assertEquals(listOf(null, "Warum dauert es länger?", MapLoadUi.BUILD_NEW_TEXT), listOf(folded.note, folded.question, folded.answer))
        assertEquals("Etwa 12 Min.", s.window!!.barLabel)
        assertEquals("no step rows while built", emptyList<WaitStep>(), s.window!!.steps)
        assertNull(s.window!!.line)
        assertEquals("with a run seen too", emptyList<WaitStep>(), w.next(OneWait.In(map = built, route = route()), 1_000).window!!.steps)
    }

    /** Paused (no network, Wi-Fi, the server busy) while an area is built: the old window – its title, its row, its line, no build text. */
    @Test fun pausedWhileBuiltShowsTheOldWindow() {
        for (kind in listOf(MapLoadUi.Kind.OFFLINE, MapLoadUi.Kind.WIFI, MapLoadUi.Kind.SERVER)) {
            val paused = MapLoadUi(kind, 30, null, regions = 1, here = false, asked = true, building = true, buildEtaS = 600, reason = "Der Kartenserver ist ausgelastet")
            assertFalse("$kind: no build window", paused.newBuild)
            assertEquals("$kind: MapLoadUi's window", paused.title, paused.window.title)
            assertNull("$kind: no build text", paused.window.note)
            assertEquals("$kind: its line", paused.line, paused.window.line)
            val w = OneWait()
            w.next(OneWait.In(map = paused), 0)
            val s = w.next(OneWait.In(map = paused), 1_500).window!!
            assertEquals("$kind: the old title", "Karte für diesen Ort", s.title)
            assertEquals("$kind: the old row", listOf(WaitStep("Karte laden", WaitStepState.NOW)), s.steps)
            assertNull("$kind: no build text", s.note)
            assertEquals(paused.line, s.line)
        }
    }

    /** Failed while it was built: the old failure window (its title, its reason, no bar, no build text). */
    @Test fun failedWhileBuiltShowsTheOldWindow() {
        val failed = MapLoadUi(MapLoadUi.Kind.FAILED, 30, null, "Konnte nicht geladen werden", retryable = true, regions = 1, here = false, asked = true,
            building = true, buildEtaS = 600)
        assertFalse(failed.newBuild)
        val s = OneWait().next(OneWait.In(map = failed), 0).window!!
        assertEquals(failed.window, s)
        assertEquals(failed.title, s.title)
        assertNull(s.note)
        assertEquals("Konnte nicht geladen werden", s.line)
        assertFalse(s.bar)
    }
}
