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
 * Chriss 2026-12-05 (nachher2): its own title and one text, no step rows, no second number. Chriss 2026-12-06 (Fassung C):
 * the text never carries the minutes – they stand only at the bar's right end ([MapLoadUi.barLabel], „9 min“).
 */
class MapWaitBuildNoticeTest {
    private val mb = 1_048_576L
    private val all = (0 until 4).map { CellId(552 + it, 354) }
    private val sizes = { _: CellId -> 20 * mb }
    private val FEW = "OnPath is free and open source, so we build maps when they are needed. This takes a few minutes, once. After that they load right away, for everyone, including you next time."

    private fun states(ready: CellState, building: CellState) = all.mapIndexed { i, c -> c to (if (i < 3) ready else building) }.toMap()

    @Test fun theNoticeFromTheFirstPictureInEveryStep() {
        val w = MapWait()
        val first = w.update(all, states(CellState.Downloading(0, 20 * mb), CellState.Building("base", 0.1, 540)), emptyMap(), null, null, 0, known = sizes)!!
        assertEquals(MapLoadUi.Kind.LOADING, first.kind)
        assertEquals("one text, no number in it", FEW, first.window.note)
        assertEquals("the time left at the bar's right end", com.onpath.app.domain.TimeLeft.barLabel(first.secondsLeft!!), first.window.barLabel)
        assertEquals("Detailed maps for this area", first.window.title)
        assertTrue("no step rows while built", first.window.steps.isEmpty())
        assertNull("no second number", first.window.line)
        assertEquals("how much it is, not the areas", first.amount!!.text, first.window.count)
        val join = w.update(all, states(CellState.Installing, CellState.Building("base", 0.3, 400)), emptyMap(), null, null, 20_000, known = sizes)!!
        assertEquals(MapLoadUi.Kind.FINISHING, join.kind)
        assertEquals("the same text while the time falls", FEW, join.window.note)
        assertNotNull("the time at the bar while joining", join.window.barLabel)
        assertEquals("the 3 joined count", 3, join.regionsDone)
    }

    @Test fun theTimeIncludesTheBuildOnlyWithTheServersEstimate() {
        val w = MapWait()
        val ui = w.update(all, states(CellState.Downloading(0, 20 * mb), CellState.Building("base", 0.1, 540)), emptyMap(), null, null, 0, known = sizes)!!
        val left = ui.secondsLeft; assertNotNull(left)
        assertTrue("at least the build: $left", left!! >= 540)

        val none = MapWait().update(all, states(CellState.Downloading(0, 20 * mb), CellState.Building("base", 0.1, null)), emptyMap(), null, null, 0, known = sizes)!!
        assertNull("no estimate from the server: no number", none.secondsLeft)
        assertEquals("the same text without an estimate", FEW, none.window.note)
        assertNull("no estimate: no label at the bar", none.window.barLabel)
        val zero = MapWait().update(all, states(CellState.Downloading(0, 20 * mb), CellState.Building("base", 0.1, 0)), emptyMap(), null, null, 0, known = sizes)!!
        assertEquals(FEW, zero.window.note)
        assertTrue("an estimate of 0 s never reads „0 min“: ${zero.window.barLabel}", zero.window.barLabel != "0 min")
    }

    @Test fun twoInBuildAndUnderAMinute() {
        val st = all.mapIndexed { i, c -> c to (if (i < 2) CellState.Downloading(0, 20 * mb) else CellState.Queued(1, 20)) }.toMap()
        val ui = MapWait().update(all, st, emptyMap(), null, null, 0, known = sizes)!!
        assertEquals(FEW, ui.window.note)
        assertNotNull("the time at the bar: ${ui.window.barLabel}", ui.window.barLabel)
        assertTrue("whole minutes: ${ui.window.barLabel}", ui.window.barLabel!!.matches(Regex("[1-9]\\d* min")))
    }

    @Test fun oneAreaKeepsItsSentenceAndNoNoticeWhenNothingIsBuilt() {
        val one = MapWait().update(all.take(1), mapOf(all[0] to CellState.Building("base", 0.1, 300)), emptyMap(), null, null, 0)!!
        assertEquals(FEW, one.window.note)
        assertNotNull("the time at the bar", one.window.barLabel)
        val ready = MapWait().update(all, all.associateWith { CellState.Downloading(0, 20 * mb) }, emptyMap(), null, null, 0, known = sizes)!!
        assertNull(ready.window.note)
        assertEquals("nothing built: the window word for word as before", "Map for your area", ready.window.title)
        assertEquals(listOf("prepared", "loading map", "add to the map"), ready.window.steps.map { it.label })
    }
}
