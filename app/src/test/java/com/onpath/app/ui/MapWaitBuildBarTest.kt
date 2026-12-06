package com.onpath.app.ui

import com.onpath.app.cells.CellId
import com.onpath.app.cells.CellState
import com.onpath.app.data.RoutingDataLoader
import com.onpath.app.domain.StepShares
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Field 2026-12-05 19:18 (Pixel 7, main a573233f9, Kuusamo FI – cell 10-595-259 never built, doorman „none“ → queued,
 * eta about 146–178 s, the build took 228 s): the window „Detailkarten für diese Gegend“ opened with its bar at about 40 %
 * before anything was built. The learned shares came from loads the server had ready (prepare 0.4 s → prepare 0.18), and
 * the area's routing data (about 1.9 MB, there in 0.3 s) was half of the bytes of a 2 MB area – half of „laden“ +
 * „einfügen“ counted as done. The bar must start empty and move with the build's time.
 */
class MapWaitBuildBarTest {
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
