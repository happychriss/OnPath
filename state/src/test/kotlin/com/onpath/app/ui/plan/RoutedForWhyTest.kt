package com.onpath.app.ui.plan

import com.onpath.app.routing.Activity
import com.onpath.app.routing.GeoPoint
import com.onpath.app.routing.PlannedLeg
import com.onpath.app.routing.PlannedRoute
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The rule and its watch line (captain 2026-12-05): points and profile decide, never the identity of route objects (donald's device:
 * a new object of the same plan); the line names counts and metres, never coordinates.
 */
class RoutedForWhyTest {
    private val a = GeoPoint(43.155, 19.121); private val b = GeoPoint(43.148, 19.097)
    private val route = PlannedRoute(listOf(PlannedLeg(listOf(a, b), false)), 2_800.0, 27.0, 20.0, 720.0, null)
    private fun owner(pts: List<GeoPoint> = listOf(a, b), act: Activity = Activity.BIKE_TOURING, sac: Int = 2, trails: Int? = 1) =
        RouteOwner(pts, act, sac, stored = false, trails = trails)

    @Test fun anotherObjectOfTheSamePlanIsThePlansRoute() {
        val other = route.copy(legs = route.legs.map { it.copy(points = it.points.toList()) })
        assertEquals(listOf(a, b), RoutedFor.of(other, owner(), Activity.BIKE_TOURING, 2, 1))
        assertNull(RoutedFor.why(other, owner(), Activity.BIKE_TOURING, 2, 1, listOf(a, b)))
    }

    @Test fun profileAndPointsDecide() {
        assertNull("no route", RoutedFor.of(null, owner(), Activity.BIKE_TOURING, 2, 1))
        assertNull("another activity", RoutedFor.of(route, owner(), Activity.HIKE, 2, 1))
        assertNull("another marked-trails level", RoutedFor.of(route, owner(), Activity.BIKE_TOURING, 2, 2))
        assertEquals("level not known on one side (the planner's scratch plan)", listOf(a, b), RoutedFor.of(route, owner(trails = null), Activity.BIKE_TOURING, 2, 2))
    }

    @Test fun theWatchLineSaysEachPart() {
        assertEquals("no owner (no run set a route yet)", RoutedFor.why(route, null, Activity.BIKE_TOURING, 2, 1, listOf(a, b)))
        assertTrue(RoutedFor.why(route, owner(), Activity.HIKE, 2, 1, listOf(a, b))!!.startsWith("profile differs"))
        val moved = GeoPoint(43.156, 19.121) // ~111 m north
        val w = RoutedFor.why(route, owner(), Activity.BIKE_TOURING, 2, 1, listOf(moved, b))!!
        assertEquals("points differ (owner 2, plan 2, first at 1: 111 m apart)", w)
        assertTrue("no coordinates in the line: $w", !w.contains("43.") && !w.contains("19."))
        assertEquals("points differ (owner 2, plan 2, first at 1: same place, other fields)",
            RoutedFor.why(route, owner(), Activity.BIKE_TOURING, 2, 1, listOf(a.copy(ele = 1500.0), b)))
    }
}
