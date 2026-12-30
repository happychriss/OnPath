package com.onpath.app.routing

import com.onpath.app.data.Geo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The corridor import (Package B, Chriss 2026-12-08: the fewest plan points; synthetic tracks only). */
class TrackCorridorTest {
    private val m = 0.0000089932
    private fun p(x: Double, y: Double) = GeoPoint(46.0 + y * m, 11.0 + x * m / 0.6947)
    private fun line(vararg c: Pair<Double, Double>, stepM: Double = 10.0): List<GeoPoint> {
        val out = ArrayList<GeoPoint>()
        for (k in 0 until c.size - 1) {
            val (x0, y0) = c[k]; val (x1, y1) = c[k + 1]
            val n = (kotlin.math.hypot(x1 - x0, y1 - y0) / stepM).toInt().coerceAtLeast(1)
            for (s in 0 until n) out += p(x0 + (x1 - x0) * s / n, y0 + (y1 - y0) * s / n)
        }
        out += p(c.last().first, c.last().second); return out
    }

    /** „The router“: a straight line between the two points, shifted sideways by [offsetM] in its middle. */
    private class Straight(val offsetM: Double = 0.0, val noRouteOver: ((GeoPoint, GeoPoint) -> Boolean)? = null) : RoutingEngine {
        var calls = 0
        override fun route(waypoints: List<GeoPoint>, activity: Activity, sacLimit: Int): RouteResult {
            calls++
            val a = waypoints.first(); val b = waypoints.last()
            if (noRouteOver?.invoke(a, b) == true) throw RoutingException("no way")
            val n = maxOf(20, (Geo.distance(a, b) / 50).toInt())
            val pts = (0..n).map {
                val f = it.toDouble() / n
                val side = if (f in 0.2..0.8) offsetM * 0.0000089932 else 0.0
                GeoPoint(a.lat + (b.lat - a.lat) * f + side, a.lon + (b.lon - a.lon) * f)
            }
            return RouteResult(pts, Geo.length(pts), 0.0, 0.0, 0.0)
        }
    }

    @Test fun aLongStraightTrackIsStartAndGoalWithoutSeedPoints() {
        // 60 km: TrackToPlan.fit seeds a point every 25 km; the corridor needs none
        val r = TrackCorridor.fit(line(0.0 to 0.0, 60_000.0 to 0.0, stepM = 20.0), Straight(), Activity.BIKE_TOURING)
        assertEquals(2, r.points.size)
        assertEquals(1.0, r.follows, 0.01)
    }

    @Test fun anLShapedTrackGetsOnePointNearTheCorner() {
        val r = TrackCorridor.fit(line(0.0 to 0.0, 3000.0 to 0.0, 3000.0 to 3000.0), Straight(), Activity.BIKE_TOURING)
        assertEquals(3, r.points.size)
        assertTrue("the middle point is near the corner", Geo.distance(r.points[1], p(3000.0, 0.0)) < 300)
        assertTrue(r.follows > 0.9)
    }

    @Test fun aParallelWayCountsOnALongTourButNotOnADayTour() {
        // the route runs 100 m beside the track for most of the way: a long tour's corridor (150 m) takes it, a day tour's (40 m) not
        val long = TrackCorridor.fit(line(0.0 to 0.0, 150_000.0 to 0.0, stepM = 25.0), Straight(offsetM = 100.0), Activity.BIKE_TOURING)
        assertEquals(2, long.points.size)
        val day = TrackCorridor.fit(line(0.0 to 0.0, 5_000.0 to 0.0), Straight(offsetM = 100.0), Activity.BIKE_TOURING)
        assertTrue("${day.points.size} points", day.points.size > 2)
    }

    @Test fun aStraightStepOfTheFileKeepsItsTwoEndsAndNothingBetween() {
        // a ferry drawn as one 5 km line between two 3 km rides; the router finds no way over the water
        val track = line(0.0 to 0.0, 3000.0 to 0.0) + listOf(p(8000.0, 0.0)) + line(8000.0 to 0.0, 11_000.0 to 0.0).drop(1)
        val water = { a: GeoPoint, b: GeoPoint -> minOf(a.lon, b.lon) < p(4000.0, 0.0).lon && maxOf(a.lon, b.lon) > p(7000.0, 0.0).lon }
        val r = TrackCorridor.fit(track, Straight(noRouteOver = water), Activity.BIKE_TOURING)
        assertTrue("the quay before the water", r.points.any { Geo.distance(it, p(3000.0, 0.0)) < 30 })
        assertTrue("the quay after the water", r.points.any { Geo.distance(it, p(8000.0, 0.0)) < 30 })
        assertTrue("no point in the water", r.points.none { it.lon > p(3100.0, 0.0).lon && it.lon < p(7900.0, 0.0).lon })
        assertEquals(4, r.points.size)
        // a train ride of 57 x 57 km in the recording's pause: one straight step, only the cells along it are kept –
        // every cell of its box was 2 million, about 250 MB (out of memory on a phone)
        val mx = java.lang.management.ManagementFactory.getThreadMXBean() as com.sun.management.ThreadMXBean
        val before = mx.getThreadAllocatedBytes(Thread.currentThread().id)
        val grid = TrackCorridor.Grid(listOf(p(0.0, 0.0), p(57_000.0, 57_000.0)), TrackToPlan.DEVIATION_M)
        val mb = (mx.getThreadAllocatedBytes(Thread.currentThread().id) - before) / 1_000_000
        assertTrue("$mb MB for one straight step", mb < 10)
        for (x in listOf(0.0, 10.0, 20_019.0, 40_001.0, 56_900.0)) { // 50 m aside = 35 m from the line, 60 m = 42 m
            assertTrue("beside it at $x", grid.near(p(x + 50, x)) && grid.near(p(x, x + 50)))
            assertTrue("too far at $x", !grid.near(p(x + 60, x)) && !grid.near(p(x, x + 60)))
        }
    }

    @Test fun aRoundTripKeepsItsFarPoint() {
        val r = TrackCorridor.fit(line(0.0 to 0.0, 3000.0 to 0.0, 3000.0 to 3000.0, 0.0 to 3000.0, 0.0 to 0.0), Straight(), Activity.HIKE)
        assertTrue("start = goal", Geo.distance(r.points.first(), r.points.last()) < 80)
        assertTrue("the far corner", r.points.any { Geo.distance(it, p(3000.0, 3000.0)) < 300 })
        assertTrue(r.follows > 0.9)
    }

    @Test fun aTrackThatWouldNeedTooManyPointsStaysUnderTheCap() {
        // 1 100 teeth of 300 m, 400 m high (330 km): a point per tooth at 150 m would be ~1 100; a wider corridor fits
        val c = (0..1100).map { (it * 300.0) to (if (it % 2 == 0) 0.0 else 400.0) }.toTypedArray()
        val r = TrackCorridor.fit(line(*c, stepM = 25.0), Straight(), Activity.BIKE_TOURING)
        assertTrue("${r.points.size} points", r.points.size <= TrackCorridor.CAP)
    }

    @Test fun theImportDropsTheSeedPointsOfALongTrack() {
        // 120 km straight: TrackToPlan.fit seeds a point every 25 km; the import (thinned) keeps start and goal only
        val track = line(0.0 to 0.0, 120_000.0 to 0.0, stepM = 25.0)
        assertTrue(TrackToPlan.fit(track, Straight(), Activity.BIKE_TOURING).points.size > 2)
        val r = TrackCorridor.thinned(track, Straight(), Activity.BIKE_TOURING)
        assertEquals(2, r.points.size)
        assertEquals(1.0, r.follows, 0.01)
    }

    @Test fun theImportKeepsADayToursCornerAndAParallelWayOnlyOnALongTour() {
        val day = TrackCorridor.thinned(line(0.0 to 0.0, 3000.0 to 0.0, 3000.0 to 3000.0), Straight(), Activity.HIKE)
        assertEquals(3, day.points.size)
        // 100 m beside the track: a day tour (≤ 100 km, 40 m) keeps its points, a long one (150 m) does without – but where the
        // track itself can be taken it is (TrackMendTest, Chriss 2026-12-27); here no way is nearer, so hardly a point more
        assertEquals(TrackToPlan.DEVIATION_M, TrackCorridor.thinCorridor(90_000.0), 0.0)
        assertEquals(TrackCorridor.THIN_LONG_M, TrackCorridor.thinCorridor(200_000.0), 0.0)
        val long = TrackCorridor.thinned(line(0.0 to 0.0, 200_000.0 to 0.0, stepM = 25.0), Straight(offsetM = 100.0), Activity.BIKE_TOURING)
        assertTrue("${long.points.size} points", long.points.size <= 3)
    }

    @Test fun theImportsProgressRunsOnceAndNeverPastItsEnd() {
        val seen = ArrayList<Pair<Int, Int>>()
        TrackCorridor.thinned(line(0.0 to 0.0, 60_000.0 to 0.0, 60_000.0 to 20_000.0, stepM = 25.0), Straight(), Activity.BIKE_TOURING) { c, b -> seen += c to b }
        assertTrue(seen.isNotEmpty())
        assertTrue("$seen", seen.all { (c, b) -> c <= b })
        assertTrue("$seen", seen.zipWithNext().all { (a, b) -> b.first.toDouble() / b.second >= a.first.toDouble() / a.second - 1e-9 })
        // by the place on the track: a straight easy tour is told in small steps too, and to the end (a bar that stands still is no sign of life)
        assertEquals("$seen", 1.0, seen.last().let { (c, b) -> c.toDouble() / b }, 0.0)
        assertTrue("$seen", seen.count { (c, b) -> c < b } >= 5)
        // no gaps to go round: no share kept for them that is jumped over at the end (it was 45 %)
        val steps = seen.map { (c, b) -> c.toDouble() / b }.zipWithNext { a, b -> b - a }
        assertTrue("$seen", steps.max() < 0.3)
        // a long gap is a long part of the bar: what is left for it once the rest is done
        fun leftForGaps(gapM: Double): Double {
            var at = 0.0
            ImportBar(80_000.0) { assertTrue("$at → $it", it >= at); at = it }.apply {
                work(ImportBar.Pass.MEND, gapM)
                for (pass in listOf(ImportBar.Pass.FIRST, ImportBar.Pass.CLOSE, ImportBar.Pass.CLEAN, ImportBar.Pass.AGAIN)) for (s in 1..10) at(pass, s / 10.0)
            }
            return 1 - at
        }
        assertEquals(0.0, leftForGaps(0.0), 1e-9)
        assertTrue("${leftForGaps(1_000.0)} ${leftForGaps(20_000.0)}", leftForGaps(1_000.0) < 0.15 && leftForGaps(20_000.0) > 0.5)
        // the planner's loading comes first: it moves the bar at once and by its bytes, a slow line has the longer part of it
        fun afterLoad(ms: Double): List<Double> {
            val told = ArrayList<Double>()
            ImportBar(80_000.0) { told += it }.apply {
                load(0, 1, 0.0, 0.0, 0.0)
                for (k in 0..10) load(1, 1, k / 10.0, 1.0, ms * k / 10)
                loaded()
                for (pass in listOf(ImportBar.Pass.FIRST, ImportBar.Pass.CLOSE, ImportBar.Pass.CLEAN, ImportBar.Pass.AGAIN, ImportBar.Pass.MEND)) at(pass, 1.0)
            }
            assertTrue("$told", told.first() > 0 && told.zipWithNext().all { (a, b) -> b >= a } && told.size >= 14)
            assertEquals(1.0, told.last(), 1e-9)
            return told
        }
        assertTrue(afterLoad(60_000.0)[11] > afterLoad(5_000.0)[11] + 0.2)
    }

    @Test fun aPlanIsNeverOverTheCapEvenWhenNothingRoutes() {
        // 1 200 start points and a router that answers nothing (the clean-up can drop none): still at most CAP, start and goal kept
        val none = object : RoutingEngine {
            override fun route(waypoints: List<GeoPoint>, activity: Activity, sacLimit: Int): RouteResult = throw RoutingException("no data")
        }
        val track = line(0.0 to 0.0, 120_000.0 to 0.0, stepM = 25.0)
        val start = TrackToPlan.resample(track, TrackToPlan.STEP_M).let { t -> (0 until 1200).map { t[it * (t.size - 1) / 1199] } }
        val r = TrackCorridor.fit(track, none, Activity.BIKE_TOURING, startFrom = start)
        assertTrue("${r.points.size} points", r.points.size <= TrackCorridor.CAP)
        assertTrue(Geo.distance(r.points.first(), track.first()) < 1 && Geo.distance(r.points.last(), track.last()) < 1)
    }

    /**
     * Field 2026-12-09 (a 95 km bike day tour, follows 81 %): the first pass ([TrackToPlan.fit]) ran out of calls before
     * the end of the track and left its last legs unsplit – the plan ran kilometres beside the track. A day tour's plan
     * follows the track ≥ 99 %.
     */
    @Test fun aDayTourFollowsItsTrackToTheEndEvenWhenTheFirstPassRunsOutOfCalls() {
        // 88 km (a day tour): 70 km along a straight line with 15 bumps (600 m out, 600 m along); the straight „router“ cuts every bump
        val c = ArrayList<Pair<Double, Double>>()
        for (k in 0 until 15) { val x = k * 4500.0; c += x to 0.0; c += (x + 2000) to 0.0; c += (x + 2000) to 600.0; c += (x + 2600) to 600.0; c += (x + 2600) to 0.0 }
        c += 70_000.0 to 0.0
        val track = line(*c.toTypedArray(), stepM = 25.0)
        assertTrue(com.onpath.app.data.Geo.length(track) < TrackCorridor.THIN_EXACT_UP_TO_M)
        val first = TrackToPlan.fit(track, Straight(), Activity.BIKE_TOURING)
        val r = TrackCorridor.thinned(track, Straight(), Activity.BIKE_TOURING)
        assertTrue("follows ${r.follows} (the first pass alone: ${first.follows}, ${first.calls} calls)", r.follows >= 0.99)
        assertTrue("${r.points.size} points", r.points.size <= 4 * 15 + 2)
    }

    /**
     * Field 2026-12-09 (a 101.6 km bike day, the plan 122 km): points on samples a few metres apart where the router may
     * not follow the track (a one-way street, the other carriageway) – each tiny leg looped round the block. A spot where
     * the „router“ can only loop gets no point; the plan stays at most 3 % longer than the track.
     */
    @Test fun aSpotTheRouterMayNotTakeGetsNoPointAndNoLoop() {
        // 20 km with a bend at 10 km; around the bend (9.9–10.1 km) a point can only be reached by a 2 km loop
        val track = line(0.0 to 0.0, 10_000.0 to 0.0, 20_000.0 to 600.0, stepM = 25.0)
        val zone = { p: GeoPoint -> p.lon > p(9_900.0, 0.0).lon && p.lon < p(10_100.0, 0.0).lon }
        val loop = object : RoutingEngine {
            override fun route(waypoints: List<GeoPoint>, activity: Activity, sacLimit: Int): RouteResult {
                val a = waypoints.first(); val b = waypoints.last()
                val n = maxOf(20, (Geo.distance(a, b) / 50).toInt())
                val straight = (0..n).map { GeoPoint(a.lat + (b.lat - a.lat) * it / n, a.lon + (b.lon - a.lon) * it / n) }
                // a point in the zone: the way there is a loop of 1 km out and back
                val pts = if (zone(a) || zone(b)) straight.take(1) + listOf(GeoPoint(a.lat + 1_000 * m, a.lon), GeoPoint(b.lat + 1_000 * m, b.lon)) + straight.drop(1) else straight
                return RouteResult(pts, Geo.length(pts), 0.0, 0.0, 0.0)
            }
        }
        val r = TrackCorridor.thinned(track, loop, Activity.BIKE_TOURING)
        assertTrue("no point in the spot: ${r.points.count(zone)}", r.points.none(zone))
        val planM = r.points.zipWithNext().sumOf { (a, b) -> Geo.length(loop.route(listOf(a, b), Activity.BIKE_TOURING, 3).points) }
        assertTrue("plan ${planM.toInt()} m for ${Geo.length(track).toInt()} m of track", planM <= Geo.length(track) * 1.03)
    }
}
