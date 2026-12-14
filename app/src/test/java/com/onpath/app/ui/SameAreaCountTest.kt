package com.onpath.app.ui

import com.onpath.app.cells.CellId
import com.onpath.app.cells.CellState
import com.onpath.app.cells.MapLoadService
import com.onpath.app.domain.ActionPercent
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * The notification and the window count the same map areas (Pixel 7, 2026-12-05, Karasjok: „0 von 13 Kartenbereichen“ in the
 * notification, „4 von 17“ in the window – four areas of the route were on the phone before; the notification knew only what
 * it saw loading).
 */
class SameAreaCountTest {
    private val route = (0 until 17).map { CellId(530 + it, 340) }
    private val onPhone = route.take(4).toSet()
    private val sizes = onPhone.associateWith { 10L }

    /** What the notification says, as MapLoadService asks for it. */
    private fun notification(states: Map<CellId, CellState>, installed: Set<CellId>, action: ActionPercent): String {
        action.update(BackgroundProgress.cellItems(states, emptySet(), installed) { 10L }, BackgroundProgress.fate(states, installed))
        return MapLoadService.text(BackgroundAction.areas(states, installed, held = false, routing = false, action))
    }

    private fun window(states: Map<CellId, CellState>) = MapWait().update(route, states, sizes, null, null, 0)!!.count!!.substringBefore(" ·")

    @Test fun theAreasOnThePhoneBeforeCountInBoth() {
        val states = route.drop(4).associateWith<CellId, CellState> { CellState.Queued(1, null, wait = "day") }
        assertEquals("4 of 17 map areas", window(states))
        assertEquals(window(states), notification(states, onPhone, ActionPercent()))
    }

    /** Downloaded and being joined: done in the window (S10, Chriss 2026-12-04) – and in the notification. */
    @Test fun anAreaBeingJoinedCountsInBoth() {
        val states = route.drop(4).mapIndexed { i, c -> c to if (i < 3) CellState.Installing else CellState.Downloading(1, 10) }.toMap()
        assertEquals("7 of 17 map areas", window(states))
        assertEquals(window(states), notification(states, onPhone, ActionPercent()))
    }
}
