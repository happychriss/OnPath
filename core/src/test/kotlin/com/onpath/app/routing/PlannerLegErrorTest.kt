package com.onpath.app.routing

import com.onpath.app.domain.PlanGaps
import com.onpath.strings.Txt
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
            assertTrue("its metres count (${r.distanceM})", r.distanceM > 1000.0 + 10.0 && r.distanceM < 1000.0 + 13.0)
        }
        // a stop or missing data on a short leg stays what it is (no answer about this leg)
        val e = object : RoutingEngine {
            override fun route(waypoints: List<GeoPoint>, activity: Activity, sacLimit: Int): RouteResult =
                if (waypoints[0] == a) throw RoutingException(Txt.s(Res.string.plan_err_no_data)) else RouteResult(waypoints, 1000.0, 0.0, 0.0, 60.0)
        }
        assertEquals(listOf(true, false), Planner(e).plan(listOf(a, b, c), Activity.BIKE_TOURING, 2).legs.map { it.straight })
    }
}
