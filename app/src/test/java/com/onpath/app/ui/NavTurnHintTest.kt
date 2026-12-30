package com.onpath.app.ui

import com.onpath.app.routing.GeoPoint
import com.onpath.app.routing.TurnDetector
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import kotlin.math.cos

class NavTurnHintTest {
    private fun p(x: Double, y: Double) = GeoPoint(46.5 + y / 111_195.0, 11.35 + x / (111_195.0 * cos(Math.toRadians(46.5))))
    // north 300 m, then east 300 m: one right turn at 300 m
    private val line = (0..60).map { p(0.0, it * 5.0) } + (1..60).map { p(it * 5.0, 300.0) }
    private val turns = TurnDetector.turns(line)
    private val total = 600.0

    @Test fun showsNextTurnAheadOnRoute() {
        val (t, d) = nextTurnHint(turns, total, remainingM = 500.0, offM = 5.0, offRouteAlert = false)!!
        assertEquals(turns[0], t)
        assertEquals(200.0, d, 8.0)
        // an offset in the street (field 2026-12-30): left, 30 m on right. Until the corner the card names both, then the right.
        fun jog(gapM: Double, leftM: Double, bike: Boolean, mps: Double?): String {
            val at = 400.0 - leftM
            fun turn(i: Int, a: Double, m: Double) = com.onpath.app.routing.Turn(i, p(0.0, m), 0.0, 0.0, a, m)
            val two = listOf(turn(4, -92.0, 400.0), turn(5, 91.0, 400.0 + gapM))
            val (n, inM) = nextTurnHint(two, 600.0, remainingM = 600.0 - at, offM = 5.0, offRouteAlert = false)!!
            val h = turnHint(n.kind to inM, null)!!
            return h.copy(then = turnThen(two, at, h, null, ThenWithin(bike).apply { note(mps, 1) }.at(at + inM))).label
        }
        for (m in listOf(300.0, 20.0, 3.0)) assertEquals("Left, then right", jog(30.0, m, bike = false, mps = 1.3))
        assertEquals("Right", jog(30.0, -1.0, bike = false, mps = 1.3))
        assertEquals("on foot 60 m on: its own", "Left", jog(60.0, 20.0, bike = false, mps = 1.3))
        assertEquals("on the bike named with it", "Left, then right", jog(60.0, 20.0, bike = true, mps = 5.0))
        // once named it stays, also when the speed drops
        val w = ThenWithin(bike = false).apply { note(2.0, 1) }
        assertEquals(60.0, w.at(400.0), 0.1); w.note(0.5, 20_000); assertEquals(60.0, w.at(400.0), 0.1); assertEquals(50.0, w.at(460.0), 0.1)
    }

    @Test fun hiddenWhenOffRouteFarOrPassed() {
        assertNull(nextTurnHint(turns, total, 500.0, offM = 80.0, offRouteAlert = false))
        assertNull(nextTurnHint(turns, total, 500.0, offM = 5.0, offRouteAlert = true))
        assertNull(nextTurnHint(turns, total, remainingM = null, offM = null, offRouteAlert = false))
        assertNull(nextTurnHint(turns, total, remainingM = 250.0, offM = 2.0, offRouteAlert = false)) // passed
        assertNull(nextTurnHint(emptyList(), total, 500.0, 2.0, false))
    }

    @Test fun distanceWording() {
        assertEquals("Now", turnDistance(8.0))
        assertEquals("40 m", turnDistance(43.0))
        assertEquals("100 m", turnDistance(99.0))
        assertEquals("120 m", turnDistance(121.0))
        assertEquals("200 m", turnDistance(196.0))
        assertEquals("250 m", turnDistance(240.0))
        assertEquals("500 m", turnDistance(480.0))
    }

    // roundabout from the router before the drawn turn: the roundabout sign wins
    @Test fun roundaboutBeforeTheTurnWins() {
        val h = turnHint(com.onpath.app.routing.TurnKind.RIGHT to 200.0, 2 to 180.0)!!
        assertEquals(2, h.roundabout); assertEquals(180.0, h.distanceM, 0.1)
        assertEquals("Roundabout · exit 2", h.label)
    }
    @Test fun roundaboutAtTheTurnItselfWins() = assertEquals(0, turnHint(com.onpath.app.routing.TurnKind.LEFT to 100.0, 0 to 130.0)!!.roundabout)
    @Test fun turnFarBeforeTheRoundaboutStaysTheTurn() {
        val h = turnHint(com.onpath.app.routing.TurnKind.LEFT to 100.0, 2 to 400.0)!!
        assertNull(h.roundabout); assertEquals("Left", h.label)
        assertNull(turnThen(emptyList(), 0.0, h, 400.0, 100.0))
        assertEquals("Left, then roundabout", h.copy(then = turnThen(emptyList(), 0.0, h, 180.0, 100.0)).label)
    }
    @Test fun roundaboutAlone() = assertEquals(1, turnHint(null, 1 to 90.0)!!.roundabout)
    @Test fun nothing() = assertNull(turnHint(null, null))
}
