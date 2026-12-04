package com.onpath.app.routing

import com.onpath.strings.Res
import com.onpath.strings.Txt
import com.onpath.strings.plan_err_no_route_for
import com.onpath.strings.plan_err_too_long
import com.onpath.strings.plan_err_unexpected
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Captain 2026-12-04: a leg not worked out is tried once by itself, then only when the user asks – never a loop. */
class NotRoutedRetryTest {
    private val pts = listOf(GeoPoint(47.29, 13.05), GeoPoint(47.32, 12.80), GeoPoint(47.35, 12.70))

    /** A router that fails the first leg with an unexpected error every time (a damaged file). */
    private var calls = 0
    private val broken = object : RoutingEngine {
        override fun route(waypoints: List<GeoPoint>, activity: Activity, sacLimit: Int): RouteResult {
            if (waypoints[0] == pts[0]) { calls++; throw RoutingException(Txt.s(Res.string.plan_err_unexpected)) }
            return RouteResult(waypoints, 1000.0, 0.0, 0.0, 60.0)
        }
    }

    /** What a plan screen does: route, and route again only on [NotRoutedRetry.Step.AGAIN]. */
    private fun screen(retry: NotRoutedRetry, maxRuns: Int = 10): List<NotRoutedRetry.Step> {
        val steps = ArrayList<NotRoutedRetry.Step>()
        repeat(maxRuns) {
            val r = Planner(broken).plan(pts, Activity.BIKE_TOURING, 2)
            val s = retry.after(r.notWorkedOut)
            steps += s
            if (s != NotRoutedRetry.Step.AGAIN) return steps
        }
        return steps
    }

    @Test fun twiceUnexpectedThenNoThirdRunWithoutTheUser() {
        val retry = NotRoutedRetry()
        assertEquals(listOf(NotRoutedRetry.Step.AGAIN, NotRoutedRetry.Step.ASK), screen(retry))
        assertEquals("the leg asked twice, then nothing", 2, calls)
        // the user presses „Erneut versuchen“: one run, failing again → the warning, no loop
        retry.userAsked()
        assertEquals(listOf(NotRoutedRetry.Step.ASK), screen(retry))
        assertEquals(3, calls)
    }

    @Test fun aRealNoRouteATimeoutOrAMemoryLimitIsNeverTriedAgainByItself() {
        for (ex in listOf(RoutingException(Txt.s(Res.string.plan_err_no_route_for, "Bike")),
            RoutingException("took too long", timedOut = true), RoutingException(Txt.s(Res.string.plan_err_too_long)))) {
            val e = object : RoutingEngine {
                override fun route(waypoints: List<GeoPoint>, activity: Activity, sacLimit: Int): RouteResult =
                    if (waypoints[0] == pts[0]) throw ex else RouteResult(waypoints, 1000.0, 0.0, 0.0, 60.0)
            }
            val r = Planner(e).plan(pts, Activity.BIKE_TOURING, 2)
            assertTrue(ex.message, r.notWorkedOut.isEmpty())
            assertEquals(NotRoutedRetry.Step.NONE, NotRoutedRetry().after(r.notWorkedOut))
        }
    }

    @Test fun otherLegsStartAfresh() {
        val retry = NotRoutedRetry()
        assertEquals(NotRoutedRetry.Step.AGAIN, retry.after(listOf(pts[0] to pts[1])))
        assertEquals(NotRoutedRetry.Step.AGAIN, retry.after(listOf(pts[1] to pts[2])))
        assertEquals(NotRoutedRetry.Step.ASK, retry.after(listOf(pts[1] to pts[2])))
        assertEquals(NotRoutedRetry.Step.NONE, retry.after(emptyList()))
        assertEquals(NotRoutedRetry.Step.AGAIN, retry.after(listOf(pts[1] to pts[2])))
    }
}
