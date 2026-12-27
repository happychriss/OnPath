package com.onpath.app.ui

import com.onpath.app.cells.CellId
import com.onpath.app.cells.CellState
import com.onpath.app.ui.progress.OneWait
import com.onpath.app.ui.progress.WaitWindowUi
import com.onpath.app.ui.tour.StartBoxLoad
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * One bar over building, loading and joining that never falls (Chriss 2026-12-27: „fortschrittsbalken bei neuer karte … zeigt
 * keinen fortschritt sondern springt, hängt“): what the window draws, second by second.
 */
class MapWaitOneBarTest {
    private val mb = 1_048_576L
    private val a = CellId(543, 361)

    /** What is drawn of the bar, 0..1. */
    private fun drawn(w: WaitWindowUi): Float = if (w.pieces == 0) w.percent / 100f else w.filledPieces / w.shownPieces

    private fun assertOneBar(what: String, seen: List<Float>, stand: Int = 20) {
        seen.zipWithNext().forEachIndexed { i, (x, y) -> assertTrue("$what: falls at ${i + 1} s, $x → $y", y >= x) }
        assertTrue("$what: stands longer than $stand s: $seen", seen.windowed(stand).all { it.first() < it.last() })
    }

    /** 100 s built, 20 s loaded, 20 s joined in without a report. */
    private fun newMap(t: Int): CellState = when {
        t < 2 -> CellState.Requested
        t < 100 -> CellState.Queued(1, 100 - t)
        t < 120 -> CellState.Downloading((t - 100) * mb, 20 * mb)
        else -> CellState.Installing
    }

    /** A map the server has ready: 40 s loaded, 15 s joined in. */
    private fun readyMap(t: Int): CellState = when {
        t < 2 -> CellState.Requested
        t < 42 -> CellState.Downloading((t - 2) * mb, 40 * mb)
        else -> CellState.Installing
    }

    private fun run(seconds: Int, state: (Int) -> CellState): List<MapLoadUi> {
        val w = MapWait()
        val other = CellId(544, 361)
        return (0 until seconds).map { t -> w.update(listOf(a), mapOf(a to state(t)), mapOf(other to 300 * mb), null, null, t * 1000L)!! }
    }

    @Test fun aNewMapIsOneBarThatNeverFalls() {
        val uis = run(140, ::newMap)
        val seen = uis.map { drawn(it.window) }
        assertOneBar("a new map", seen)
        assertTrue("no calm bar in between", uis.all { it.window.runningPiece == null })
        assertTrue("starts near empty: ${seen.first()}", seen.first() <= 0.05f)
        assertTrue("half built, about a third: ${seen[50]}", seen[50] in 0.25f..0.6f)
        assertTrue("never full before the end", seen.last() < 1f)
    }

    /** Ready on the server: nothing was built, so the bar does not jump over a building part. */
    @Test fun aReadyMapStartsEmptyAndFollowsItsBytes() {
        val seen = run(57, ::readyMap).map { drawn(it.window) }
        assertOneBar("a ready map", seen)
        assertTrue("no jump at the start: ${seen.take(5)}", seen[3] <= 0.1f)
        assertTrue("no jump anywhere: $seen", seen.zipWithNext().all { (x, y) -> y - x <= 0.06f })
        assertTrue("half the bytes, not more than half the bar: ${seen[22]}", seen[22] in 0.3f..0.5f)
    }

    /** The megabytes stay the line's, from the one sum. */
    @Test fun theLineStillSaysTheMegabytes() {
        val ui = run(23, ::readyMap).last()
        assertEquals("20 of 40 MB", ui.window.count)
    }

    @Test fun theFlowAndTheStartBoxDrawTheSameBar() {
        val uis = run(140, ::newMap)
        val flow = OneWait()
        val seen = uis.mapIndexedNotNull { t, ui -> flow.next(OneWait.In(map = ui.copy(asked = true), day = 1), t * 1000L).window }.map(::drawn)
        assertOneBar("the flow", seen, stand = 30)
        assertTrue("the maps are the first of two pieces", seen.last() in 0.4f..0.5f)
        val box = uis.map { StartBoxLoad.of(it)!! }
        assertOneBar("the box before the start", box.map { it.percent / 100f })
    }

    /** The bar's bytes are the line's: of the one sum of all that loads ([LoadSum]), not only of the area waited for. */
    @Test fun theBarFollowsTheOneSum() {
        val w = MapWait()
        fun at(t: Int, got: Long) = w.update(listOf(a), mapOf(a to CellState.Downloading(got.coerceAtMost(10) * mb, 10 * mb)), emptyMap(), null, null, t * 1000L,
            whole = LoadAmount(100 * mb, got * mb))!!
        val seen = (0..40).map { t -> at(t, t.toLong()) }
        assertOneBar("the whole load", seen.map { drawn(it.window) })
        assertEquals("40 of 100 MB", seen.last().window.count)
        assertTrue("its own area is long here, the bar says the whole: ${seen.last().percent}", seen.last().percent in 25..45)
    }

    /** No network in the middle: the bar stands where it was. */
    @Test fun offlineItStands() {
        val w = MapWait()
        fun at(t: Int, s: CellState) = w.update(listOf(a), mapOf(a to s), emptyMap(), null, null, t * 1000L)!!
        var last = 0f
        for (t in 0..60) last = drawn(at(t, newMap(t)).window)
        val off = at(61, CellState.Offline("x")).window
        assertEquals(last, drawn(off), 1e-6f)
        assertNull(off.runningPiece)
        assertTrue(drawn(at(62, newMap(62)).window) >= last)
    }
}
