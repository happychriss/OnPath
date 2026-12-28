package com.onpath.app.routing

import com.onpath.app.domain.PlanGaps
import com.onpath.strings.Txt
import com.onpath.strings.plan_err_start_point
import com.onpath.strings.Res
import com.onpath.strings.plan_err_engine
import com.onpath.strings.plan_err_memory
import com.onpath.strings.plan_err_no_data
import com.onpath.strings.plan_err_no_route_for
import com.onpath.strings.plan_err_not_mapped
import com.onpath.strings.plan_err_too_long
import com.onpath.strings.plan_err_unexpected
import com.onpath.strings.plan_leg_no_path
import com.onpath.strings.plan_leg_not_routed
import com.onpath.strings.plan_leg_too_long
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Field case 2026-12-04 (Chriss, MV-MT in the planner: „Punkt 1 → 2: kein Weg gefunden“ on a leg the same router routes
 * fine): „kein Weg“ and the plan's „known: no route“ list only when the router ran and said so (route-not-ready rule 2).
 * A memory limit is „too long“; an engine failure or an unexpected error is „not worked out“ – tried again, never kept
 * as no route.
 */
class PlannerLegErrorTest {
    private val pts = listOf(GeoPoint(47.29, 13.05), GeoPoint(47.32, 12.80), GeoPoint(47.35, 12.70))

    private fun planWith(first: RoutingException): PlannedRoute {
        val e = object : RoutingEngine {
            override fun route(waypoints: List<GeoPoint>, activity: Activity, sacLimit: Int): RouteResult {
                if (waypoints[0] == pts[0]) throw first
                return RouteResult(waypoints, 1000.0, 0.0, 0.0, 60.0)
            }
        }
        return Planner(e).plan(pts, Activity.BIKE_TOURING, 2)
    }

    private fun leg(why: String) = "1 → 2: $why"

    @Test fun aRealNoRouteIsNoWayAndKnown() {
        for (m in listOf(Txt.s(Res.string.plan_err_no_route_for, "Bike"), Txt.s(Res.string.plan_err_not_mapped, "Start", 1000, "Bike"))) {
            val r = planWith(RoutingException(m))
            assertTrue(r.error, r.error!!.contains(leg(Txt.s(Res.string.plan_leg_no_path))))
            assertEquals(1, r.noRoute.size)
            // the leg the router said „no way“ for is marked so – drawn red, not as a leg still waiting (captain 2026-12-11)
            assertEquals(listOf(true, false), r.legs.map { it.noWay })
        }
    }

    @Test fun aMemoryLimitIsTooLongAndNotKnownAsNoRoute() {
        for (m in listOf(Txt.s(Res.string.plan_err_too_long), Txt.s(Res.string.plan_err_memory))) {
            val r = planWith(RoutingException(m))
            assertTrue(r.error, r.error!!.contains(leg(Txt.s(Res.string.plan_leg_too_long))))
            assertTrue("a memory limit is no answer about the way", r.noRoute.isEmpty())
        }
    }

    @Test fun anEngineFailureIsNotWorkedOutAndNotKnownAsNoRoute() {
        for (m in listOf(Txt.s(Res.string.plan_err_unexpected), Txt.s(Res.string.plan_err_engine))) {
            val r = planWith(RoutingException(m))
            assertEquals("one sentence, nothing about trying again (owner 2026-12-05)",
                Txt.s(Res.string.plan_leg_not_routed, 1, 2), r.error)
            assertTrue("never „kein Weg“", !r.error!!.contains(Txt.s(Res.string.plan_leg_no_path)))
            assertTrue("tried again next time", r.noRoute.isEmpty())
            assertEquals(listOf(true, false), r.legs.map { it.straight })
            assertEquals("not worked out is no „no way“: it stays the waiting look", listOf(false, false), r.legs.map { it.noWay })
        }
    }

    /** Owner 2026-12-05: several legs not worked out – the first named, „(+N weitere)“ as for the gaps. */
    @Test fun severalLegsNotWorkedOutNameTheFirstAndCountTheRest() {
        val e = object : RoutingEngine {
            override fun route(waypoints: List<GeoPoint>, activity: Activity, sacLimit: Int): RouteResult =
                throw RoutingException(Txt.s(Res.string.plan_err_engine))
        }
        val r = Planner(e).plan(pts, Activity.BIKE_TOURING, 2)
        assertEquals(PlanGaps.withMore(Txt.s(Res.string.plan_leg_not_routed, 1, 2), 1), r.error)
        assertEquals(2, r.notWorkedOut.size)
    }

    /**
     * Captain 2026-12-05 (HP's probe: a failed leg of 11 m was straight with no error – no numbers, no line saying why): a
     * leg under MINI_LEG_M the router has no way for is the way itself – routed, with its metres, no error, not straight.
     */
    @Test fun aFailedMiniLegIsTheWayWithItsNumbers() {
        val a = GeoPoint(46.68, 11.15); val b = GeoPoint(46.6801, 11.15) // ~11 m
        val c = GeoPoint(46.69, 11.15)
        for (ex in listOf(RoutingException(Txt.s(Res.string.plan_err_no_route_for, "Bike")), RoutingException(Txt.s(Res.string.plan_err_unexpected)))) {
            val e = object : RoutingEngine {
                override fun route(waypoints: List<GeoPoint>, activity: Activity, sacLimit: Int): RouteResult =
                    if (waypoints[0] == a) throw ex else RouteResult(waypoints, 1000.0, 0.0, 0.0, 60.0)
            }
            val r = Planner(e).plan(listOf(a, b, c), Activity.BIKE_TOURING, 2)
            assertEquals(listOf(false, false), r.legs.map { it.straight })
            assertEquals(null, r.error)
            assertTrue("no leg kept as no route / not worked out", r.noRoute.isEmpty() && r.notWorkedOut.isEmpty())
            assertTrue("its metres count (${r.distanceM})", r.distanceM - com.onpath.app.data.Geo.distance(b, c) in 10.0..13.0)
        }
        // a stop or missing data on a short leg stays what it is (no answer about this leg)
        val e = object : RoutingEngine {
            override fun route(waypoints: List<GeoPoint>, activity: Activity, sacLimit: Int): RouteResult =
                if (waypoints[0] == a) throw RoutingException(Txt.s(Res.string.plan_err_no_data)) else RouteResult(waypoints, 1000.0, 0.0, 0.0, 60.0)
        }
        assertEquals(listOf(true, false), Planner(e).plan(listOf(a, b, c), Activity.BIKE_TOURING, 2).legs.map { it.straight })
    }

    /**
     * Chriss 2026-12-05 21:55 („nicht heimlich“) / 21:56 („auch auf höhenmeter achten, gibt eine klippe“): the failed mini leg keeps
     * its metres but is marked as a direct line (not checked) and said in red – with the height difference between its two ends
     * when both are known (from the neighbouring routed legs), from [com.onpath.app.domain.DirectLegs.HEIGHT_MIN_M] on; never an
     * invented 0.
     */
    @Test fun aFailedMiniLegIsADirectLineSaidInRedWithItsHeightWhenKnown() {
        val a = GeoPoint(46.68, 11.15); val b = GeoPoint(46.6801, 11.15) // ~11 m
        val c = GeoPoint(46.69, 11.15); val z = GeoPoint(46.67, 11.15)
        fun engine(eleA: Double?, eleB: Double?) = object : RoutingEngine {
            override fun route(waypoints: List<GeoPoint>, activity: Activity, sacLimit: Int): RouteResult = when (waypoints[0]) {
                a -> throw RoutingException(Txt.s(Res.string.plan_err_no_route_for, "Bike"))
                z -> RouteResult(listOf(z.copy(ele = 1500.0), a.copy(ele = eleA)), 1000.0, 0.0, 0.0, 60.0) // ends at ① with its height
                else -> RouteResult(listOf(b.copy(ele = eleB), c.copy(ele = 1500.0)), 1000.0, 0.0, 0.0, 60.0)
            }
        }
        // ② → ③ is the mini leg between two routed legs: ① → ② ends at a, ③ → ④ starts at b
        val r = Planner(engine(1500.0, 1512.0)).plan(listOf(z, a, b, c), Activity.BIKE_TOURING, 2)
        assertEquals("the mini leg is a direct line, the others ordinary", listOf(false, true, false), r.legs.map { it.direct })
        assertEquals("not straight: its metres count", listOf(false, false, false), r.legs.map { it.straight })
        assertNull("no route error (the others stay routed, the trip stays storable)", r.error)
        val before = java.util.Locale.getDefault()
        java.util.Locale.setDefault(java.util.Locale.GERMANY)
        try {
            assertEquals("Punkt 2 → 3: kein Weg gefunden, 11 m direkte Linie, 12 m Höhenunterschied. Bitte prüfen.", com.onpath.app.domain.DirectLegs.text(r))
            // under the threshold: no height part
            val flat = Planner(engine(1500.0, 1502.0)).plan(listOf(z, a, b, c), Activity.BIKE_TOURING, 2)
            assertEquals("Punkt 2 → 3: kein Weg gefunden, 11 m direkte Linie. Bitte prüfen.", com.onpath.app.domain.DirectLegs.text(flat))
            // a height not known (the engine gave none): nothing invented
            val unknown = Planner(engine(null, 1512.0)).plan(listOf(z, a, b, c), Activity.BIKE_TOURING, 2)
            assertEquals("Punkt 2 → 3: kein Weg gefunden, 11 m direkte Linie. Bitte prüfen.", com.onpath.app.domain.DirectLegs.text(unknown))
            // the mini leg alone: no neighbour, no height
            val alone = Planner(engine(null, null)).plan(listOf(a, b), Activity.BIKE_TOURING, 2)
            assertEquals(listOf(true), alone.legs.map { it.direct })
            assertEquals("Punkt 1 → 2: kein Weg gefunden, 11 m direkte Linie. Bitte prüfen.", com.onpath.app.domain.DirectLegs.text(alone))
        } finally { java.util.Locale.setDefault(before) }
        java.util.Locale.setDefault(java.util.Locale.US)
        try {
        assertEquals("Point 2 → 3: no path found, 11 m direct line, 12 m elevation difference. Please check.", com.onpath.app.domain.DirectLegs.text(r))
        assertNull("a plan without a direct leg says nothing", com.onpath.app.domain.DirectLegs.text(Planner(engine(1500.0, 1512.0)).plan(listOf(b, c), Activity.BIKE_TOURING, 2)))
        } finally { java.util.Locale.setDefault(before) }
    }

    /**
     * Captain 2026-12-05 after the measurement (mini-abschnitt-messung.md: every „no way“ under 20 m was the router snapping both points
     * onto the SAME spot – BRouter's one-point route): that is a way, not a missing one. The leg keeps its metres and is no direct line –
     * no red sentence, no red dashes, no start question. Recognised by the route itself (one point), never by a message's text.
     */
    @Test fun twoPointsOnTheSameSpotAreAWayNotADirectLine() {
        val a = GeoPoint(47.324215, 11.534506); val b = GeoPoint(47.324302, 11.534348) // ~15 m, the router snaps both to a
        val c = GeoPoint(47.334, 11.534)
        val e = object : RoutingEngine {
            override fun route(waypoints: List<GeoPoint>, activity: Activity, sacLimit: Int): RouteResult =
                if (waypoints[0] == a) RouteResult(listOf(a.copy(ele = 1114.0)), 0.0, 0.0, 0.0, 0.0) // one point: the same spot
                else RouteResult(listOf(waypoints[0], waypoints.last()), 1000.0, 0.0, 0.0, 60.0)
        }
        val r = Planner(e).plan(listOf(a, b, c), Activity.HIKE, 2)
        assertEquals("no direct line", listOf(false, false), r.legs.map { it.direct })
        assertEquals("not straight: numbers stay", listOf(false, false), r.legs.map { it.straight })
        assertNull(r.error)
        assertNull("no red sentence", com.onpath.app.domain.DirectLegs.text(r))
        assertTrue("its metres count (${r.distanceM})", r.distanceM - com.onpath.app.data.Geo.distance(b, c) in 14.0..17.0)
    }

    /** The river case: two different spots the router ran between and found no way – it stays a direct line, said in red. */
    @Test fun twoDifferentSpotsWithoutAWayStayADirectLineInRed() {
        val a = GeoPoint(47.324215, 11.534506); val b = GeoPoint(47.324302, 11.534348) // ~15 m across water
        val e = object : RoutingEngine {
            override fun route(waypoints: List<GeoPoint>, activity: Activity, sacLimit: Int): RouteResult =
                throw RoutingException(Txt.s(Res.string.plan_err_no_route_for, "Hike"))
        }
        val r = Planner(e).plan(listOf(a, b), Activity.HIKE, 2)
        assertEquals(listOf(true), r.legs.map { it.direct })
        assertTrue(com.onpath.app.domain.DirectLegs.text(r) != null)
    }

    /** START_POINT (a point more than 1000 m from any way) is no answer about a short way: the leg gets its true error, as any other. */
    @Test fun aStartPointFarFromAnyWayIsNoMiniLeg() {
        val a = GeoPoint(47.0, 11.0); val b = GeoPoint(47.0001, 11.0)
        val ex = RoutingException(Txt.s(Res.string.plan_err_not_mapped, Txt.s(Res.string.plan_err_start_point), 1000, "Hike"))
        assertEquals(RoutingException.Kind.START_POINT, ex.kind)
        val e = object : RoutingEngine {
            override fun route(waypoints: List<GeoPoint>, activity: Activity, sacLimit: Int): RouteResult = throw ex
        }
        val r = Planner(e).plan(listOf(a, b), Activity.HIKE, 2)
        assertEquals("a straight leg with its error, no direct line", listOf(true), r.legs.map { it.straight })
        assertEquals(listOf(false), r.legs.map { it.direct })
        assertTrue("its true error", r.error != null)
    }
}
