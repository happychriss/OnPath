package com.onpath.app.map

import com.onpath.app.routing.GeoPoint
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.pow
import kotlin.math.sin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The hidden line a path's name stands on. The planner checks the same cases (web/app/test/namelines-check.mjs). */
class NameLinesTest {
    private val lat = 46.7
    private val k = 111_320.0 * cos(Math.toRadians(lat))
    private fun dp(z: Double) = 78_271.517 * cos(Math.toRadians(lat)) / 2.0.pow(z)
    private fun at(east: Double, north: Double) = GeoPoint(lat + north / 110_540.0, 11.2 + east / k)
    private fun xy(p: GeoPoint) = (p.lon - 11.2) * k to (p.lat - lat) * 110_540.0

    @Test fun aStraightPathGetsItsNameAboveWhicheverWayItIsDrawn() {
        for (z in listOf(13.0, 14.3, 17.0)) for (line in listOf(listOf(at(0.0, 0.0), at(900.0, 0.0)), listOf(at(900.0, 0.0), at(0.0, 0.0)))) {
            val up = NameLines.lifted(line, z).single().map(::xy)
            up.forEach { assertEquals(NameLines.liftDp(z) * dp(z), it.second, 0.2) }
        }
    }

    @Test fun aWindingPathGivesACalmLineThatStaysAboveIt() {
        val z = 13.0
        val path = (0..120).map { at(it * 10.0, 25 * sin(it * 0.7)) } // bends of 25 m every 90 m: 4 dp on the screen
        val up = NameLines.lifted(path, z).single().map(::xy)
        val turns = up.windowed(3).map { (a, b, c) -> abs((b.second - a.second) / (b.first - a.first) - (c.second - b.second) / (c.first - b.first)) }
        assertTrue("calm: ${turns.max()}", turns.max() < 0.2)
        up.forEach { u -> assertTrue("free of the path at $u", path.map(::xy).minOf { hypot(it.first - u.first, it.second - u.second) } > 6 * dp(z)) }
    }

    @Test fun aHairpinIsCutSoTheNameIsAboveBothLegs() {
        val parts = NameLines.lifted(listOf(at(0.0, 0.0), at(800.0, 100.0), at(0.0, 400.0)), 14.0)
        assertEquals(2, parts.size)
        val first = parts[0].map(::xy); val mid = first[first.size / 2]
        assertTrue("above the lower leg", mid.second > mid.first / 8 + 5 * dp(14.0))
    }

    @Test fun oddLines() {
        assertEquals(emptyList<List<GeoPoint>>(), NameLines.lifted(listOf(at(0.0, 0.0)), 13.0))
        assertEquals(emptyList<List<GeoPoint>>(), NameLines.lifted(listOf(at(0.0, 0.0), at(0.0, 0.0)), 13.0))
        val north = NameLines.lifted(listOf(at(0.0, 0.0), at(0.0, 900.0)), 13.0).single().map(::xy)
        assertTrue("a path straight north: beside it", north.all { abs(it.first) > 9 * dp(13.0) })
    }
}
