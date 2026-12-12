package com.onpath.web

import com.onpath.app.routing.Activity
import com.onpath.app.routing.GeoPoint
import com.onpath.app.routing.RouteResult
import com.onpath.app.routing.RoutingEngine
import com.onpath.app.routing.RoutingException
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The planner says a leg taken as the direct line as the app does (Chriss 2026-12-05 21:55, DirectLegs): the plan JSON carries
 * „directText“ (the page's red #notice) and the leg's „direct“ (drawn red dashed like a straight leg); a plan without one carries null.
 */
class WebDirectLegTest {
    private val a = GeoPoint(46.68, 11.15); private val b = GeoPoint(46.6801, 11.15) // ~11 m
    private val c = GeoPoint(46.69, 11.15)

    @Test fun theDirectLegIsInThePlanJson() {
        val engine = object : RoutingEngine {
            override fun route(waypoints: List<GeoPoint>, activity: Activity, sacLimit: Int): RouteResult =
                if (waypoints[0] == a) throw RoutingException("no route") else RouteResult(listOf(waypoints[0], waypoints.last()), 1100.0, 0.0, 0.0, 60.0)
        }
        val res = com.onpath.app.routing.PlanResult.plan(engine, listOf(c, a, b), Activity.BIKE_TOURING, 2, emptySet(), emptySet(), WebPace.factors(Activity.BIKE_TOURING))
        val json = Engine.planJson(res, emptyMap(), 0)
        assertTrue(json, Regex("\"directText\":\"Point 2 → 3: no path found, 11 m direct line. Please check.\"").containsMatchIn(json))
        assertTrue(json, json.contains("{\"straight\":false,\"direct\":true,"))
        val plain = Engine.planJson(com.onpath.app.routing.PlanResult.plan(engine, listOf(c, a), Activity.BIKE_TOURING, 2, emptySet(), emptySet(),
            WebPace.factors(Activity.BIKE_TOURING)), emptyMap(), 0)
        assertTrue(plain, plain.contains("\"directText\":null"))
    }
}
