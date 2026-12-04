package com.onpath.app.cells

import org.junit.Assert.assertEquals
import org.junit.Test
import kotlin.random.Random

/**
 * [CellId.Finder] gives exactly what [CellId.at] gives (captain 2026-12-04: CellId.at took 1.8 s of the S10's join; the
 * oracle is [CellId.at] itself) – for points cell by cell as a store holds them, random ones, points on the edges and
 * just beside them, the date line, the poles' rows, NaN.
 */
class CellFinderTest {
    private fun same(points: List<Pair<Double, Double>>) {
        val f = CellId.Finder()
        for ((lat, lon) in points) assertEquals("$lat, $lon", CellId.at(lat, lon), f.at(lat, lon))
    }

    @Test fun pointsCellByCellAndAtRandom() {
        val r = Random(7)
        val clustered = (0 until 2000).flatMap { val lat = r.nextDouble(-84.0, 84.0); val lon = r.nextDouble(-180.0, 180.0)
            (0 until 50).map { lat + r.nextDouble(-0.3, 0.3) to lon + r.nextDouble(-0.4, 0.4) } }
        same(clustered)
        same((0 until 100_000).map { r.nextDouble(-90.0, 90.0) to r.nextDouble(-400.0, 400.0) })
    }

    @Test fun pointsOnTheEdgesAndJustBeside() {
        val n = CellId.N
        val pts = ArrayList<Pair<Double, Double>>()
        for (y in listOf(0, 1, 2, 300, 355, 356, n / 2, n - 3, n - 2, n - 1)) {
            val edge = CellId.latOf(y)
            for (x in listOf(0, 1, 548, n / 2, n - 1)) {
                val west = CellId.lonOf(x)
                for (lat in listOf(edge, Math.nextUp(edge), Math.nextDown(edge), edge - 1e-9, edge + 1e-9))
                    for (lon in listOf(west, Math.nextUp(west), Math.nextDown(west), west + 0.01, west - 0.01)) pts += lat to lon
            }
        }
        same(pts)
        same(pts.reversed())
        same(pts.shuffled(Random(3)))
    }

    @Test fun theOddPoints() = same(listOf(47.0 to 11.0, Double.NaN to 11.0, 47.0 to Double.NaN, 85.0511 to 0.0, 85.05 to 0.0,
        -85.0511 to 0.0, -85.05 to 0.0, 47.0 to 180.0, 47.0 to -180.0, 47.0 to 179.99999, 47.0 to 540.0, 90.0 to 0.0, 47.0 to 11.0))

    /** Captain 2026-12-04: a remembered cell with x = 0, then lon = NaN – floor(NaN) is 0, the oracle says null. */
    @Test fun nanLonAfterACellWithXZero() {
        val west = CellId.lonOf(0) + 0.01
        same(listOf(47.0 to west, 47.0 to Double.NaN, 47.0 to west, 47.0 to Double.POSITIVE_INFINITY, 47.0 to west))
    }
}
