package com.onpath.app.ui.plan

import com.onpath.app.cells.CellId
import com.onpath.app.cells.CellState
import com.onpath.app.domain.OfflineReady
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Chriss 2026-11-29 (20:00 / 20:04): the label top right says which days' maps are there and turns while the rest loads. */
class TripMapsTest {
    private val c = (0 until 8).map { CellId(540 + it, 360) }
    private val days = listOf(listOf(c[0], c[1]), listOf(c[1], c[2]), listOf(c[3]), listOf(c[4], c[5]))
    private fun ui(here: Set<CellId>, states: Map<CellId, CellState> = emptyMap()) = TripMaps.of(days, states) { it in here }

    @Test fun aDayCountsOnlyWhenAllItsAreasAreInTheMap() {
        val loading = mapOf(c[3] to CellState.Downloading(1, 10), c[4] to CellState.Requested, c[5] to CellState.Requested)
        assertEquals("Day 1 to 2: maps loaded", ui(setOf(c[0], c[1], c[2]), loading)!!.text)
        assertEquals("half of day 2", "Day 1: maps loaded", ui(setOf(c[0], c[1]), loading + (c[2] to CellState.Downloaded))!!.text)
        assertNull("every day there: the normal label", ui(c.toSet()))
        assertNull("no trip", TripMaps.of(emptyList(), emptyMap()) { true })
    }

    @Test fun daysWithAGapAreNamedOneByOne() {
        assertEquals("Day 1, 3 to 4: maps loaded", ui(setOf(c[0], c[1], c[3], c[4], c[5]), mapOf(c[2] to CellState.Queued(1, null)))!!.text)
        assertEquals("none yet", "Offline: loading …", ui(emptySet(), c.associateWith { CellState.Requested })!!.text)
    }

    @Test fun itTurnsOnlyWhileSomethingLoads() {
        assertTrue(ui(setOf(c[0], c[1]), mapOf(c[2] to CellState.Downloading(1, 10)))!!.loading)
        val wifi = ui(setOf(c[0], c[1]), mapOf(c[2] to CellState.WaitingForWifi(null), c[3] to CellState.WaitingForWifi(null)))!!
        assertFalse(wifi.loading); assertTrue(wifi.waitsForWifi)
        assertEquals("Day 1: maps loaded · waiting for Wi-Fi", wifi.text)
        val off = ui(setOf(c[0], c[1]), mapOf(c[2] to CellState.Offline("x")))!!
        assertFalse(off.loading); assertFalse(off.waitsForWifi)
        assertEquals("Day 1: maps loaded", off.text)
    }

    @Test fun heldByTheServerItWaitsAndDoesNotTurn() {
        val day = CellState.Queued(1, null, wait = "day", retryAtMs = 1L)
        val some = ui(setOf(c[0], c[1]), (2..5).associate { c[it] to day })!!
        assertFalse(some.loading)
        assertEquals("Day 1: maps loaded · waiting", some.text)
        val none = ui(emptySet(), c.associateWith { day })!!
        assertEquals("Map is waiting for the server", none.text)
        assertTrue("one area comes", ui(setOf(c[0], c[1]), mapOf(c[2] to day, c[3] to CellState.Downloading(1, 9)))!!.loading)
    }

    @Test fun keptForARestartAndABadEntryIsNoTrip() {
        val kept = TripMaps.encode("u1", days)
        assertEquals("u1" to days, TripMaps.decode(kept))
        for (bad in listOf(null, "", "u1", "u1|garbage", "|10-1-1")) assertNull("$bad", TripMaps.decode(bad))
    }
}
