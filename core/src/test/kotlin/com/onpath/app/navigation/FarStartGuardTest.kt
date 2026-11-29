package com.onpath.app.navigation

import com.onpath.app.data.Geo
import com.onpath.app.navigation.Trace.line
import com.onpath.app.navigation.Trace.pt
import com.onpath.app.routing.Activity
import com.onpath.app.routing.GeoPoint
import com.onpath.app.routing.RouteCost
import com.onpath.app.routing.RouteLimits
import com.onpath.app.routing.RouteResult
import com.onpath.app.routing.RoutingEngine
import com.onpath.strings.Res
import com.onpath.strings.Txt
import com.onpath.strings.nav_far_too_far
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Owner's Pixel 8, 2026-11-29 13:27: a route in Monaco, the phone 828 km away, „Hinführen“ tapped – the router searched
 * 30 s for a way on foot that no phone holds. Planning refuses such a leg ([RouteCost.beyond]); the way to the start, „Zu ①
 * führen“ (the same request) and a new route on tour use the same rule: the router is never asked for such a leg.
 */
class FarStartGuardTest {
    private class Counting : RoutingEngine {
        val asked = ArrayList<List<GeoPoint>>()
        override fun route(waypoints: List<GeoPoint>, activity: Activity, sacLimit: Int): RouteResult =
            route(waypoints, activity, sacLimit, RouteLimits(30_000))
        override fun route(waypoints: List<GeoPoint>, activity: Activity, sacLimit: Int, limits: RouteLimits): RouteResult {
            asked += waypoints
            val d = Geo.length(waypoints)
            return RouteResult(waypoints, d, 0.0, 0.0, d / 1.2)
        }
        fun longestKm() = asked.maxOfOrNull { w -> w.zipWithNext { a, b -> Geo.distance(a, b) / 1000.0 }.maxOrNull() ?: 0.0 } ?: 0.0
    }

    private val plan = NavLine(line(0.0 to 0.0, 3_000.0 to 0.0, 5_000.0 to 2_000.0))
    private val stops = listOf(NavStop(pt(0.0, 0.0), 0.0, "Start"), NavStop(pt(3_000.0, 0.0), 3_000.0, "Mitte"),
        NavStop(pt(5_000.0, 2_000.0), plan.lengthM, "Ziel"))

    private fun ask(distanceM: Double, toStart: Boolean, stops: List<NavStop> = this.stops): Pair<Counting, Rerouter.Outcome> {
        val e = Counting()
        val out = Rerouter(e).reroute(Rerouter.Request(pt(0.0, distanceM), plan, 0.0, stops, emptySet(), Activity.HIKE, 2, toStart = toStart))
        return e to out
    }

    @Test fun guideMeFrom828KmNeverAsksTheRouter() {
        for (s in listOf(stops, emptyList())) {
            val (e, out) = ask(828_000.0, toStart = true, stops = s)
            assertEquals("the router was asked for ${e.longestKm().toInt()} km", 0, e.asked.size)
            assertTrue("$out", out is Rerouter.Failed)
        }
    }

    @Test fun aNewRouteOnTourFrom828KmNeverAsksTheRouter() {
        for (s in listOf(stops, emptyList())) {
            val (e, out) = ask(828_000.0, toStart = false, stops = s)
            assertEquals("the router was asked for ${e.longestKm().toInt()} km", 0, e.asked.size)
            assertTrue("$out", out is Rerouter.Failed)
        }
    }

    @Test fun nearbyStartsAreSearchedAsBefore() {
        // 290 km in the test's flat metres: just under the limit by the real distance (the helper is not exact that far out)
        for (m in listOf(5_000.0, 30_000.0, 100_000.0, 290_000.0)) {
            assertTrue("$m m is beyond the limit", Geo.distance(pt(0.0, m), pt(0.0, 0.0)) / 1000.0 < RouteCost.CAPACITY_KM)
            val (e, out) = ask(m, toStart = true)
            assertTrue("$m m: not searched", e.asked.isNotEmpty())
            assertTrue("$m m: $out", out is Rerouter.Found)
        }
    }

    /** Chriss 2026-11-29 14:18: „Hinführen“ up to 30 km on foot and 80 km by bike (straight line), then „Zu weit …“. */
    @Test fun guideMeUpTo30KmOnFootAnd80KmByBike() {
        val bikes = listOf(Activity.BIKE_TOURING, Activity.BIKE_TREKKING, Activity.EBIKE, Activity.MTB, Activity.EMTB)
        for ((a, km) in listOf(Activity.HIKE to 30.0) + bikes.map { it to 80.0 }) for ((d, offered) in listOf(km - 0.5 to true, km + 0.5 to false)) {
            val nav = Navigator(NavSession.start(NavKind.PLAN, "Monaco", a, 2, line(0.0 to 0.0, 2_700.0 to 0.0), listOf(pt(0.0, 0.0), pt(2_700.0, 0.0))))
            repeat(40) { i -> nav.onFix(Trace.fix(-d * 1000.0, 0.0, i * 1000L)) }
            val p = nav.prompt as NavPrompt.FarStart
            assertEquals("$a ${p.distanceM.toInt()} m", offered, !p.tooFar)
            assertEquals("a tap on „Hinführen“ ($a, ${p.distanceM.toInt()} m)", offered, nav.leadThere(p.id).job != null)
        }
    }

    /** Chriss 2026-11-29 12:45, picture b: beyond the limit the question says why and offers only „Ohne Route weiter“. */
    @Test fun beyondTheLimitGuideMeIsNotOffered() {
        val far = NavPrompt.FarStart(1, 828_000.0, 180.0)
        assertTrue(far.tooFar)
        assertTrue(NavText.state(far), NavText.state(far).endsWith("\n" + Txt.s(Res.string.nav_far_too_far)))
        val near = NavPrompt.FarStart(1, 20_000.0, 180.0)
        assertTrue(!near.tooFar && !NavText.state(near).contains("\n"))
        val ui = java.io.File("../app/src/main/java/com/onpath/app/ui/NavStartMessages.kt").readText()
        assertTrue("the box", ui.contains("MessageButton(NavText.LEAD, onLead).takeUnless { p.tooFar }"))
        val svc = java.io.File("../app/src/main/java/com/onpath/app/recording/RecordingService.kt").readText()
        assertTrue("the lock screen", svc.contains("if (!pr.tooFar) b.addAction(0, NavText.LEAD"))
    }
}
