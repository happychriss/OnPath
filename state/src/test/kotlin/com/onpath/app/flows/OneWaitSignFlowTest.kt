package com.onpath.app.flows

import com.onpath.app.domain.WaitSteps
import com.onpath.app.ui.MapLoadUi
import com.onpath.app.ui.progress.OneWait
import com.onpath.app.ui.progress.RouteWaitUi
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import kotlin.random.Random

/**
 * Flow 4 of the test review 2026-12-05 („Tests auf das Wesentliche“ (b), case „Fenster übereinander“, S10 0.18.19): one screen,
 * at most ONE wait sign. On the Plan map the signs that say „it is loading / calculating“ are the box, the pill, and – top
 * right – the offline chip, the trip's maps and the background maps' sign (MapScreen: `PlanWait.quiet(…)` for all three). The
 * one place that decides is [OneWait] (the app's PlanWaitHost feeds it, PlanWait hands its `chipSilent` to the top-right
 * signs). Checked here as a rule over long random days of waiting – maps of every kind (preparing, loading, joining, offline,
 * Wi-Fi, server busy, failed; a place, a route, a trip day), route runs, gaps, questions, the setup / Settings over the map,
 * „Im Hintergrund laden“, „Abbrechen“ – at every tick what the user can see:
 * - the box and the pill never together, each with its own content only;
 * - while the box or the pill shows, the top-right signs are silent (they would be the second sign);
 * - with a question open, or the setup / Settings over the map, no wait sign at all.
 * What a top-right sign shows on its own (no wait on) is not this rule. The planner page has one wait window and its pill
 * (loadoverlay.ts / waitfaces.ts, WebWaitFaces) and no top-right sign while it waits.
 */
class OneWaitSignFlowTest {
    private val saved = java.util.Locale.getDefault()
    @Before fun german() { java.util.Locale.setDefault(java.util.Locale.GERMANY) }
    @After fun back() { java.util.Locale.setDefault(saved) }

    private val kinds = MapLoadUi.Kind.entries
    private fun map(r: Random): MapLoadUi? = if (r.nextInt(3) == 0) null else MapLoadUi(
        kinds[r.nextInt(kinds.size)], r.nextInt(0, 100), if (r.nextBoolean()) r.nextInt(5, 600) else null,
        reason = if (r.nextBoolean()) "x" else null, regions = r.nextInt(0, 6), routing = r.nextBoolean(), regionsDone = r.nextInt(0, 3),
        here = r.nextBoolean(), building = r.nextBoolean(), multiDay = r.nextInt(4) == 0, asked = r.nextBoolean(), route = r.nextBoolean(),
        buildingAreas = r.nextInt(0, 3), buildEtaS = if (r.nextBoolean()) r.nextInt(30, 900) else null)
    private fun route(r: Random): RouteWaitUi? = if (r.nextInt(3) == 0) null else
        RouteWaitUi(r.nextInt(0, 100), WaitSteps.of(listOf("A → B" to null, "prüfen" to null), r.nextInt(0, 2)), null, elapsedS = r.nextInt(0, 60))

    /** One random day of waiting: [ticks] steps of 100–2500 ms, the inputs changing now and then (not every tick, as in life). */
    private fun day(seed: Int, ticks: Int = 4000): List<String> {
        val r = Random(seed)
        val w = OneWait()
        var now = 0L
        var input = OneWait.In()
        val broken = ArrayList<String>()
        repeat(ticks) { t ->
            if (r.nextInt(6) == 0) input = OneWait.In(
                map = map(r), route = route(r), question = r.nextInt(12) == 0, day = if (r.nextInt(4) == 0) r.nextInt(1, 9) else null,
                blocked = r.nextInt(15) == 0)
            if (r.nextInt(25) == 0) input = OneWait.In() // the wait ends (gaps longer than OneWait.GAP_MS come from the step below)
            when (r.nextInt(200)) { 0 -> w.toBackground(); 1 -> w.stop() }
            now += if (r.nextInt(30) == 0) r.nextLong(3_000, 20_000) else r.nextLong(100, 2_500)
            val s = w.next(input, now)
            fun bad(why: String) { if (broken.size < 5) broken += "seed $seed tick $t at $now ms: $why – $s (in: $input)" }
            val signs = (if (s.sign != OneWait.Sign.NONE) 1 else 0) + (if (s.chipSilent) 0 else 1)
            // the top-right signs count as showing whenever they are not silenced (the worst case: each has something to say)
            if (s.sign != OneWait.Sign.NONE && signs > 1) bad("a box / pill and a top-right sign at the same time")
            if (s.sign == OneWait.Sign.BOX && (s.window == null || s.pill != null)) bad("the box without its window, or with a pill")
            if (s.sign == OneWait.Sign.PILL && (s.pill.isNullOrBlank() || s.window != null)) bad("the pill without words, or with a box")
            if (s.sign == OneWait.Sign.NONE && (s.window != null || s.pill != null)) bad("no sign, but a window / pill to draw")
            if ((input.question || input.blocked) && s.sign != OneWait.Sign.NONE) bad("a wait sign beside a question / over the setup")
        }
        return broken
    }

    @Test fun atMostOneWaitSignOnAnyDay() {
        val broken = (1..40).flatMap { day(it) }
        assertTrue("one screen, at most one wait sign:\n" + broken.joinToString("\n"), broken.isEmpty())
    }

    /** The rule must see the cases it is about: boxes, pills and silent top-right signs all happen on these days. */
    @Test fun theDaysReallyShowBoxesPillsAndQuietChips() {
        val r = Random(7)
        val w = OneWait()
        var now = 0L
        val seen = HashSet<String>()
        repeat(20_000) {
            val input = OneWait.In(map = map(r), route = route(r), day = if (r.nextInt(4) == 0) 1 else null)
            now += r.nextLong(100, 2_500)
            val s = w.next(input, now)
            seen += s.sign.name + (if (s.chipSilent) "/quiet" else "/chip")
        }
        assertEquals(setOf("BOX/quiet", "PILL/quiet"), seen.filter { !it.startsWith("NONE") }.toSet())
    }
}
