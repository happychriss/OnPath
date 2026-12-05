package com.onpath.app.routing

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.max
import kotlin.random.Random

/**
 * S10 2026-12-04: 675 ms on the main thread in `Rd5Parts.forBox ← RoutingTiles.forLine ← MapDataFlow.loadTourMaps` (a whole
 * trip's line). [Rd5Parts.forCorridor] now skips points whose parts are the previous point's instead of building two sorted
 * sets per point; the parts must be exactly those of the old walk ([reference]) for every line.
 */
class Rd5PartsCorridorTest {

    /** The walk before 2026-12-04, kept as the reference: forPoint for every point and every ~1 km sample. */
    private fun reference(points: List<GeoPoint>, marginM: Double): Set<Rd5Parts.Part> {
        val out = sortedSetOf<Rd5Parts.Part>()
        val good = points.filter { !it.lat.isNaN() && !it.lon.isNaN() && abs(it.lat) <= 89.0 && abs(it.lon) <= 180.0 }
        good.forEachIndexed { i, p ->
            out += Rd5Parts.forPoint(p, marginM)
            val q = good.getOrNull(i + 1) ?: return@forEachIndexed
            val steps = ceil(max(abs(q.lat - p.lat), abs(q.lon - p.lon)) / 0.01).toInt()
            for (k in 1 until steps) {
                val f = k.toDouble() / steps
                out += Rd5Parts.forPoint(GeoPoint(p.lat + (q.lat - p.lat) * f, p.lon + (q.lon - p.lon) * f), marginM)
            }
        }
        return out
    }

    private fun same(line: List<GeoPoint>, marginM: Double) =
        assertEquals("margin $marginM, ${line.size} points from ${line.firstOrNull()}", reference(line, marginM), Rd5Parts.forCorridor(line, marginM))

    private val margins = listOf(0.0, 500.0, 2_000.0, 10_000.0, 20_000.0, Rd5Parts.CORRIDOR_MARGIN_M, 150_000.0)

    @Test fun randomWalksGiveTheOldParts() {
        val rnd = Random(20261204)
        repeat(300) {
            var lat = rnd.nextDouble(-88.0, 88.0); var lon = rnd.nextDouble(-179.0, 179.0)
            val step = listOf(0.0001, 0.003, 0.05, 0.4)[it % 4]
            val line = (0 until rnd.nextInt(1, 400)).map { _ ->
                lat = (lat + rnd.nextDouble(-step, step)).coerceIn(-89.5, 89.5)
                lon = (lon + rnd.nextDouble(-step, step)).coerceIn(-180.5, 180.5)
                GeoPoint(lat, lon)
            }
            same(line, margins[it % margins.size])
        }
    }

    @Test fun edgesGiveTheOldParts() {
        val lines = listOf(
            emptyList(),
            listOf(GeoPoint(46.5, 11.3)),
            // on whole degrees, across them, along them
            listOf(GeoPoint(46.0, 11.0), GeoPoint(47.0, 12.0), GeoPoint(47.0, 13.0), GeoPoint(46.0, 13.0)),
            // the antimeridian and the poles' limit (a box beyond 89° is none, the point's own part stays)
            listOf(GeoPoint(10.0, 179.9), GeoPoint(10.2, 180.0), GeoPoint(10.4, -180.0), GeoPoint(10.6, -179.8)),
            listOf(GeoPoint(88.95, 5.0), GeoPoint(89.0, 5.5), GeoPoint(88.7, 6.0), GeoPoint(-89.0, 0.0)),
            // broken points are left out, the line goes on
            listOf(GeoPoint(46.5, 11.3), GeoPoint(Double.NaN, 11.4), GeoPoint(95.0, 11.5), GeoPoint(46.9, 11.6)),
            // a long straight leg (unrouted days: samples every ~1 km) and the same point twice
            listOf(GeoPoint(45.1, 6.2), GeoPoint(49.8, 14.9), GeoPoint(49.8, 14.9), GeoPoint(45.1, 6.2)),
        )
        for (l in lines) for (m in margins) same(l, m)
    }

    @Test fun aWholeTripsLineIsFast() {
        // five days, ~125 km, a point every ~10 m: the shape of the S10's trip line
        val line = (0 until 12_500).map { i -> GeoPoint(47.0 + i * 6e-5 + 0.01 * kotlin.math.sin(i / 300.0), 10.0 + i * 5e-5) }
        same(line, 10_000.0)
        repeat(3) { Rd5Parts.forCorridor(line, 10_000.0) } // warm
        val t0 = System.nanoTime()
        repeat(5) { Rd5Parts.forCorridor(line, 10_000.0) }
        val newMs = (System.nanoTime() - t0) / 5e6
        repeat(3) { reference(line, 10_000.0) }
        val t1 = System.nanoTime()
        repeat(5) { reference(line, 10_000.0) }
        val oldMs = (System.nanoTime() - t1) / 5e6
        println("Rd5PartsCorridorTest: 12 500 points, old walk %.2f ms, now %.2f ms".format(oldMs, newMs))
        // a loose bound only (shared CI machines): the new walk is never slower than the old one by much
        assertTrue("now $newMs ms, old $oldMs ms", newMs < oldMs * 2 + 5)
    }
}
