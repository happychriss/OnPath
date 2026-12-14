package com.onpath.app.routing

import com.onpath.app.data.Geo
import com.onpath.app.poi.inGerman
import com.onpath.app.domain.PlanGap
import com.onpath.app.domain.PlanGaps
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A plan point the route does not reach (owner 2026-11-07, Pixel "Meran → Mutkopf" at Hike T1: the line stopped 552 m
 * short of ② and the sheet only said "kein Weg für Wandern"): the app finds the easiest level / activity that does
 * reach it – routing only the missing piece – and the red line says so: "② erst ab T2 erreichbar".
 */
class PlanReachTest {
    /** Where the T1 route stopped (on a way) and ② ~550 m further up, as in the owner's case. */
    private val end = GeoPoint(46.70580, 11.13740)
    private val two = GeoPoint(46.71077, 11.13787)
    private val gap = PlanGap(1, two, end, Geo.distance(two, end))

    /** Reaches the target when [reaches] says so for (activity, T level); else stops at the start of the request. */
    private class Engine(val reaches: (Activity, Int) -> Boolean, val fail: (Activity, Int) -> Boolean = { _, _ -> false }) : RoutingEngine {
        val calls = mutableListOf<Triple<List<GeoPoint>, Activity, Int>>()
        override fun route(waypoints: List<GeoPoint>, activity: Activity, sacLimit: Int): RouteResult =
            route(waypoints, activity, sacLimit, RouteLimits(30_000))
        override fun route(waypoints: List<GeoPoint>, activity: Activity, sacLimit: Int, limits: RouteLimits): RouteResult {
            calls += Triple(waypoints, activity, sacLimit)
            if (fail(activity, sacLimit)) throw RoutingException("No route found near this point")
            val a = waypoints.first(); val b = waypoints.last()
            val endAt = if (reaches(activity, sacLimit)) b else a
            val line = listOf(a, GeoPoint((a.lat + endAt.lat) / 2, (a.lon + endAt.lon) / 2), endAt)
            return RouteResult(line, Geo.distance(a, endAt), 0.0, 0.0, 60.0, matched = listOf(a, endAt))
        }
    }

    @Test fun ownerCaseHikeT1IsReachedAtT2() {
        val e = Engine({ a, t -> a == Activity.HIKE && t >= 2 })
        val r = PlanReach.find(e, gap, Activity.HIKE, 1)!!
        assertEquals(PlanReach.Fix.Level(2), r.fix)
        // only the missing piece is routed, once
        assertEquals(listOf(Triple(listOf(end, two), Activity.HIKE, 2)), e.calls)
        assertEquals(two, r.way.last())
        assertEquals("② erst ab T2 erreichbar", inGerman { PlanGaps.reachText(listOf(gap), r) })
        assertEquals("② only reachable at T2 or above", PlanGaps.reachText(listOf(gap), r))
    }

    @Test fun triesTheLevelsUpToT5InOrder() {
        val e = Engine({ _, t -> t >= 4 }, fail = { _, t -> t == 3 })
        assertEquals(PlanReach.Fix.Level(4), PlanReach.find(e, gap, Activity.HIKE, 2)!!.fix)
        assertEquals(listOf(3, 4), e.calls.map { it.third })
    }

    @Test fun nothingUpToT5() {
        val e = Engine({ _, _ -> false })
        val r = PlanReach.find(e, gap, Activity.HIKE, 1)!!
        assertEquals(PlanReach.Fix.None, r.fix)
        assertEquals(listOf(2, 3, 4, 5), e.calls.map { it.third })
        assertEquals("② nicht erreichbar", inGerman { PlanGaps.reachText(listOf(gap), r) })
        assertEquals("② not reachable", PlanGaps.reachText(listOf(gap), r))
        // the missing piece itself is what "Show" draws when nothing reaches the point
        assertEquals(listOf(end, two), r.way)
    }

    @Test fun atT5ThereIsNothingToTry() {
        val e = Engine({ _, _ -> true })
        assertEquals(PlanReach.Fix.None, PlanReach.find(e, gap, Activity.HIKE, 5)!!.fix)
        assertTrue(e.calls.isEmpty())
    }

    @Test fun bikeTheRougherBikeThatReachesIt() {
        val e = Engine({ a, _ -> a == Activity.BIKE_TREKKING })
        val r = PlanReach.find(e, gap, Activity.BIKE_TOURING, 2)!!
        assertEquals(PlanReach.Fix.Bike(Activity.BIKE_TREKKING), r.fix)
        assertEquals("② nur mit Gravelbike erreichbar", inGerman { PlanGaps.reachText(listOf(gap), r) })
        assertEquals("② only reachable by Gravelbike", PlanGaps.reachText(listOf(gap), r))
    }

    @Test fun bikeOrderGravelThenMtb() {
        val e = Engine({ a, _ -> a == Activity.MTB })
        assertEquals(PlanReach.Fix.Bike(Activity.MTB), PlanReach.find(e, gap, Activity.BIKE_TOURING, 2)!!.fix)
        assertEquals(listOf(Activity.BIKE_TREKKING, Activity.MTB), e.calls.map { it.second })
        val ee = Engine({ a, _ -> a == Activity.EMTB })
        assertEquals(PlanReach.Fix.Bike(Activity.EMTB), PlanReach.find(ee, gap, Activity.EBIKE, 2)!!.fix)
    }

    @Test fun bikeOnlyOnFoot() {
        val e = Engine({ a, t -> a == Activity.HIKE && t >= 2 })
        val r = PlanReach.find(e, gap, Activity.MTB, 2)!!
        assertEquals(PlanReach.Fix.OnFoot(2), r.fix)
        assertEquals(listOf(Activity.HIKE to 1, Activity.HIKE to 2), e.calls.map { it.second to it.third })
        assertEquals("② mit dem Rad nicht erreichbar – zu Fuß T2", inGerman { PlanGaps.reachText(listOf(gap), r) })
        assertEquals("② not reachable by bike – on foot T2", PlanGaps.reachText(listOf(gap), r))
    }

    @Test fun bikeNothingAtAll() {
        val r = PlanReach.find(Engine({ _, _ -> false }), gap, Activity.BIKE_TREKKING, 2)!!
        assertEquals(PlanReach.Fix.None, r.fix)
        assertEquals("② nicht erreichbar", inGerman { PlanGaps.reachText(listOf(gap), r) })
    }

    @Test fun cancelledMeansUnknown() {
        val e = Engine({ _, _ -> true })
        assertNull(PlanReach.find(e, gap, Activity.HIKE, 1) { true })
        assertTrue(e.calls.isEmpty())
    }

    /**
     * Rule 1 (S10 field case 0.18.19, docs/team/items/2026-12-04-route-not-ready.md): the probe is background work – it never
     * waits for the router (each try was RouteLimits(5 s) and waited for the lock: 7 × 5 s BUSY, then "② nicht erreichbar").
     */
    @Test fun everyTryIsBackgroundWorkWithItsOwnCancel() {
        val limits = mutableListOf<RouteLimits>()
        val e = object : RoutingEngine {
            override fun route(waypoints: List<GeoPoint>, activity: Activity, sacLimit: Int): RouteResult = error("only with limits")
            override fun route(waypoints: List<GeoPoint>, activity: Activity, sacLimit: Int, limits: RouteLimits): RouteResult {
                record(limits)
                throw RoutingException("No route found near this point")
            }
            fun record(l: RouteLimits) { limits += l }
        }
        val plan = RouteCancel()
        assertEquals(PlanReach.Fix.None, PlanReach.find(e, gap, Activity.HIKE, 3, plan)!!.fix)
        assertEquals(2, limits.size)
        assertTrue("never waits for the router", limits.all { it.background })
        assertTrue("its own cancel: giving way never cancels the user's plan run", limits.all { it.cancel != null && it.cancel !== plan })
    }

    @Test fun aBusyRouterStopsEveryTryAtOnceAndNeverSaysNotReachable() {
        val busy = com.onpath.app.routing.RouterGate.busyText()
        val e = Engine({ _, _ -> false }, fail = { _, _ -> true })
        val busyEngine = object : RoutingEngine by e {
            override fun route(waypoints: List<GeoPoint>, activity: Activity, sacLimit: Int, limits: RouteLimits): RouteResult {
                e.calls += Triple(waypoints, activity, sacLimit)
                limits.cancel?.cancel() // the gate: the owner sees a cancel, the request ends BUSY
                throw RoutingException(busy, kind = RoutingException.Kind.BUSY)
            }
        }
        val thrown = runCatching { PlanReach.find(busyEngine, gap, Activity.BIKE_TOURING, 2) }.exceptionOrNull()
        assertEquals("one try, not 7", 1, e.calls.size)
        assertEquals("the caller asks again when the router is free", RoutingException.Kind.BUSY, (thrown as RoutingException).kind)
    }

    @Test fun aUserRouteThatTakesTheRouterMidTryIsGivingWayNotNoWay() {
        // the gate cancelled the probe's own search for a user route: BRouter ends it as cancelled
        val e = object : RoutingEngine {
            var n = 0
            override fun route(waypoints: List<GeoPoint>, activity: Activity, sacLimit: Int): RouteResult = error("only with limits")
            override fun route(waypoints: List<GeoPoint>, activity: Activity, sacLimit: Int, limits: RouteLimits): RouteResult {
                n++
                limits.cancel!!.cancel()
                throw RoutingException(RouterRules.CANCELLED)
            }
        }
        val thrown = runCatching { PlanReach.find(e, gap, Activity.HIKE, 1, RouteCancel()) }.exceptionOrNull()
        assertEquals(1, e.n)
        assertEquals(RoutingException.Kind.BUSY, (thrown as RoutingException).kind)
    }

    /** Throws [what] at every try, each taking [tookMs] of [clock]. */
    private class Unclear(val tookMs: Long = 0, val what: () -> Exception) : RoutingEngine {
        var clock = 0L
        val limits = mutableListOf<Long>()
        override fun route(waypoints: List<GeoPoint>, activity: Activity, sacLimit: Int): RouteResult = error("only with limits")
        override fun route(waypoints: List<GeoPoint>, activity: Activity, sacLimit: Int, limits: RouteLimits): RouteResult {
            this.limits += limits.timeoutMs; clock += tookMs
            throw what()
        }
    }

    /**
     * Rule 2 of docs/team/items/2026-12-04-route-not-ready.md: „nicht erreichbar“ only when the router ran and said so. A try that
     * ran into its time limit, has no routing data or failed says nothing about the point: the search ends (no 7 × 5 s), the
     * sheet keeps the missing metres.
     */
    @Test fun aTryWithoutAnAnswerEndsTheSearchAndNeverSaysNotReachable() {
        val cases = mapOf("time limit" to { RoutingException("took too long", timedOut = true) },
            "no data" to { RoutingException("no data", kind = RoutingException.Kind.NO_DATA) },
            "too complex" to { RoutingException("too complex", kind = RoutingException.Kind.TOO_COMPLEX) },
            "no engine" to { RoutingException("no engine", kind = RoutingException.Kind.UNAVAILABLE) },
            "a broken file" to { IllegalStateException("broken") })
        for ((name, what) in cases) {
            val e = Unclear(what = what)
            assertNull(name, PlanReach.find(e, gap, Activity.BIKE_TOURING, 2))
            assertEquals("$name: one try, not 7", 1, e.limits.size)
        }
        // a level that timed out may well have a way: the next one that reaches the point is not „erst ab T3“
        val e = object : RoutingEngine by Engine({ _, t -> t >= 3 }) {
            override fun route(waypoints: List<GeoPoint>, activity: Activity, sacLimit: Int, limits: RouteLimits): RouteResult =
                if (sacLimit == 2) throw RoutingException("took too long", timedOut = true) else route(waypoints, activity, sacLimit)
        }
        assertNull(PlanReach.find(e, gap, Activity.HIKE, 1))
    }

    /** The route is on the map only after the search: all tries together have one time limit, not each its own. */
    @Test fun allTriesTogetherHaveOneTimeLimit() {
        val slow = Unclear(tookMs = 2_000) { RoutingException("No route found near this point") }
        assertNull("out of time before every profile said no", PlanReach.find(slow, gap, Activity.BIKE_TOURING, 2, now = { slow.clock }))
        assertEquals(listOf(5_000L, 3_000L, 1_000L), slow.limits)
        val quick = Unclear(tookMs = 40) { RoutingException("No route found near this point") }
        assertEquals(PlanReach.Fix.None, PlanReach.find(quick, gap, Activity.BIKE_TOURING, 2, now = { quick.clock })!!.fix)
        assertEquals(7, quick.limits.size)
    }

    @Test fun aSkippedStopIsNotSearched() {
        val e = Engine({ _, _ -> true })
        assertNull(PlanReach.find(e, gap.copy(skipped = true), Activity.HIKE, 1))
        assertTrue(e.calls.isEmpty())
    }

    // ---- a named point a few metres beside the way (Play test 2026-12-13: a town's middle as the start read „① nicht erreichbar“) ----

    /** The route starts on the street 40 m from the town's middle: the nearest way there is. */
    private val street = GeoPoint(51.16870, 6.93060)
    private val middle = GeoPoint(51.16906, 6.93060)
    private val townGap = PlanGap(0, middle, street, Geo.distance(middle, street))

    /** Every profile ends [offM] north-south of the point, as the real router does (Hilden, E5_N50.rd5). */
    private fun endsBeside(offM: (Activity, Int) -> Double) = object : RoutingEngine {
        override fun route(waypoints: List<GeoPoint>, activity: Activity, sacLimit: Int): RouteResult {
            val end = GeoPoint(middle.lat - offM(activity, sacLimit) / 111_195.0, middle.lon)
            return RouteResult(listOf(street, end), Geo.distance(street, end), 0.0, 0.0, 1.0, matched = listOf(street, end))
        }
        override fun route(waypoints: List<GeoPoint>, activity: Activity, sacLimit: Int, limits: RouteLimits) = route(waypoints, activity, sacLimit)
    }

    private fun line(g: PlanGap, r: PlanReach?, a: Activity) =
        inGerman { PlanGaps.reachText(listOf(g), r) ?: PlanGaps.text(listOf(g), a) { "Hilden" } }

    @Test fun aTownsMiddleBesideTheStreetIsNotCalledUnreachable() {
        // every profile ends on the same street, nothing gets closer: no „only by Gravelbike“, no „not reachable“ – the metres
        val e = endsBeside { _, _ -> townGap.distanceM }
        for (a in listOf(Activity.BIKE_TOURING, Activity.HIKE, Activity.MTB)) assertNull(a.name, PlanReach.find(e, townGap, a, 2))
        assertEquals("Erste 40 m ab „Hilden“: kein Weg für Fahrrad", line(townGap, PlanReach.find(e, townGap, Activity.BIKE_TOURING, 2), Activity.BIKE_TOURING))
        // at T5 nothing is left to try: the same
        assertNull(PlanReach.find(e, townGap, Activity.HIKE, 5))
        // the route ends on the very spot: the router answers with a single point, or with no route
        assertNull(PlanReach.find(Engine({ _, _ -> false }, fail = { _, _ -> true }), townGap, Activity.BIKE_TOURING, 2))
    }

    @Test fun aRougherWayThatReallyGetsToTheNearPointIsSaid() {
        val e = endsBeside { a, _ -> if (a == Activity.MTB) 4.0 else townGap.distanceM }
        assertEquals(PlanReach.Fix.Bike(Activity.MTB), PlanReach.find(e, townGap, Activity.BIKE_TOURING, 2)!!.fix)
        val foot = endsBeside { a, t -> if (a == Activity.HIKE && t >= 2) 10.0 else townGap.distanceM }
        assertEquals(PlanReach.Fix.OnFoot(2), PlanReach.find(foot, townGap, Activity.BIKE_TOURING, 2)!!.fix)
    }

    @Test fun textForTheFirstGapOnlyWithMore() {
        val r = PlanReach.find(Engine({ _, t -> t >= 2 }), gap, Activity.HIKE, 1)!!
        val other = PlanGap(3, two, end, 300.0)
        assertEquals("② erst ab T2 erreichbar (+1 weitere)", inGerman { PlanGaps.reachText(listOf(gap, other), r) })
        // a hint for another point (an older result) is not used
        assertNull(PlanGaps.reachText(listOf(other), r))
    }

    @Test fun pointNumbersAsCircledDigits() {
        assertEquals("①", PlanGaps.pointSign(0))
        assertEquals("⑳", PlanGaps.pointSign(19))
        assertEquals("Punkt 21", inGerman { PlanGaps.pointSign(20) })
        assertEquals("point 21", PlanGaps.pointSign(20))
    }
}
