package com.onpath.app.map

import com.onpath.app.data.Geo
import com.onpath.app.routing.GeoPoint
import com.onpath.app.routing.Turn
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The arrow at the next turn lies on the route: along the way one is on, round the corner, into the way one takes. */
class TurnArrowTest {
    private val corner = GeoPoint(51.0010, 7.0)
    /** 111 m north, then east. */
    private val line = listOf(GeoPoint(51.0, 7.0), corner, GeoPoint(51.0010, 7.0030))
    private fun turn(at: Double, round: Boolean = false) = Turn(1, corner, 0.0, 90.0, 90.0, at, round)

    @Test fun followsTheCornerAndPointsIntoTheWayTaken() {
        val a = TurnArrow.of(line, turn(Geo.distance(line[0], corner)))!!
        assertEquals(TurnArrow.ZOOMS.count(), a.pieces.size)
        for (p in a.pieces) {
            assertTrue(corner in p.line)
            assertEquals(90.0, p.bearing, 1.0)
        }
        // about the same size on the screen: half the metres one zoom level closer; every zoom has exactly one piece
        val z17 = a.pieces.single { it.minZoom == 17 }; val z16 = a.pieces.single { it.minZoom == 16 }
        assertEquals(Geo.length(z16.line) / 2, Geo.length(z17.line), 1.0)
        for (z in 0..22) assertEquals(1, a.pieces.count { z >= it.minZoom && z < it.maxZoom })
        endsBeforeTheWayBendsBack()
        neverLooksToTheOtherSideThanTheCard()
    }

    /** Meran: "slightly left", and 12 m on the way bends right; the head stood in that bend and looked right. */
    private fun endsBeforeTheWayBendsBack() {
        val at = GeoPoint(46.67, 11.15)
        val l = way(at, 0.0 to 60.0, -18.0 to 12.0, 35.0 to 60.0)
        val t = Turn(1, l[1], 0.0, 342.0, -18.0, Geo.distance(l[0], l[1]))
        val z17 = TurnArrow.of(l, t)!!.pieces.single { it.minZoom == 17 }
        assertEquals(342.0, z17.bearing, 1.0)
        assertEquals("ends where the way bends", 0.0, Geo.distance(z17.line.last(), l[2]), 0.5)
    }

    /** 400 wriggling ways (as the 400 routes it was counted on: 267 of 5272 turns at zoom 16 before, 0 now). */
    private fun neverLooksToTheOtherSideThanTheCard() {
        val rnd = java.util.Random(20261228L)
        var wrong = 0; var turns = 0
        repeat(400) {
            var dir = rnd.nextDouble() * 360
            val l = way(GeoPoint(46.67, 11.15), *Array(40) { dir += rnd.nextGaussian() * 45; dir to 3 + rnd.nextDouble() * 40 })
            val cum = Geo.cumulative(l)
            for (i in 1 until l.lastIndex) {
                val b = Geo.bearing(l[i - 1], l[i]); val out = Geo.bearing(l[i], l[i + 1])
                val t = Turn(i, l[i], b, out, Geo.angleDiff(b, out) + rnd.nextGaussian() * 15, cum[i])
                turns++
                val side = if (t.angle > 0) 1 else -1
                wrong += TurnArrow.of(l, t)!!.pieces.count { Geo.angleDiff(b, it.bearing) * side < -TurnArrow.SIDE_DEG - 0.01 }
            }
        }
        assertEquals("of $turns turns", 0, wrong)
    }

    /** A way from [start]: bearing to metres, piece by piece. */
    private fun way(start: GeoPoint, vararg legs: Pair<Double, Double>): List<GeoPoint> = legs.runningFold(start) { p, (deg, m) ->
        val r = Math.toRadians(deg)
        GeoPoint(p.lat + m * Math.cos(r) / 111_195.0, p.lon + m * Math.sin(r) / (111_195.0 * Math.cos(Math.toRadians(p.lat))))
    }

    @Test fun staysOnTheRouteAtItsEnds() {
        val short = listOf(line[0], corner, GeoPoint(51.0010, 7.0001))
        val a = TurnArrow.of(short, turn(Geo.distance(line[0], corner)))!!
        assertTrue(a.pieces.all { Geo.distance(it.line.last(), short.last()) < 0.5 || it.minZoom >= 17 })
        assertTrue(a.pieces.all { Geo.length(it.line) <= Geo.length(short) + 0.5 })
    }

    @Test fun turningRoundOnTheSameWayIsASign() {
        val a = TurnArrow.of(line, turn(111.0, round = true))!!
        assertTrue(a.turnRound && a.pieces.isEmpty())
        assertEquals(corner, a.at)
    }
}
