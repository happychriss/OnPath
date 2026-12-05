package com.onpath.app.ui

import com.onpath.app.cells.CellId
import com.onpath.app.cells.CellState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Chriss 2026-12-04 (S10, Linz / Wien, „das weiß man doch vorher“): 3 areas were there on the server, 1 was still built.
 * The window said nothing about the build and gave no time while the 3 loaded and were joined – both came only after.
 * Now the build notice stands from the first picture in every running step, the time only with the server's estimate.
 * Chriss 2026-12-05 (nachher2): its own title and one text, no step rows, no second number – the minutes the running estimate.
 */
class MapWaitBuildNoticeTest {
    private val mb = 1_048_576L
    private val all = (0 until 4).map { CellId(552 + it, 354) }
    private val sizes = { _: CellId -> 20 * mb }

    private fun states(ready: CellState, building: CellState) = all.mapIndexed { i, c -> c to (if (i < 3) ready else building) }.toMap()

    @Test fun theNoticeFromTheFirstPictureInEveryStep() {
        val w = MapWait()
        val first = w.update(all, states(CellState.Downloading(0, 20 * mb), CellState.Building("base", 0.1, 540)), emptyMap(), null, null, 0, known = sizes)!!
        assertEquals(MapLoadUi.Kind.LOADING, first.kind)
        assertEquals("This takes about 9 minutes once; after that they are there right away. OnPath is free and open source, so we create maps only when they are needed.", first.window.note)
        assertEquals("We are creating maps for a new area.", first.window.title)
        assertTrue("no step rows while built", first.window.steps.isEmpty())
        assertNull("no second number", first.window.line)
        assertNull("no count either", first.window.count)
        val join = w.update(all, states(CellState.Installing, CellState.Building("base", 0.3, 400)), emptyMap(), null, null, 20_000, known = sizes)!!
        assertEquals(MapLoadUi.Kind.FINISHING, join.kind)
        assertEquals("This takes about 7 minutes once; after that they are there right away. OnPath is free and open source, so we create maps only when they are needed.", join.window.note)
        assertEquals("the 3 joined count", 3, join.regionsDone)
    }

    @Test fun theTimeIncludesTheBuildOnlyWithTheServersEstimate() {
        val w = MapWait()
        val ui = w.update(all, states(CellState.Downloading(0, 20 * mb), CellState.Building("base", 0.1, 540)), emptyMap(), null, null, 0, known = sizes)!!
        val left = ui.secondsLeft; assertNotNull(left)
        assertTrue("at least the build: $left", left!! >= 540)

        val none = MapWait().update(all, states(CellState.Downloading(0, 20 * mb), CellState.Building("base", 0.1, null)), emptyMap(), null, null, 0, known = sizes)!!
        assertNull("no estimate from the server: no number", none.secondsLeft)
        assertEquals("never „about 0“ nor a gap", "This takes a few minutes once; after that they are there right away. OnPath is free and open source, so we create maps only when they are needed.", none.window.note)
        assertEquals("an estimate of 0 s is none", none.window.note, MapLoadUi.buildTextOf(0))
    }

    @Test fun twoInBuildAndUnderAMinute() {
        val st = all.mapIndexed { i, c -> c to (if (i < 2) CellState.Downloading(0, 20 * mb) else CellState.Queued(1, 20)) }.toMap()
        val ui = MapWait().update(all, st, emptyMap(), null, null, 0, known = sizes)!!
        assertEquals("This takes about 1 minute once; after that they are there right away. OnPath is free and open source, so we create maps only when they are needed.", ui.window.note)
    }

    @Test fun oneAreaKeepsItsSentenceAndNoNoticeWhenNothingIsBuilt() {
        val one = MapWait().update(all.take(1), mapOf(all[0] to CellState.Building("base", 0.1, 300)), emptyMap(), null, null, 0)!!
        assertEquals("This takes about 5 minutes once; after that they are there right away. OnPath is free and open source, so we create maps only when they are needed.", one.window.note)
        val ready = MapWait().update(all, all.associateWith { CellState.Downloading(0, 20 * mb) }, emptyMap(), null, null, 0, known = sizes)!!
        assertNull(ready.window.note)
        assertEquals("nothing built: the window word for word as before", "Map for your area", ready.window.title)
        assertEquals(listOf("prepared", "loading map", "add to the map"), ready.window.steps.map { it.label })
    }
}
