package com.onpath.app.ui.plan

import com.onpath.app.routing.Activity
import com.onpath.app.routing.GeoPoint
import com.onpath.app.routing.PlannedLeg
import com.onpath.app.routing.PlannedRoute
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The diagnosis line of Save / Los geht's (captain 2026-12-05): which part of the rule said „not this plan's route“ – never coordinates. */
class RoutedForWhyTest {
    private val a = GeoPoint(43.155, 19.121); private val b = GeoPoint(43.148, 19.097)
    private val route = PlannedRoute(listOf(PlannedLeg(listOf(a, b), false)), 2_800.0, 27.0, 20.0, 720.0, null)
    private fun owner(r: PlannedRoute = route, pts: List<GeoPoint> = listOf(a, b), act: Activity = Activity.BIKE_TOURING, sac: Int = 2) =
        RouteOwner(r, pts, act, sac, stored = false)

    @Test fun itsOwnRouteHasNoReason() =
        assertNull(RoutedFor.why(route, owner(), routing = false, Activity.BIKE_TOURING, 2, listOf(a, b)))

    @Test fun eachPartOfTheRuleSaysItself() {
        assertEquals("no owner (no run set a route yet)", RoutedFor.why(route, null, false, Activity.BIKE_TOURING, 2, listOf(a, b)))
        val other = route.copy(legs = listOf(PlannedLeg(listOf(a, b), false)))
        assertTrue(RoutedFor.why(other, owner(), false, Activity.BIKE_TOURING, 2, listOf(a, b))!!.startsWith("not the owner's route"))
        assertEquals("a run is going", RoutedFor.why(route, owner(), true, Activity.BIKE_TOURING, 2, listOf(a, b)))
        assertTrue(RoutedFor.why(route, owner(), false, Activity.HIKE, 2, listOf(a, b))!!.startsWith("profile differs"))
        val moved = GeoPoint(43.156, 19.121) // ~111 m north
        val w = RoutedFor.why(route, owner(), false, Activity.BIKE_TOURING, 2, listOf(moved, b))!!
        assertEquals("points differ (owner 2, plan 2, first at 1: 111 m apart)", w)
        assertTrue("no coordinates in the line: $w", !w.contains("43.") && !w.contains("19."))
        assertEquals("points differ (owner 2, plan 2, first at 1: same place, other fields)",
            RoutedFor.why(route, owner(), false, Activity.BIKE_TOURING, 2, listOf(a.copy(ele = 1500.0), b)))
    }
}
