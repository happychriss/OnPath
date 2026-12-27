package com.onpath.app.domain

import com.onpath.app.domain.PointDrag.Press.Event
import com.onpath.app.navigation.TourSplit
import com.onpath.app.routing.GeoPoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Moving a plan point on the map (F-PLAN-04): which press moves it, which still opens the menu, which points may move. */
class PointDragTest {
    private val a = GeoPoint(46.600, 11.100)
    private val b = GeoPoint(46.620, 11.120)
    private val c = GeoPoint(46.640, 11.150)

    private fun held(point: Int = 1) = PointDrag.Press().apply { down(point); armed() }

    @Test fun heldAndSlidFarEnoughThePointMovesAndIsPutDownOnce() {
        val p = held()
        assertTrue("from the vibration on the map gets nothing of this press", p.owns)
        assertEquals(Event.NONE, p.move(15.9f))
        assertEquals(Event.LIFT, p.move(16f))
        assertEquals(1, p.point)
        assertEquals("once lifted it follows the finger, also back to where it was", Event.MOVE, p.move(3f))
        assertEquals(Event.DROP, p.up())
        assertEquals("the press is over", Event.NONE, p.up())
        assertFalse(p.owns)
    }

    @Test fun heldAndLetGoItOpensTheMenuAlsoAfterASmallSlip() {
        assertEquals(Event.MENU, held().up())
        val p = held(); p.move(12f)
        assertEquals(Event.MENU, p.up())
    }

    @Test fun aSlideBeforeTheVibrationMovesTheMap() {
        val p = PointDrag.Press()
        p.down(1)
        assertFalse(p.owns)
        assertEquals(Event.NONE, p.move(80f))
        p.armed() // the ring's late frame after the finger left: too late for this press
        assertFalse(p.owns)
        assertEquals(Event.NONE, p.up())
    }

    /** Slow frames: the map's long press comes before the ring is full. Whoever is first gives the press to the point, once. */
    @Test fun ringAndLongPressTakeThePointOnlyOnce() {
        val p = PointDrag.Press().apply { down(3) }
        assertTrue("the first one: it vibrates", p.armed())
        assertTrue(p.owns)
        assertFalse("the other one changes nothing", p.armed())
        assertEquals(Event.LIFT, p.move(20f))
        assertFalse(p.armed())
        assertEquals(Event.DROP, p.up())
        assertFalse("no point under the finger: the press stays the map's", PointDrag.Press().apply { down(-1) }.armed())
    }

    @Test fun aPressBesideThePointsIsNotOurs() {
        val p = held(point = -1)
        assertFalse(p.owns)
        assertEquals(Event.NONE, p.move(80f)); assertEquals(Event.NONE, p.up())
    }

    /** A second finger, a call coming in: the point goes back, nothing opens, and the rest of the press stays quiet. */
    @Test fun aSecondFingerPutsThePointBack() {
        val p = held(); p.move(40f)
        assertEquals(Event.BACK, p.cancel())
        assertTrue("until the fingers are off the map hears nothing", p.owns)
        assertEquals(Event.NONE, p.move(90f)); assertEquals(Event.NONE, p.up())
        p.down(0); p.armed()
        assertEquals("the next press starts afresh", Event.LIFT, p.move(20f))
        assertEquals(0, p.point)
    }

    @Test fun onATourOnlyPointsAheadMove() {
        val plan = listOf(a, b, c)
        assertTrue("no tour: every point", plan.indices.all { PointDrag.liftable(plan, it, emptySet()) })
        // walked from point 1 past point 2
        val tour = TourSplit.Tour(track = listOf(listOf(a, GeoPoint(46.610, 11.110), b)), position = b, reached = true, bike = false)
        val passed = TourSplit.passed(plan, tour)
        assertEquals(listOf(false, false, true), plan.indices.map { PointDrag.liftable(plan, it, passed) })
        assertFalse(PointDrag.liftable(plan, -1, emptySet())); assertFalse(PointDrag.liftable(plan, 3, emptySet()))
    }

    /** Start and end of a round trip move together: once the start is passed neither does, the points between still do. */
    @Test fun onARoundTripTourTheEndStaysWithThePassedStart() {
        val loop = listOf(a, b, c, a)
        assertTrue(PointDrag.liftable(loop, 3, emptySet()))
        assertEquals(listOf(false, true, true, false), loop.indices.map { PointDrag.liftable(loop, it, setOf(0)) })
    }

    @Test fun theMovedPointIsJoinedToItsNeighbours() {
        assertEquals(listOf(0, 2), PointDrag.neighbours(listOf(a, b, c), 1))
        assertEquals(listOf(1), PointDrag.neighbours(listOf(a, b, c), 0))
        assertEquals("a round trip's start: the first and the last leg", listOf(1, 2), PointDrag.neighbours(listOf(a, b, c, a), 3))
        assertEquals(emptyList<Int>(), PointDrag.neighbours(listOf(a), 0))
    }
}
