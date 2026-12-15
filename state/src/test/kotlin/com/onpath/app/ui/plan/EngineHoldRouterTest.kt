package com.onpath.app.ui.plan

import com.onpath.app.routing.Activity
import com.onpath.app.routing.GeoPoint
import com.onpath.app.routing.LegCache
import com.onpath.app.routing.RouteCancel
import com.onpath.app.routing.RoutingException
import com.onpath.app.testkit.FakeRoutingEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/**
 * The measure of a hold beside the plan (core feature C2) on the app's real router: a leg without a way is a failure, never a
 * number measured on the straight line (an E2E without routing data accepts a measure on the paths and a failed one alike);
 * a leg the plan already routed is answered from the cache without the engine.
 */
class EngineHoldRouterTest {
    private val a = GeoPoint(46.668, 11.159)
    private val b = GeoPoint(46.678, 11.169)

    @Test fun aLegWithoutAWayFailsAndARoutedLegIsMeasuredOnceAndCached() {
        val engine = FakeRoutingEngine()
        val legs = LegCache()
        val router = engineHoldRouter({ legs }, { engine })
        val act = Activity.HIKE
        val metres = router.routedLength(a, b, act, 3, RouteCancel())
        assertTrue("a length on the way", metres > 1_000)
        assertEquals("the second ask is the cache's", metres, router.routedLength(a, b, act, 3, RouteCancel()), 0.0)
        assertEquals("one engine call", 1, engine.calls.size)

        val noWay = FakeRoutingEngine().apply { fail = { "no route here" } }
        val failing = engineHoldRouter({ LegCache() }, { noWay })
        try { failing.routedLength(a, b, act, 3, RouteCancel()); fail("a straight leg is not a length") }
        catch (e: RoutingException) { assertTrue(e.message, !e.message.isNullOrBlank()) }
    }
}
