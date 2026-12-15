package com.onpath.app.ui

import com.onpath.app.cells.CellId
import com.onpath.app.cells.CellState
import com.onpath.app.domain.ActionPercent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Chriss 2026-11-29 (19:50 / 19:54): „Der erste Tag muss fertig sein und der Rest wird im Hintergrund gemacht“, „Dann brauche
 * ich auch kein Overlay-Fenster 9 von 23. Die Karten werden im Hintergrund geladen. Punkt.“
 */
class TripMapsWiringTest {
    private val flow = File("src/main/java/com/onpath/app/ui/MapDataFlow.kt").readText()
    private val load = flow.substringAfter("fun loadTourMaps(").substringBefore("\n    }\n")

    @Test fun theWindowWaitsForTheDayOnly() {
        assertTrue(load, load.contains("loadModalFor = loadModalFor + day"))
        assertFalse("never for the other days", load.contains("loadModalFor + asked") || load.contains("loadModalFor + rest"))
        assertTrue("the day goes first, the rest after it in its order", load.contains("cells.prefer(day + rest)"))
        assertTrue("both stay asked", load.contains("cells.tourCells = cells.tourCells + day + rest"))
    }

    /** S10 2026-12-04: 675 ms on the main thread in Rd5Parts.forBox ← RoutingTiles.forLine here (CorridorKeysTest). */
    @Test fun theTripsCorridorWalkRunsOffTheMainThreadDayFirst() {
        assertTrue(load, load.contains("scope.launch { val keys = com.onpath.app.data.CorridorKeys.offMain(listOf(dayLine, line),"))
        assertFalse("never walked on the main thread", load.contains("RoutingTiles.forLine("))
    }

    @Test fun theOtherDaysShowNoSignOverTheMap() {
        assertTrue(flow.contains("BackgroundProgress.cellItems(states, cells.tourCells,"))
        assertTrue(flow.contains("BackgroundProgress.fate(states, installed, cells.tourCells)"))
        val c = CellId(543, 361)
        val fate = BackgroundProgress.fate(mapOf(c to CellState.Downloading(1, 10)), emptySet(), setOf(c))
        assertEquals("not counted in the sign", ActionPercent.Fate.DROPPED, fate("${ActionPercent.AREA_KEY}${c.id}"))
    }

    /** „Abbrechen“ hides the window only, the whole trip loads on (Chriss 2026-11-29 22:10). */
    @Test fun cancelStopsNothingOfTheTrip() = assertTrue(!flow.substringAfter("fun cancelLoadModal()").substringBefore("\n    }\n").contains("cells.cancel"))

    @Test fun theWindowSaysTheRestComesInTheBackground() {
        val ui = MapLoadUi(MapLoadUi.Kind.LOADING, 30, null, regions = 6, multiDay = true, route = true)
        assertEquals("The other maps are loading in the background.", ui.window.note)
    }

    /** Chriss 20:04: the state stands top right where „Offline verfügbar“ stands – only there. */
    @Test fun theLabelStandsWhereOfflineVerfuegbarStands() {
        val screen = File("src/main/java/com/onpath/app/ui/MapScreen.kt").readText()
        assertTrue(screen.contains("PlanWait.quiet(vm.multiDay.tripMaps), { loadTripOnMobile(vm.multiDay.tripDays, vm.cells) }, PlanWait.quiet(mapBackgroundLabel(vm)))"))
        // computed by the screen's OfflineStateLoop since 2026-12-04 (Plan and Navigate; the trip's line in Plan only)
        assertTrue(File("src/main/java/com/onpath/app/ui/MapBackgroundUi.kt").readText().contains("vm.multiDay.tripMaps = if (nav) null else kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { tripMapsUi(vm.multiDay.tripDays, vm.offlineReady?.state, vm.cells) }"))
        assertTrue(File("src/main/java/com/onpath/app/ui/MapFooter.kt").readText().contains("if (trip != null) TripMapsLabel(trip, onTripMobile, onOffline) else offline?.let { OfflineStateLabel(it, onOffline) }"))
        assertTrue("the opened day's own gaps are said first", File("src/main/java/com/onpath/app/ui/TripMapsLabel.kt").readText()
            .contains("offlineState != OfflineReady.State.READY) null"))
    }
}
