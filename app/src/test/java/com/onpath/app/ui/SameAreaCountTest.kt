package com.onpath.app.ui

import com.onpath.app.testkit.sourceFile
import com.onpath.app.cells.CellId
import com.onpath.app.cells.CellState
import com.onpath.app.cells.MapLoadService
import com.onpath.app.domain.ActionPercent
import com.onpath.strings.*
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The notification and the window count the same map areas (Pixel 7, 2026-12-05, Karasjok: „0 von 13 Kartenbereichen“ in the
 * notification, „4 von 17“ in the window – four areas of the route were on the phone before; the notification knew only what
 * it saw loading).
 */
class SameAreaCountTest {
    private val route = (0 until 17).map { CellId(530 + it, 340) }
    private val onPhone = route.take(4).toSet()
    private val counted = CountedAreas()
    private val sizes = onPhone.associateWith { 10L }

    /** What the notification says, as MapLoadService asks for it. */
    private fun notification(states: Map<CellId, CellState>, installed: Set<CellId>, action: ActionPercent): String {
        action.update(BackgroundProgress.cellItems(states, emptySet(), installed) { 10L }, BackgroundProgress.fate(states, installed))
        return MapLoadService.text(BackgroundAction.areas(states, installed, held = false, routing = false, action, counted))
    }

    /** The wait window over the route's areas; it says which ones it waits for, as MapDataFlow.mapLoadUi does. */
    private fun window(states: Map<CellId, CellState>) = MapWait().also { counted.window(route.toSet()) }.update(route, states, sizes, null, null, 0)!!.let { Txt.s(Res.string.maps_bg_areas_count, it.regionsDone, it.regions) }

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

    /** „OK“: the window behind the sign and the notification, with the areas that load beside (the corridor's margin). */
    @Test fun sentToTheBackgroundBothCountOn() {
        val margin = CellId(530, 341)
        val loading = route.drop(4).associateWith<CellId, CellState> { CellState.Downloading(1, 10) } + (margin to CellState.Requested)
        counted.window(route.toSet())
        assertEquals("the window in front counts what it waits for", "4 of 17 map areas", notification(loading, onPhone, ActionPercent()))
        counted.window(emptySet()); counted.ask(route.toSet())
        val later = loading - route[4]
        val there = onPhone + route[4]
        val sign = counted.background(later, there, held = false, routing = false)
        assertEquals(18, sign.size)
        assertEquals(5 to 18, CountedAreas.of(sign, later, there))
        assertEquals("5 of 18 map areas", notification(later, there, ActionPercent()))
    }

    /** What came while nobody looked stays counted; nothing loads any more: the next load starts afresh. */
    @Test fun itStartsAfreshWhenNothingLoads() {
        val (a, b, c) = route
        fun count(states: Map<CellId, CellState>, installed: Set<CellId>) = counted.count(states, installed, held = false, routing = false)
        assertEquals(0 to 2, count(mapOf(a to CellState.Requested, b to CellState.Requested), emptySet()))
        assertEquals(1 to 2, count(mapOf(b to CellState.Requested), setOf(a)))
        assertEquals(0 to 0, count(emptyMap(), setOf(a, b)))
        assertEquals(0 to 1, count(mapOf(c to CellState.Requested), setOf(a, b)))
    }

    /** A window left over (its areas are all there) does not hide what loads now; a failed area is not one of all. */
    @Test fun anOldWindowDoesNotCount() {
        val (a, b, c) = route
        counted.window(setOf(a))
        assertEquals(0 to 1, counted.count(mapOf(b to CellState.Requested, c to CellState.Failed("x")), setOf(a), held = false, routing = false))
    }

    /** Only a newer version of an area on the phone loads: no window, the notification counts it as before. */
    @Test fun onlyANewerVersion() {
        val states = mapOf<CellId, CellState>(route[0] to CellState.Downloading(1, 10))
        assertEquals("0 of 1 map areas", notification(states, onPhone, ActionPercent()))
    }

    @Test fun everyPlaceAsksTheOneCount() {
        fun src(f: String) = sourceFile(f).readText()
        assertTrue(src("cells/MapLoadService.kt").contains("BackgroundAction.areas(cells.states.value"))
        assertTrue(src("ui/MapDataFlow.kt").contains("BackgroundAction.counted.window(if (it == null) emptySet() else focus.toSet())"))
        assertTrue(src("ui/MapBackgroundState.kt").contains("focus = counted.background("))
        assertFalse("no second count", listOf("cells/MapLoadService.kt", "ui/OfflineMapsSection.kt").any { src(it).contains("shared.areas()") })
    }
}
