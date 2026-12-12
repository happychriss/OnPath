package com.onpath.app.ui.routes

import com.onpath.app.data.MultiDay
import com.onpath.app.data.Tour
import com.onpath.app.data.TourKind
import com.onpath.app.domain.routes.RouteSort
import com.onpath.app.routing.DayFacts
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * „0 stored“ means „not known“ (captain 2026-12-05): a plan whose numbers are not known yet – a simple plan from the browser
 * not routed, a trip being routed, a browser trip with a day without numbers – goes through My routes' card, the sort and
 * the facts it shows without a single „0 km“ / „0 m“ / „0 min“. Sharing a plan is a GPX file (no numbers in it) or the
 * plan link (the plan code, no totals); the browser gets no numbers from the phone (tag 11 is only the browser's).
 */
class RouteNumbersTest {

    private fun plan(id: Long, m: Double, days: MultiDay? = null, kind: TourKind = TourKind.PLANNED) =
        Tour(id, kind, "T$id", createdMs = 1_000L * id, activity = "BIKE", sac = 0, distanceM = m, ascentM = m / 100,
            descentM = m / 100, durationS = m / 5, state = "done", waypoints = emptyList(), days = days)

    private val simple = plan(1, 0.0)
    private val pending = plan(2, 0.0, MultiDay(3, routePending = true))
    private val gap = plan(3, 40_000.0, /* even with a number stored: one day unknown = total unknown */ MultiDay(2, facts = listOf(DayFacts(40_000, 300, 280, 9_000), null),
        dayKeys = listOf(1L, 2L), overviewLine = true))
    private val unknown = listOf(simple, pending, gap)
    private val short = plan(4, 2_000.0)
    private val long = plan(5, 90_000.0)
    private val browser = plan(6, 80_000.0, MultiDay(2, facts = listOf(DayFacts(40_000, 300, 280, 9_000),
        DayFacts(40_000, 200, 220, 8_000)), dayKeys = listOf(1L, 2L), overviewLine = true))

    private fun zeros(s: String): Boolean = Regex("(^|[^0-9,.])0 (km|m|min)\\b").containsMatchIn(s.replace('\u00A0', ' ').replace('\u202F', ' '))

    @Test fun anUnknownPlanIsUnknownAndAKnownOneOrARecordingIsNot() {
        unknown.forEach { assertTrue("${it.name}", it.numbersUnknown) }
        listOf(short, long, browser).forEach { assertFalse("${it.name}", it.numbersUnknown) }
        // a recording of 0 m is a real 0 (a start that never moved), not „unknown“
        assertFalse(plan(7, 0.0, kind = TourKind.RECORDED).numbersUnknown)
    }

    /**
     * Owner 2026-12-06 (route-not-ready rule 2): a line not routed yet ([Tour.lineUnrouted] – a simple plan from the browser
     * before the phone routed it, a trip waiting to be routed) is drawn dotted and its card shows no numbers; a routed one
     * solid with its numbers; a browser trip with the planner's overview line keeps its solid line even with a day unknown.
     * Once the phone has routed and stored it, the dotted look and the empty card go.
     */
    @Test fun aLineNotRoutedYetIsDottedWithoutNumbersAndSwitchesWhenRouted() {
        for (t in listOf(simple, pending)) {
            assertTrue("${t.name} dotted", t.lineUnrouted)
            assertEquals("${t.name} no numbers", "", RouteRowActions.cardFacts(t).line)
            assertEquals("${t.name} no time", null, RouteRowActions.cardFacts(t).time)
        }
        assertFalse("the planner's overview line is a routed line", gap.lineUnrouted)
        for (t in listOf(short, long, browser)) {
            assertFalse("${t.name} solid", t.lineUnrouted)
            assertTrue("${t.name} numbers", RouteRowActions.cardFacts(t).line.isNotEmpty())
        }
        assertFalse("a recording is never dotted", plan(7, 0.0, kind = TourKind.RECORDED).lineUnrouted)
        // routed on the phone and stored (SyncedRoutingSlice: the line and its numbers)
        val routed = simple.copy(distanceM = 12_300.0, ascentM = 420.0, descentM = 410.0, durationS = 4.2 * 3600)
        assertFalse("routed: solid", routed.lineUnrouted)
        assertTrue("routed: numbers", RouteRowActions.cardFacts(routed).line.contains("12"))
        // a routed trip (its days' numbers there, nothing pending) keeps its solid line too
        assertFalse(plan(8, 50_000.0, MultiDay(2)).lineUnrouted)
    }

    @Test fun theCardOfAnUnknownPlanShowsNoNumbersAtAll() {
        // the guard is real: a plain 0 would read „0 m · ↑ 0 m · 0 min“
        assertTrue(zeros(RouteRowActions.rowFacts(0.0, 0.0, 0.0, null).line))
        for (t in unknown) {
            val f = RouteRowActions.cardFacts(t)
            assertEquals("${t.name}", "", f.line)
            assertEquals("${t.name}", null, f.time)
            assertFalse(zeros(f.line + (f.time ?: "")))
        }
        assertTrue(RouteRowActions.cardFacts(browser).line.isNotEmpty())
    }

    @Test fun anUnknownPlanSortsToTheEndByLengthTimeAndAscentEitherWay() {
        val all = listOf(simple, short, pending, long, gap, browser)
        for (key in listOf(RouteSort.Key.LENGTH, RouteSort.Key.DURATION, RouteSort.Key.ASCENT)) for (big in listOf(true, false)) {
            val sorted = RouteSort.sort(all, RouteSort.Choice(key, big))
            assertEquals("$key big=$big", unknown.toSet(), sorted.takeLast(3).toSet())
            val known = sorted.take(3).map { it.id }
            assertEquals("$key big=$big", if (big) listOf(5L, 6L, 4L) else listOf(4L, 6L, 5L), known)
        }
        // newest / oldest are not about numbers: unchanged
        assertEquals(listOf(6L, 5L, 4L, 3L, 2L, 1L), RouteSort.sort(all, RouteSort.Choice(RouteSort.Key.NEWEST)).map { it.id })
    }

    /** Field 2026-12-09 (captain variant A): a route from the browser over 300 km, not routed yet, says when it is calculated – no numbers. */
    @Test fun aLongRouteNotRoutedYetSaysItIsCalculatedWhenOpened() {
        val via = listOf(53.55 to 9.99, 52.37 to 9.73, 51.31 to 9.49, 50.11 to 8.68).map { com.onpath.app.gpx.GpxWaypoint(it.first, it.second, null) } // ~380 km
        val far = plan(8, 0.0).copy(waypoints = via)
        assertEquals("Calculated when opened", RouteRowActions.cardFacts(far).line)
        assertEquals(null, RouteRowActions.cardFacts(far).time)
        assertTrue("routed: its numbers", RouteRowActions.cardFacts(far.copy(distanceM = 412_000.0)).line.contains("412"))
        assertEquals("a short one: none until routed", "", RouteRowActions.cardFacts(plan(9, 0.0).copy(waypoints = via.take(2))).line)
    }
}
