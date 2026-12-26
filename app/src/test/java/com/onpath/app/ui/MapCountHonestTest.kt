package com.onpath.app.ui

import com.onpath.app.cells.CellId
import com.onpath.app.cells.CellState
import com.onpath.app.domain.ActionPercent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Chriss 2026-11-29: „x von y Kartenbereichen“ counts only what is loaded and in the map – in the sign, the notification and the window. */
class MapCountHonestTest {
    private val c = (0 until 7).map { CellId(530 + it, 340) }

    @Test fun whatBecameOfAnArea() {
        val states = mapOf(c[0] to CellState.Ready("v"), c[1] to CellState.Failed("x"), c[2] to CellState.Offline("x"),
            c[3] to CellState.WaitingForWifi(null), c[4] to CellState.Downloaded, c[5] to CellState.None)
        val fate = BackgroundProgress.fate(states, setOf(c[0], c[6]))
        fun of(i: Int) = fate("${ActionPercent.AREA_KEY}${c[i].id}")
        assertEquals(ActionPercent.Fate.IN, of(0))
        assertEquals(ActionPercent.Fate.DROPPED, of(1))
        assertEquals(ActionPercent.Fate.WAITING, of(2))
        assertEquals(ActionPercent.Fate.WAITING, of(3))
        assertEquals("downloaded, joined after the tour: not in the map yet", ActionPercent.Fate.WAITING, of(4))
        assertEquals("cancelled / no longer needed", ActionPercent.Fate.DROPPED, of(5))
        assertEquals("no state but on the phone", ActionPercent.Fate.IN, of(6))
        assertEquals("routing data that left is there", ActionPercent.Fate.IN, fate("routing"))
    }

    @Test fun theSignDoesNotCountDroppedAreas() {
        val p = BackgroundProgress(ActionPercent())
        fun item(i: Int) = ActionPercent.Item("${ActionPercent.AREA_KEY}${c[i].id}", 10, 0.5)
        p.update(c.indices.map(::item), 7, 0)
        val states = mapOf(c[0] to CellState.Ready("v"), c[1] to CellState.Failed("x"))
        val ui = p.update((3..6).map(::item), 4, 0, fate = BackgroundProgress.fate(states, emptySet()))!!
        assertEquals(1 to 5, ui.areasDone to ui.areasTotal)
    }

    @Test fun bothPlacesAskWhatBecameOfThem() {
        val flow = File("src/main/java/com/onpath/app/ui/MapDataFlow.kt").readText()
        assertTrue(flow.contains("fate = BackgroundProgress.fate(states, installed, cells.tourCells)"))
        val service = File("src/main/java/com/onpath/app/cells/MapLoadService.kt").readText()
        assertTrue(service.contains("BackgroundAction.shared.update(items, BackgroundProgress.fate("))
    }

    /** The window: a failed area is not done and not silently one of y; one that was dropped does not hold the window. */
    @Test fun theWindowCountsOnlyWhatComes() {
        val ui = MapWait().update(c, mapOf(c[0] to CellState.Ready("v"), c[1] to CellState.Ready("v"), c[2] to CellState.Failed("x", true),
            c[3] to CellState.Downloading(1, 10)) + c.drop(4).associateWith { CellState.Downloading(0, 0) }, emptyMap(), null, null, 0)!!
        assertEquals("2 of 6 map areas", listOf(2, 6), listOf(ui.regionsDone, ui.regions - ui.failed))
        val flow = File("src/main/java/com/onpath/app/ui/MapDataFlow.kt").readText()
        assertTrue("a dropped area is no longer waited for", flow.contains("loadModalFor.filter { it in sizes || cells.state(it) != com.onpath.app.cells.CellState.None }"))
    }
}
