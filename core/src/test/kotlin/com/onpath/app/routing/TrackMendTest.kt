package com.onpath.app.routing

import com.onpath.app.data.Geo
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.hypot

/**
 * The import at a gap in the ways (field 2026-12-27, a 562 km bike tour: a closed river path of 1.2 km made the plan leave
 * the track for 7 km). Made-up places only; the „router“ is a shortest way over the drawn ways, one-way ones included.
 */
class TrackMendTest {
    private val m = 0.0000089932
    private fun p(x: Double, y: Double) = GeoPoint(46.0 + y * m, 11.0 + x * m / 0.6947)

    /** Ways as polylines of metres, a node every 25 m (ways meet where they share a corner); [cost] per metre, one-way or not. */
    private class Way(val cost: Double, val oneway: Boolean, vararg val c: Pair<Double, Double>)
    private inner class Net(vararg ways: Way) : RoutingEngine {
        val at = ArrayList<Pair<Double, Double>>()
        val out = ArrayList<ArrayList<Pair<Int, Double>>>()
        private val ids = HashMap<Pair<Long, Long>, Int>()
        private fun node(x: Double, y: Double) = ids.getOrPut(Math.round(x) to Math.round(y)) { at += x to y; out += ArrayList<Pair<Int, Double>>(); at.lastIndex }
        init {
            for (w in ways) for ((a, b) in w.c.toList().zipWithNext()) {
                val len = hypot(b.first - a.first, b.second - a.second); val n = Math.round(len / 25).toInt().coerceAtLeast(1)
                for (s in 0 until n) {
                    fun q(k: Int) = node(a.first + (b.first - a.first) * k / n, a.second + (b.second - a.second) * k / n)
                    val i = q(s); val j = q(s + 1)
                    out[i] += j to len / n * w.cost
                    if (!w.oneway) out[j] += i to len / n * w.cost
                }
            }
        }
        private fun nearest(g: GeoPoint): Int = at.indices.minBy { Geo.distance(p(at[it].first, at[it].second), g) }
        override fun route(waypoints: List<GeoPoint>, activity: Activity, sacLimit: Int): RouteResult {
            val from = nearest(waypoints.first()); val to = nearest(waypoints.last())
            val best = DoubleArray(at.size) { Double.MAX_VALUE }; val came = IntArray(at.size) { -1 }
            val open = java.util.PriorityQueue<Pair<Int, Double>>(compareBy { it.second })
            best[from] = 0.0; open += from to 0.0
            while (open.isNotEmpty()) {
                val (n, c) = open.poll()
                if (n == to) break
                if (c > best[n]) continue
                for ((k, l) in out[n]) if (c + l < best[k]) { best[k] = c + l; came[k] = n; open += k to c + l }
            }
            if (best[to] == Double.MAX_VALUE) throw RoutingException("no way")
            val pts = generateSequence(to) { came[it].takeIf { k -> k >= 0 } }.map { p(at[it].first, at[it].second) }.toList().asReversed()
            return RouteResult(pts, Geo.length(pts), 0.0, 0.0, 0.0)
        }
    }
    private fun line(vararg c: Pair<Double, Double>) = c.toList().zipWithNext().flatMap { (a, b) ->
        val n = (hypot(b.first - a.first, b.second - a.second) / 10).toInt()
        (0 until n).map { p(a.first + (b.first - a.first) * it / n, a.second + (b.second - a.second) * it / n) } } + p(c.last().first, c.last().second)

    private fun routed(r: TrackToPlan.Result, net: Net) = r.points.zipWithNext().flatMap { (a, b) -> net.route(listOf(a, b), Activity.BIKE_TOURING, 2).points }
    private fun missed(track: List<GeoPoint>, l: List<GeoPoint>) = 10.0 * track.count { Geo.distanceToLine(it.lat, it.lon, l) > 40 }
    private fun beside(track: List<GeoPoint>, l: List<GeoPoint>) = l.zipWithNext().sumOf { (a, b) ->
        if (Geo.distanceToLine((a.lat + b.lat) / 2, (a.lon + b.lon) / 2, track) > 40) Geo.distance(a, b) else 0.0 }

    /**
     * Anna imports her river tour. Between km 9 and 10.2 the bank path is closed (no way there); behind it the bank is a
     * dead end up to km 11.4, where a lane comes in. South of the river a shorter road tempts the router the whole way.
     */
    @Test fun aClosedPathIsGoneRoundCloselyAndThePlanIsBackOnTheTrackBehindIt() {
        val net = Net(Way(1.0, false, 0.0 to 0.0, 5000.0 to 0.0, 5000.0 to 1000.0, 9000.0 to 1000.0),
            Way(1.0, false, 10_200.0 to 1000.0, 11_400.0 to 1000.0, 15_000.0 to 1000.0, 15_000.0 to 0.0, 20_000.0 to 0.0),
            Way(1.3, false, 9000.0 to 1000.0, 9000.0 to 1500.0, 11_400.0 to 1500.0, 11_400.0 to 1000.0), // the way round
            Way(1.0, false, 5000.0 to 0.0, 10_000.0 to 0.0, 15_000.0 to 0.0), Way(1.0, false, 10_000.0 to 0.0, 10_000.0 to 700.0)) // the road, a yard near the gap
        val track = line(0.0 to 0.0, 5000.0 to 0.0, 5000.0 to 1000.0, 15_000.0 to 1000.0, 15_000.0 to 0.0, 20_000.0 to 0.0)
        val r = TrackCorridor.thinned(track, net, Activity.BIKE_TOURING)
        val l = routed(r, net)
        assertTrue("${missed(track, l)} m of track missed", missed(track, l) in 2300.0..2500.0) // the gap and the dead end behind it
        assertTrue("${beside(track, l)} m beside the track", beside(track, l) <= 3500.0)
        assertTrue("${r.points.size} points", r.points.size <= 6)
    }

    /** Ben's track goes 400 m up a one-way street; the parallel street is right beside it: taken, no ride round the block. */
    @Test fun aStreetAgainstItsDirectionIsPassedOnTheStreetBesideIt() {
        val net = Net(Way(1.0, false, 0.0 to 0.0, 5000.0 to 0.0), Way(1.0, true, 5400.0 to 0.0, 5000.0 to 0.0),
            Way(1.0, false, 5400.0 to 0.0, 10_000.0 to 0.0), Way(1.0, false, 5000.0 to 0.0, 5000.0 to 100.0, 5400.0 to 100.0, 5400.0 to 0.0))
        val track = line(0.0 to 0.0, 10_000.0 to 0.0)
        val l = routed(TrackCorridor.thinned(track, net, Activity.BIKE_TOURING), net)
        assertTrue("${Geo.length(l)} m", Geo.length(l) in 10_100.0..10_300.0)
        assertTrue("${missed(track, l)} m of track missed", missed(track, l) <= 420)
    }

    /** A long tour (200 km) keeps to its track where a road 100 m beside it is the quicker one (Chriss 2026-12-27: 40 m there too). */
    @Test fun aLongTourTakesItsOwnWayNotTheRoadBesideIt() {
        val net = Net(Way(1.0, false, 0.0 to 0.0, 100_000.0 to 0.0), Way(1.4, false, 100_000.0 to 0.0, 102_000.0 to 0.0),
            Way(1.0, false, 100_000.0 to 0.0, 100_000.0 to 100.0, 102_000.0 to 100.0, 102_000.0 to 0.0), Way(1.0, false, 102_000.0 to 0.0, 200_000.0 to 0.0))
        val track = line(0.0 to 0.0, 200_000.0 to 0.0)
        val r = TrackCorridor.thinned(track, net, Activity.BIKE_TOURING)
        val l = routed(r, net)
        assertTrue("${missed(track, l)} m of track missed", missed(track, l) <= 80)
        assertTrue("${r.points.size} points", r.points.size <= 4)
    }

    /** A 1.6 km piece between two gaps, only reached by a 1 km side road: not visited for a few metres of track and left again. */
    @Test fun aPieceBetweenTwoGapsIsNoRideInAndOut() {
        val net = Net(Way(1.0, false, 0.0 to 0.0, 4000.0 to 0.0), Way(1.0, false, 4200.0 to 0.0, 4500.0 to 0.0, 5800.0 to 0.0), Way(1.0, false, 6200.0 to 0.0, 12_000.0 to 0.0),
            Way(1.0, false, 4000.0 to 0.0, 4000.0 to 1000.0, 4500.0 to 1000.0, 6200.0 to 1000.0, 6200.0 to 0.0), Way(1.0, false, 4500.0 to 1000.0, 4500.0 to 0.0),
            Way(0.5, false, 1000.0 to 0.0, 1000.0 to 2000.0, 6200.0 to 2000.0, 6200.0 to 1000.0)) // a quicker road all the way round
        val r = TrackCorridor.thinned(line(0.0 to 0.0, 12_000.0 to 0.0), net, Activity.BIKE_TOURING)
        assertTrue("${r.points}", r.points.none { it.lon > p(4100.0, 0.0).lon && it.lon < p(6100.0, 0.0).lon })
        assertTrue("${Geo.length(routed(r, net))} m", Geo.length(routed(r, net)) < 14_300)
        // … but a track the router may only take in short pieces (200 m every 1.5 km, a road 300 m beside it) is not given up
        // for the road alone: many small savings never make one long stretch beside the track (field 2026-12-30: 29 → 93 km)
        val pieces = (0 until 8).map { 1500.0 + it * 1500 }
        val road = Net(Way(1.0, false, 0.0 to 0.0, 0.0 to 300.0, 13_500.0 to 300.0, 13_500.0 to 0.0, 15_500.0 to 0.0),
            *pieces.map { Way(1.0, false, it to 300.0, it to 0.0, it + 200 to 0.0, it + 200 to 300.0) }.toTypedArray())
        val track = line(0.0 to 0.0, 15_500.0 to 0.0)
        val off = routed(TrackCorridor.thinned(track, road, Activity.BIKE_TOURING), road).let { l -> track.map { Geo.distanceToLine(it.lat, it.lon, l) > 40 } }
        var now = 0; val longest = 10 * off.maxOf { now = if (it) now + 1 else 0; now }
        assertTrue("$longest m beside the track at a time", longest <= 4_000)
    }

    /** Where no way leads round the gap at all, the plan keeps both sides and the leg between them stays without a route. */
    @Test fun aGapWithoutAnyWayRoundItStaysOpen() {
        val net = Net(Way(1.0, false, 0.0 to 0.0, 5000.0 to 0.0), Way(1.0, false, 6000.0 to 0.0, 12_000.0 to 0.0))
        val r = TrackCorridor.thinned(line(0.0 to 0.0, 12_000.0 to 0.0), net, Activity.BIKE_TOURING)
        assertTrue("${r.failedLegs} legs without a route", r.failedLegs == 1)
        assertTrue("follows ${r.follows}", r.follows > 0.85)
    }
}
