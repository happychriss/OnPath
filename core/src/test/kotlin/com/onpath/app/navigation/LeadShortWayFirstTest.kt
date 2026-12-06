package com.onpath.app.navigation

import com.onpath.app.data.Geo
import com.onpath.app.navigation.Trace.fix
import com.onpath.app.navigation.Trace.line
import com.onpath.app.navigation.Trace.pt
import com.onpath.app.routing.Activity
import com.onpath.app.routing.GeoPoint
import com.onpath.app.routing.RouteLimits
import com.onpath.app.routing.RouteResult
import com.onpath.app.routing.RoutingEngine
import org.junit.After
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException

/**
 * Field bug (owner test 2026-12-06 16:55): „Hinführen“ over 780 m took ~45 s – the whole tour was routed anew from the
 * position before anything was shown. Owner decision: the short way to the start (position → point ①, spliced in front
 * of the tour) first, so navigation can begin at once; the whole tour is recomputed in the background and swapped in
 * when ready.
 */
class LeadShortWayFirstTest {
    /** 2.7 km west → east, points at 0, 700, 1400, 2000, 2700 m. */
    private val route = line(0.0 to 0.0, 2_700.0 to 0.0)
    private val stops = listOf(pt(0.0, 0.0), pt(700.0, 0.0), pt(1_400.0, 0.0), pt(2_000.0, 0.0), pt(2_700.0, 0.0))
    private fun session() = NavSession.start(NavKind.PLAN, "punkt 3", Activity.BIKE_TOURING, 2, route, stops)

    private val pool = Executors.newSingleThreadExecutor()
    @After fun stop() { pool.shutdownNow() }

    /** Straight legs ([PolyEngine]); a request through more than two points (the whole tour) waits for [gate]. */
    private class SlowWholeTour : RoutingEngine {
        val gate = CountDownLatch(1)
        val poly = PolyEngine()
        /** Waypoint counts of the requests, in order (recorded before waiting). */
        val asked: MutableList<Int> = java.util.Collections.synchronizedList(mutableListOf())
        override fun route(waypoints: List<GeoPoint>, activity: Activity, sacLimit: Int): RouteResult =
            route(waypoints, activity, sacLimit, RouteLimits(30_000))
        override fun route(waypoints: List<GeoPoint>, activity: Activity, sacLimit: Int, limits: RouteLimits): RouteResult {
            asked += waypoints.size
            if (waypoints.size > 2) gate.await(10, TimeUnit.SECONDS)
            return poly.route(waypoints, activity, sacLimit, limits)
        }
    }

    /** Standing 780 m west of point ① (a little GPS drift): the far-start question. */
    private fun farStart(nav: Navigator): NavPrompt.FarStart {
        (0 until 40).forEach { i -> nav.onFix(fix(-780.0 + if (i % 2 == 0) 0.0 else 8.0, 30.0, i * 1000L)) }
        return nav.prompt as NavPrompt.FarStart
    }

    @Test fun guideMe_theShortWayToPointOneIsShownBeforeTheWholeTourIsComputed() {
        val nav = Navigator(session())
        val job = nav.leadThere(farStart(nav).id).job!!
        val engine = SlowWholeTour()
        val run = pool.submit<Rerouter.Outcome> { Rerouter(engine).reroute(job.request) }
        val out = try { run.get(3, TimeUnit.SECONDS) } catch (e: TimeoutException) { null } // expected: the slow whole tour
        engine.gate.countDown()
        assertNotNull("„Hinführen“ shows the short way to point ① at once – it waited for the whole tour " +
            "(waypoints per request: ${engine.asked})", out)
        nav.onResult(job.id, out!!)
        assertNull(nav.prompt)
        val shown = nav.session.active
        assertTrue("the shown line starts at the position", Geo.distance(shown.first(), pt(-780.0, 30.0)) < 20.0)
        assertTrue("and leads to point ①", shown.any { Geo.distance(it, stops[0]) < 15.0 })
    }
}
