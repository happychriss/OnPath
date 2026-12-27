package com.onpath.app.ui

import com.onpath.app.cells.CellId
import com.onpath.app.cells.CellState
import com.onpath.app.data.RoutingDataLoader
import com.onpath.app.domain.StepShares
import com.onpath.app.ui.progress.OneWait
import com.onpath.app.ui.progress.WaitWindowUi
import com.onpath.app.ui.tour.StartBoxLoad
import org.junit.Assert.assertTrue
import org.junit.Test

/** What a wait window draws of its bar, 0..1. */
internal fun drawn(w: WaitWindowUi): Float = if (w.pieces == 0) w.percent / 100f else w.filledPieces / w.shownPieces

/** One bar, second by second (Chriss 2026-12-27: „zeigt keinen fortschritt sondern springt, hängt“): it never falls and never stands long. */
internal fun assertOneBar(what: String, seen: List<Float>, stand: Int = 20) {
    seen.zipWithNext().forEachIndexed { i, (x, y) -> assertTrue("$what: falls at ${i + 1} s, $x → $y", y >= x) }
    assertTrue("$what: stands longer than $stand s: $seen", seen.windowed(stand).all { it.first() < it.last() })
}

/** A new map second by second: 100 s built, 20 s loaded, 20 s joined in without a report. */
internal fun newMapAt(t: Int): CellState = when {
    t < 2 -> CellState.Requested
    t < 100 -> CellState.Queued(1, 100 - t)
    t < 120 -> CellState.Downloading((t - 100) * 1_048_576L, 20 * 1_048_576L)
    else -> CellState.Installing
}

/**
 * Field 2026-12-05 19:18 (Pixel 7, main a573233f9, Kuusamo FI – cell 10-595-259 never built, doorman „none“ → queued,
 * eta about 146–178 s, the build took 228 s): the window „Detailkarten für diese Gegend“ opened with its bar at about 40 %
 * before anything was built. The learned shares came from loads the server had ready (prepare 0.4 s → prepare 0.18), and
 * the area's routing data (about 1.9 MB, there in 0.3 s) was half of the bytes of a 2 MB area – half of „laden“ +
 * „einfügen“ counted as done. The bar must start empty and move with the build's time.
 */
class MapWaitBuildBarTest {
    /** Other tests teach the process another download and join speed. */
    @get:org.junit.Rule val speeds = com.onpath.app.ui.progress.StartSpeeds()
    private val mb = 1_048_576L
    private val cell = CellId(595, 259)
    /** The Pixel 7's learned shares at that moment (events.log 15:42: „→ shares v1:0.1833,0.3257,0.4910“). */
    private val learned = StepShares(0.1833, 0.3257, 0.4910)
    private val routingBytes = 1_900_000L

    private fun routing(done: Long) = RoutingDataLoader.Status(listOf("E25_N65.rd5:E29_N65"), RoutingDataLoader.Phase.LOADING,
        done, routingBytes, 1.0 * mb)

    /** The bar over the build: [state] at second t, the routing data loading in the first second only. */
    private fun bar(state: (Int) -> CellState, seconds: Int = 228): List<Int> {
        val w = MapWait(learned)
        return (0..seconds).map { t ->
            w.update(listOf(cell), mapOf(cell to state(t)), emptyMap(), if (t == 0) routing(0) else null, null, 5_000_000L + t * 1000L,
                known = { 2 * mb })!!.percent
        }
    }

    @Test fun aNewBuildStartsEmptyAndMovesWithTheBuildTime() {
        // the server's first answer „none“ (asked again), then queued with its estimate
        val seen = bar({ t -> if (t < 3) CellState.Requested else CellState.Queued(1, 146) })
        assertTrue("starts (near) empty – nothing is built yet: ${seen.take(8)}", seen.take(8).all { it <= 10 })
        assertTrue("never back: $seen", seen.zipWithNext().all { (a, b) -> b >= a })
        assertTrue("half the build: about half the bar, not stuck near the start: ${seen[76]}", seen[76] in 30..65)
        assertTrue("the build's end near the end of its part: ${seen[146]}", seen[146] >= 60)
        // built, loaded and joined in: one bar to the end, in the window, in the flow with a route and in the box before the start
        val w = MapWait()
        val uis = (0 until 140).map { t -> w.update(listOf(cell), mapOf(cell to newMapAt(t)), mapOf(CellId(1, 1) to 300 * mb), null, null, t * 1000L)!! }
        val whole = uis.map { drawn(it.window) }
        assertOneBar("a new map", whole)
        assertTrue("no calm bar in between", uis.all { it.window.runningPiece == null })
        assertTrue("near empty, then a third at half the build: ${whole[0]}, ${whole[50]}", whole[0] <= 0.05f && whole[50] in 0.25f..0.6f)
        assertTrue("never full before the end", whole.last() < 1f)
        val flow = OneWait()
        val pieces = uis.mapIndexedNotNull { t, ui -> flow.next(OneWait.In(map = ui.copy(asked = true), day = 1), t * 1000L).window }.map(::drawn)
        assertOneBar("the flow", pieces, stand = 30)
        assertTrue("the maps are the first of two pieces", pieces.last() in 0.4f..0.5f)
        assertOneBar("the box before the start", uis.map { StartBoxLoad.of(it)!!.percent / 100f })
    }

    @Test fun queuedAtOnceStartsEmptyToo() {
        val seen = bar({ CellState.Queued(1, 146) })
        assertTrue("starts (near) empty: ${seen.take(8)}", seen.take(8).all { it <= 10 })
        assertTrue("moves with the build: ${seen[76]}", seen[76] in 30..65)
    }

    @Test fun buildingWithoutAnEstimateStartsEmptyAndMoves() {
        val seen = bar({ CellState.Building("base", 0.0, null) })
        assertTrue("starts (near) empty: ${seen.take(8)}", seen.take(8).all { it <= 10 })
        assertTrue("moves by the assumed build time: ${seen[90]}", seen[90] in 25..65)
    }
}
