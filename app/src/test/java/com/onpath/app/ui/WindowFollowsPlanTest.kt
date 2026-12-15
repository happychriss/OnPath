package com.onpath.app.ui

import com.onpath.app.cells.CellId
import com.onpath.app.cells.CellState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Chriss 2026-11-29 20:13 on the Pixel 8: a trip's day was opened and started at 21:05, its tour ended and the plan cleared at
 * 21:12:34 – and „Karten entlang der Route“, 11 of 22, „noch etwa 22 Minuten“ stood over the empty plan.
 */
class WindowFollowsPlanTest {
    private val mb = 1_048_576L
    private val c = (0 until 6).map { CellId(540 + it, 360) }
    private val route: (CellId) -> Boolean = { it != c[0] }

    @Test fun routeAreasGoWithTheirRouteAPointsAreaStays() {
        assertEquals("plan cleared / tour started: only the searched place's area is still waited for", setOf(c[0]), RouteWaitRule.left(c.toSet(), route, emptySet()))
        assertEquals("another route: what it needs stays", setOf(c[0], c[2], c[3]), RouteWaitRule.left(c.toSet(), route, setOf(c[2], c[3], CellId(1, 1))))
        assertEquals(emptySet<CellId>(), RouteWaitRule.left(emptySet(), route, c.toSet()))
    }

    @Test fun theWindowAsksAtEveryPlace() {
        val flow = File("src/main/java/com/onpath/app/ui/MapDataFlow.kt").readText()
        fun body(f: String) = flow.substringAfter(f).substringBefore("\n    }\n")
        assertTrue("a tour started", body("fun mapLoadUi(").substringBefore("val sizes").contains("leaveRoute(emptySet())"))
        assertTrue("the plan cleared", body("fun corridorFollowsPlan(").contains("leaveRoute("))
        assertTrue("another route", body("fun routeComputed(").substringBefore("/**").contains("leaveRoute("))
    }

    /** Chriss' A (20:15): the rest of a trip goes on after its day's tour; another route planned or opened stops it. */
    @Test fun anotherRouteStopsTheTripTheEndOfItsDayDoesNot() {
        val vm = File("src/main/java/com/onpath/app/ui/plan/AppMapDataPort.kt").readText()
        assertTrue(vm.contains("{ vm.multiDay.otherRoute(); vm.mapData.routeComputed(line, corridor, dest, activity) }"))
        val flow = File("src/main/java/com/onpath/app/ui/MapDataFlow.kt").readText()
        assertTrue("a cleared plan keeps the trip's areas", !flow.substringAfter("fun corridorFollowsPlan(").substringBefore("\n    }\n").contains("tourCells"))
    }

    @Test fun noTimeWhileSizesOrAreasAreUnknown() {
        val w = MapWait()
        val states = { i: Int -> c.mapIndexed { k, x -> x to when { k < i -> CellState.Ready("v"); k == i -> CellState.Downloading(2 * mb, 10 * mb); else -> CellState.Downloading(0, 0) } }.toMap() }
        for (t in 0..40) assertNull("sizes unknown, second $t", w.update(c, states(t / 10), emptyMap(), null, null, t * 1000L)!!.secondsLeft)
        // a number said while all was known goes when an area turns out to be unprepared (21:13: „noch etwa 22 Minuten“)
        val v = MapWait()
        for (t in 0..8) v.update(c, c.associateWith { CellState.Downloading(t * mb, 10 * mb) }, emptyMap(), null, null, t * 1000L, known = { 10 * mb })
        val known = v.update(c, c.associateWith { CellState.Downloading(9 * mb, 10 * mb) }, emptyMap(), null, null, 9_000L, known = { 10 * mb })!!
        assertTrue("all known: a time", known.secondsLeft != null)
        val un = v.update(c, c.associateWith<CellId, CellState> { CellState.Installing } + (c[5] to CellState.Requested), emptyMap(), null, null, 10_000L, known = { 10 * mb })!!
        assertNull(un.secondsLeft)
    }
}
