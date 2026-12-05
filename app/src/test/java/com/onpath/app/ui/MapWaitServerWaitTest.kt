package com.onpath.app.ui

import com.onpath.app.cells.CellId
import com.onpath.app.cells.CellState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * The doorman's reason a queued area waits (map-hosting.md §7f, 2026-12-05: `wait` hour / day / off + `retry_at`) reaches
 * the wait window's state ([MapLoadUi.serverWait], [MapLoadUi.retryAtMs]) – passed on only, the window shows nothing
 * of it yet (its words are the owner's choice).
 */
class MapWaitServerWaitTest {
    private val a = CellId(543, 361)
    private val b = CellId(544, 361)
    private val at = 1_796_548_442_000L

    @Test fun noLimitNoReason() {
        val u = MapWait().update(listOf(a), mapOf(a to CellState.Queued(1, 240)), emptyMap(), null, null, 0)!!
        assertNull(u.serverWait); assertNull(u.retryAtMs)
    }

    @Test fun theReasonAndItsTimeArePassedOn() {
        val u = MapWait().update(listOf(a), mapOf(a to CellState.Queued(1, null, "day", at)), emptyMap(), null, null, 0)!!
        assertEquals("day", u.serverWait); assertEquals(at, u.retryAtMs)
        assertEquals(MapLoadUi.Kind.PREPARING, u.kind) // the window as before
        val off = MapWait().update(listOf(a), mapOf(a to CellState.Queued(1, null, "off", null)), emptyMap(), null, null, 0)!!
        assertEquals("off", off.serverWait); assertNull(off.retryAtMs)
    }

    @Test fun severalAreasTheLongestHoldWins() {
        // off > day > hour; within one reason the latest time (the window waits for the last area)
        val u = MapWait().update(listOf(a, b), mapOf(a to CellState.Queued(1, 300, "hour", at), b to CellState.Queued(2, 900, "hour", at + 60_000)),
            emptyMap(), null, null, 0)!!
        assertEquals("hour", u.serverWait); assertEquals(at + 60_000, u.retryAtMs)
        val d = MapWait().update(listOf(a, b), mapOf(a to CellState.Queued(1, 300, "hour", at + 60_000), b to CellState.Queued(2, null, "day", at)),
            emptyMap(), null, null, 0)!!
        assertEquals("day", d.serverWait); assertEquals(at, d.retryAtMs)
    }

    @Test fun aReadyAreaHoldsNothing() {
        val u = MapWait().update(listOf(a, b), mapOf(a to CellState.Ready("v1"), b to CellState.Queued(1, 60)), emptyMap(), null, null, 0)!!
        assertNull(u.serverWait)
    }
}
