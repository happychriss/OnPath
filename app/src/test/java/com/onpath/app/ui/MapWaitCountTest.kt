package com.onpath.app.ui

import com.onpath.app.cells.CellId
import com.onpath.app.cells.CellState
import com.onpath.app.domain.LoadStep
import com.onpath.app.domain.WaitStepState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Chriss 2026-11-29 on the Pixel 8, München → Hilden: 45 map areas in 8 minutes, the window said „wird vorbereitet …
 * dauert etwas länger“ all the time („als hätte sich das Handy aufgehängt“). Option 2: „28 von 45 Kartenbereichen“ and MB.
 */
class MapWaitCountTest {
    private val mb = 1_048_576L
    private val all = (0 until 45).map { CellId(530 + it % 9, 340 + it / 9) }

    /** The field run: [done] areas are in, one loads, some wait on the server, the last [unasked] were not even asked for yet. */
    private fun states(done: Int, unasked: Int, loading: CellState = CellState.Downloading(4 * mb, 10 * mb)) = all.mapIndexed { i, c ->
        c to when {
            i < done -> CellState.Ready("v")
            i == done -> loading
            i < all.size - unasked -> CellState.Downloading(0, 0)
            else -> CellState.Requested
        }
    }.toMap()

    @Test fun theStepShownIsTheOneRunningWhileAreasAreStillUnprepared() {
        val w = MapWait()
        for (t in 0..300) {
            val ui = w.update(all, states(t / 20, 16), emptyMap(), null, null, t * 1000L)!!
            assertEquals("second $t", MapLoadUi.Kind.LOADING, ui.kind)
        }
    }

    @Test fun aBatchBeingJoinedShowsTheJoinAndDoesNotTickTheLoading() {
        val w = MapWait()
        w.update(all, states(9, 0), emptyMap(), null, null, 0)
        val ui = w.update(all, states(18, 0, CellState.Installing), emptyMap(), null, null, 1_000)!!
        assertEquals(MapLoadUi.Kind.FINISHING, ui.kind)
        assertEquals("more areas still load: that row has no tick", WaitStepState.LATER, ui.steps[1].state)
        assertEquals(WaitStepState.DONE, ui.steps[0].state)
        val next = w.update(all, states(19, 0), emptyMap(), null, null, 30_000)!!
        assertEquals(MapLoadUi.Kind.LOADING, next.kind)
    }

    /** No number the app does not know: areas the server has not spoken about, and no server estimate. */
    @Test fun noTimeWhileAreasAreUnknownAndNoLateLineBesideTheCount() {
        val w = MapWait()
        for (t in 0..600) {
            val ui = w.update(all, states(t / 40, 16), emptyMap(), null, null, t * 1000L)!!
            assertNull("second $t: ${ui.line}", ui.line)
        }
    }

    @Test fun oneAreaWithoutAServerEstimatePromisesNoThreeMinutes() {
        val ui = MapWait().update(all.take(1), mapOf(all[0] to CellState.Requested), emptyMap(), null, null, 0)!!
        assertNull(ui.secondsLeft)
    }

    private fun ui(regions: Int = 45, done: Int = 28, bytes: Long? = 470 * mb, got: Long? = 290 * mb, kind: MapLoadUi.Kind = MapLoadUi.Kind.LOADING) =
        MapLoadUi(kind, 62, null, regions = regions, bytes = bytes, regionsDone = done, gotBytes = got, here = false)

    @Test fun theCountAndTheMegabytes() {
        assertEquals("28 of 45 map areas · 290 of 470 MB", ui().window.count)
        assertEquals("a size is not known: no MB, never a guess", "28 of 45 map areas", ui(got = null).window.count)
        assertEquals("one area: only its MB", "12 of 28 MB", ui(1, 0, 28 * mb, 12 * mb).window.count)
        assertNull("failed: nothing is counted", ui(kind = MapLoadUi.Kind.FAILED).window.count)
        assertEquals("offline: what is there stays readable", "28 of 45 map areas · 290 of 470 MB", ui(kind = MapLoadUi.Kind.OFFLINE).window.count)
    }

    @Test fun theMegabytesOnlyWhenTheServerNamedEverySize() {
        val w = MapWait()
        val some = { c: CellId -> if (c == all.last()) null else 10 * mb }
        val open = w.update(all, states(9, 16), emptyMap(), null, null, 0, known = some)!!
        assertNull(open.gotBytes)
        assertEquals("9 of 45 map areas", open.count)
        val told = w.update(all, states(9, 16), emptyMap(), null, null, 1_000, known = { 10 * mb })!!
        assertEquals("9 of 45 map areas · 94 of 450 MB", told.count)
    }

    @Test fun theTitleSaysTheRouteOnlyForItsMaps() {
        assertEquals("Maps along the route", ui().copy(route = true).title)
        assertEquals("Map for this place", ui().title)
        assertEquals("one area is no route", "Map for this place", ui(1, 0).copy(route = true).title)
        assertTrue(ui(kind = MapLoadUi.Kind.FAILED).copy(route = true).title.contains("could not"))
    }

    /** Bonn 13:11 on 2026-11-29: 9 s download, a 2.9 MB package behind it, 13.1 s join – the number never ran out before the end. */
    @Test fun theTimeCountsThePackageAndTheJoin() {
        MapWait.joinBytesPerS = 20.0 * mb
        val w = MapWait()
        val c = all[0]
        var ended = -1
        val left = HashMap<Int, Int?>()
        for (t in 0..40) {
            val s = when { t < 9 -> CellState.Downloading(t * 2 * mb, 18 * mb); t < 28 -> CellState.Installing; else -> CellState.Ready("v") }
            val u = w.update(listOf(c), mapOf(c to s), mapOf(all[1] to 360 * mb), null, null, t * 1000L, besideLeft = if (t < 18) 3 * mb else 0L)
            if (u == null || u.percent == 100) { ended = t; break }
            assertFalse("second $t: said it takes longer", u.late)
            left[t] = u.secondsLeft
        }
        assertEquals(28, ended)
        for ((t, l) in left) if (l != null) assertTrue("second $t said $l s, it took ${ended - t}", l >= ended - t)
    }
}
