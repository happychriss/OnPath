package com.onpath.app.routing

import com.onpath.app.data.Geo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The Planner routes leg by leg (PLANNER_VERSION 4, owner 2026-11-05): one request of two points per leg. */
class PlannerTest {

    /** Records every request; returns the waypoints as geometry with fixed numbers per request. */
    private class FakeEngine : RoutingEngine {
        val calls = mutableListOf<List<GeoPoint>>()
        override fun route(waypoints: List<GeoPoint>, activity: Activity, sacLimit: Int): RouteResult {
            calls += waypoints
            return RouteResult(waypoints, 1000.0 * (waypoints.size - 1), 10.0, 5.0, 60.0,
                wayTypes = listOf(Share("path", 600.0), Share("road", 400.0)), surfaces = listOf(Share("gravel", 1000.0)))
        }
    }

    private val pts = (0..4).map { GeoPoint(46.6 + it * 0.01, 11.1) }

    @Test fun everyLegIsOneRequestOfTwoPoints() {
        val e = FakeEngine()
        val r = Planner(e).plan(pts, Activity.HIKE, 3)
        assertEquals(pts.zipWithNext { a, b -> listOf(a, b) }, e.calls)
        assertEquals(4, r.legs.size)
        assertEquals(Geo.length(pts), r.distanceM, 0.001) // the line's own metres
    }

    @Test fun pinnedPointsChangeNoRequestAndTheNumbersAddUp() {
        val e = FakeEngine()
        val r = Planner(e).plan(pts, Activity.HIKE, 3, pinned = setOf(2))
        assertEquals(pts.zipWithNext { a, b -> listOf(a, b) }, e.calls)
        assertEquals(Geo.length(pts), r.distanceM, 0.001) // the line's own metres
        assertEquals(40.0, r.ascentM, 0.0)
        assertEquals(20.0, r.descentM, 0.0)
        assertEquals(240.0, r.durationS, 0.0)
        assertEquals(listOf(Share("path", 2400.0), Share("road", 1600.0)), r.wayTypes)
        assertEquals(listOf(Share("gravel", 4000.0)), r.surfaces)
        assertEquals(pts, r.points) // every point appears once, exactly
        assertNull(r.error)
    }

    /** Snaps every point 0.0005° south (≈ 55 m) and reports that as matched; [failOn] requests fail. */
    private class SnapEngine(val failOn: (List<GeoPoint>) -> Boolean = { false }) : RoutingEngine {
        val calls = mutableListOf<List<GeoPoint>>()
        override fun route(waypoints: List<GeoPoint>, activity: Activity, sacLimit: Int): RouteResult {
            calls += waypoints
            if (failOn(waypoints)) throw RoutingException("No route.")
            val s = waypoints.map { GeoPoint(it.lat - 0.0005, it.lon) }
            return RouteResult(s, 1000.0, 0.0, 0.0, 60.0, matched = s)
        }
    }
    private fun south(p: GeoPoint) = GeoPoint(p.lat - 0.0005, p.lon)

    @Test fun snappedToWhereTheRouterMatched() {
        val r = Planner(SnapEngine()).plan(pts, Activity.HIKE, 3)
        assertEquals(pts.map(::south), r.snapped)
        assertTrue(r.skipped.isEmpty())
    }

    @Test fun aFailedLegIsAStraightLineMeetingItsNeighbours() {
        // leg 2 → 3 fails: points 0..1 and 2..4 still get snapped from their routed legs
        val e = SnapEngine { it == listOf(pts[1], pts[2]) }
        val r = Planner(e).plan(pts, Activity.HIKE, 3)
        assertEquals(pts.map(::south), r.snapped)
        val straight = r.legs[1]
        assertTrue(straight.straight)
        assertEquals(listOf(south(pts[1]), south(pts[2])), straight.points) // meets the routed legs
        assertTrue(r.legs.filterIndexed { i, _ -> i != 1 }.none { it.straight })
        assertEquals(Planner.legError(2, 3, RoutingException("No route.")), r.error)
    }

    @Test fun straightLineEngineSnapsNothing() {
        val r = Planner(StraightLineEngine()).plan(pts, Activity.HIKE, 3)
        assertTrue(r.snapped.all { it == null })
    }

    /**
     * A point ON a footway, reachable only there and back: a whole BRouter request cut that detour (its via correction).
     * Leg by leg every point is a request end, so the line goes to it.
     */
    @Test fun pointOnAWayIsAlwaysVisited() {
        val a = GeoPoint(51.1742, 6.9235); val b = GeoPoint(51.1544, 6.9422); val c = GeoPoint(51.1458, 6.9265)
        val e = object : RoutingEngine {
            val calls = mutableListOf<List<GeoPoint>>()
            override fun route(waypoints: List<GeoPoint>, activity: Activity, sacLimit: Int): RouteResult {
                calls += waypoints
                return RouteResult(waypoints, 1000.0, 0.0, 0.0, 60.0, matched = waypoints)
            }
        }
        val r = Planner(e).plan(listOf(a, b, c), Activity.BIKE_TREKKING, 3)
        assertEquals(listOf(listOf(a, b), listOf(b, c)), e.calls)
        assertTrue("the route goes through point 2", r.points.contains(b))
        assertEquals(b, r.snapped[1]) // no gap: the plan sheet shows no "no way" line
        assertNull(r.error)
    }

    /**
     * Field bug 2026-10-30 (TU Dortmund, Bike): stop 3 on a path south of some steps, BRouter matched it 4.5 m from the
     * tap; inside a whole request its via correction cut the there-and-back and the line passed 47 m from the spot. Leg by
     * leg the stop is a request end: its legs end at its spot, the line passes it (core feature C3).
     */
    private class StepsCutEngine(val stop: GeoPoint, val spot: GeoPoint, val passBy: GeoPoint) : RoutingEngine {
        val calls = mutableListOf<List<GeoPoint>>()
        override fun route(waypoints: List<GeoPoint>, activity: Activity, sacLimit: Int): RouteResult {
            calls += waypoints
            val matched = waypoints.map { if (it == stop) spot else it }
            val line = matched.mapIndexed { i, p -> if (p == spot && i in 1 until matched.lastIndex) passBy else p }
            return RouteResult(line, 1000.0, 0.0, 0.0, 60.0, matched = matched)
        }
    }
    private val east = (0..4).map { GeoPoint(51.4870, 7.4100 + it * 0.003) }
    /** [meters] north of [p] (0.00001° lat ≈ 1.11 m). */
    private fun north(p: GeoPoint, meters: Double) = GeoPoint(p.lat + meters / 111_195.0, p.lon)

    @Test fun stopOnAPathMatched4mAndCut47mFromItsSpotIsVisited() {
        val spot = north(east[2], -47.0)          // matched spot: 47 m south of the line
        val stop = north(spot, -4.5)              // tapped 4.5 m beside its path
        val wps = listOf(east[0], east[1], stop, east[3], east[4])
        val e = StepsCutEngine(stop, spot, east[2])
        assertTrue("a whole request misses the spot by 47 m", WaypointSnap.distToLine(spot, e.route(wps, Activity.BIKE_TOURING, 2).points) in 46.0..48.0)
        e.calls.clear()
        val r = Planner(e).plan(wps, Activity.BIKE_TOURING, 2)
        assertEquals("one request per leg, stop 3 a request end", wps.zipWithNext { a, b -> listOf(a, b) }, e.calls)
        assertTrue("the line goes to stop 3's spot", WaypointSnap.distToLine(spot, r.points) < 1.0)
        assertEquals(spot, r.snapped[2])
        assertTrue(r.skipped.isEmpty())
    }

    /** A stop the router cannot reach even as a request end (its legs end 30 m short of its spot) stays skipped – shown. */
    @Test fun aStopStillCutAfterTheLastPassIsReportedSkipped() {
        val wps = (0..6).map { GeoPoint(51.4870, 7.4100 + it * 0.003) }.mapIndexed { i, p -> if (i in 1..5) north(p, -30.0) else p }
        val e = object : RoutingEngine {
            var n = 0
            override fun route(waypoints: List<GeoPoint>, activity: Activity, sacLimit: Int): RouteResult {
                n++
                val line = waypoints.map { if (it == wps[3]) north(it, 30.0) else it }
                return RouteResult(line, 1000.0, 0.0, 0.0, 60.0, matched = waypoints)
            }
        }
        val r = Planner(e).plan(wps, Activity.BIKE_TOURING, 2)
        assertEquals(setOf(3), r.skipped)
        assertEquals(6, e.n) // one request per leg – nothing routed twice
        assertTrue((0..6).filter { it != 3 }.all { WaypointSnap.distToLine(wps[it], r.points) < 1.0 })
    }

    /**
     * Field bug (planner, Meraner Höhenweg, 2026-11-18): the plan's top line read ↑ 5891 m ↓ 5420 m for a ring whose
     * days added up to ↑ 5422 m – the top summed BRouter's per-leg ascent (its own 5 m filter on fine elevation data,
     * descent counted with 10 m). The plan's ascent / descent are its line's ([Planner.climb]), as the days count them.
     */
    @Test fun aRingClimbsAsMuchAsItDescendsAndTheDaysAddUpToTheTop() {
        // a ring of 4 legs with noisy elevations (5 m wiggles BRouter's 5 m filter would count); the router reports
        // per leg an ascent its own filter gave (10 m too much) and descent with 10 m
        val eles = listOf(500.0, 506.0, 501.0, 540.0, 534.0, 580.0, 575.0, 600.0, 570.0, 576.0, 540.0, 545.0, 500.0)
        val ring = eles.indices.map { i ->
            val a = 2 * Math.PI * i / (eles.size - 1)
            GeoPoint(46.7 + 0.01 * Math.sin(a), 11.1 + 0.015 * (1 - Math.cos(a)), eles[i])
        }.let { it.dropLast(1) + it[0] }
        val wps = listOf(ring[0], ring[3], ring[6], ring[9], ring[12])
        val e = object : RoutingEngine {
            override fun route(waypoints: List<GeoPoint>, activity: Activity, sacLimit: Int): RouteResult {
                val from = wps.indexOf(waypoints.first()) * 3
                val piece = ring.subList(from, from + 4)
                val (up, down) = Planner.climb(piece)
                return RouteResult(piece, Geo.length(piece), up + 10.0, down, 60.0)
            }
        }
        val r = Planner(e).plan(wps, Activity.HIKE, 3)
        val (up, down) = Planner.climb(r.points)
        assertEquals(up, r.ascentM, 0.0)
        assertEquals(down, r.descentM, 0.0)
        assertEquals("a ring: up ≈ down (the filter's buffer)", r.ascentM, r.descentM, Planner.ELE_FILTER_M)
        val days = DayLine.of(r.points, Activity.HIKE)
        assertEquals("the days add up to the top", r.ascentM, days.upM.last(), 0.0)
        assertEquals(r.descentM, days.downM.last(), 0.0)
    }

    /**
     * One length everywhere (2026-12-28): the head said 4.6 km (the router's own metres, summed per leg), the profile's end and the
     * goal's row 4.5 km (the drawn line); the Meraner Höhenweg 94.3 and 94.2. The plan's length is its line's, as the days count it.
     */
    @Test fun thePlansLengthIsItsLinesLikeTheProfileAndTheDays() {
        val wps = listOf(GeoPoint(46.70, 11.10, 500.0), GeoPoint(46.71, 11.11, 600.0), GeoPoint(46.72, 11.12, 700.0))
        val e = object : RoutingEngine { // the router counts 2 % more than its line's points
            override fun route(waypoints: List<GeoPoint>, activity: Activity, sacLimit: Int): RouteResult =
                RouteResult(waypoints, Geo.length(waypoints) * 1.02, 100.0, 0.0, 60.0)
        }
        val r = Planner(e).plan(wps, Activity.HIKE, 3)
        assertEquals(ProfileData.of(r.points)!!.total, r.distanceM, 0.001)
        assertEquals(DayLine.of(r.points, Activity.HIKE).distM.last(), r.distanceM, 0.001)
        assertEquals("the time stays the router's", 120.0, r.durationS, 0.001)
    }

    @Test fun climbMirrorsBRoutersTenMetreFilter() {
        fun line(vararg e: Double) = e.mapIndexed { i, v -> GeoPoint(51.48, 7.4 + i * 0.001, v) }
        assertEquals(0.0 to 0.0, Planner.climb(line(100.0, 108.0, 100.0, 109.0)))
        assertEquals(10.0 to 0.0, Planner.climb(line(100.0, 120.0)))
        assertEquals(10.0 to 10.0, Planner.climb(line(100.0, 120.0, 100.0)))
    }
}
