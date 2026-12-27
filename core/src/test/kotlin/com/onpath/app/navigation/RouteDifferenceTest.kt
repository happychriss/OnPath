package com.onpath.app.navigation

import com.onpath.app.data.Geo
import com.onpath.app.routing.GeoPoint
import com.onpath.app.navigation.Trace.line
import com.onpath.app.navigation.Trace.pt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** What the map shows while „Neue Route nehmen?“ is open, and when there is nothing to ask (Chriss 2026-12-27). */
class RouteDifferenceTest {
    private val old = line(0.0 to 0.0, 10_000.0 to 0.0)
    private fun lengths(p: List<List<GeoPoint>>) = p.map { Geo.length(it) }
    private fun List<GeoPoint>.holds(p: GeoPoint) = p.lat in this[0].lat..this[1].lat && p.lon in this[0].lon..this[1].lon

    @Test fun everyScatteredPieceIsShownAKinkIsNotAndTheSharedWayStaysOut() {
        val new = line(0.0 to 0.0, 2000.0 to 0.0, 2000.0 to 300.0, 2500.0 to 300.0, 2500.0 to 0.0, // piece one
            4000.0 to 0.0, 4020.0 to 40.0, 4040.0 to 0.0, // a kink
            7000.0 to 0.0, 7000.0 to -200.0, 7400.0 to -200.0, 7400.0 to 0.0, 10_000.0 to 0.0) // piece two
        val d = RouteDifference.of(old, 0.0, new)
        assertEquals(2, d.fresh.size)
        assertEquals(1100.0, lengths(d.fresh)[0], 80.0); assertEquals(800.0, lengths(d.fresh)[1], 80.0)
        assertEquals("the old way beside both", 2, d.old.size)
        val v = d.view(here = null)
        assertTrue(v.holds(pt(2000.0, 300.0)) && v.holds(pt(7400.0, -200.0)))
        assertEquals("one zoom step around: twice the 5.4 km", 10_800.0, Geo.distance(GeoPoint(v[0].lat, v[0].lon), GeoPoint(v[0].lat, v[1].lon)), 400.0)
    }

    @Test fun thePositionIsInTheViewOnlyWhenThatHardlyWidensIt() {
        val new = line(0.0 to 0.0, 9000.0 to 0.0, 9000.0 to 300.0, 9500.0 to 300.0, 9500.0 to 0.0, 10_000.0 to 0.0)
        val d = RouteDifference.of(old, 0.0, new)
        assertFalse("9 km before a short piece", d.view(pt(0.0, 0.0)).holds(pt(0.0, 0.0)))
        assertTrue("just before it", d.view(pt(8850.0, 0.0)).holds(pt(8850.0, 0.0)))
    }

    @Test fun offTheRouteOnlyTheWayBackAndWhatItReplacesCountsNotWhatIsBehind() {
        val new = line(3000.0 to 200.0, 3500.0 to 200.0, 3500.0 to 0.0, 10_000.0 to 0.0)
        val d = RouteDifference.of(old, 2900.0, new)
        assertEquals(1, d.fresh.size); assertEquals(1, d.old.size)
        assertEquals(700.0, lengths(d.fresh)[0], 60.0); assertEquals(600.0, lengths(d.old)[0], 60.0)
    }

    @Test fun sameWayOnlyInTheSameOrderAndWithEveryLoop() {
        val loop = line(0.0 to 0.0, 1000.0 to 0.0, 1000.0 to 1000.0, 0.0 to 1000.0, 0.0 to 0.0)
        assertTrue(RouteDifference.same(old, line(10.0 to 8.0, 5000.0 to 10.0, 10_000.0 to 0.0)))
        assertTrue(RouteDifference.same(loop, loop.map { it.copy() }))
        assertTrue("out and back", line(0.0 to 0.0, 800.0 to 0.0, 0.0 to 0.0).let { RouteDifference.same(it, it) })
        assertFalse("the round trip the other way round", RouteDifference.same(loop, loop.reversed()))
        assertFalse("a loop left out", RouteDifference.same(
            line(0.0 to 0.0, 5000.0 to 0.0, 5000.0 to 400.0, 5300.0 to 400.0, 5300.0 to 0.0, 5000.0 to 0.0, 10_000.0 to 0.0), old))
        assertFalse(RouteDifference.same(old, line(0.0 to 0.0, 9500.0 to 0.0, 9500.0 to 60.0, 9700.0 to 60.0, 9700.0 to 0.0, 10_000.0 to 0.0)))
        assertTrue("both ways the same: nothing to show", RouteDifference.of(loop, 0.0, loop).none && RouteDifference.of(loop, 0.0, loop).view(null).isEmpty())
    }
}
