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
