package com.onpath.app.ui

import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** „Im Hintergrund laden“ (Chriss 2026-11-30 21:12): which button says it, what it keeps, where the sign stands – F-PLAN-33. */
class MapBackgroundWiringTest {
    private fun src(p: String) = File("src/main/java/com/onpath/app/ui/$p").readText()
    private val flow = src("MapDataFlow.kt")

    @Test fun theMapWindowSaysWhatItsButtonDoes() {
        val b = src("MapLoad.kt").substringAfter("private fun mapLoadButtons").substringBefore("/** A tap on the world map")
        assertTrue(b.contains("Res.string.maps_to_background"))
        assertFalse(b.contains("Res.string.common_cancel"))
    }

    /** The route's window really stops the calculation: its word stays (Chriss 2026-11-27). */
    @Test fun theRouteWindowStillCancels() = assertTrue(src("progress/RouteWait.kt").contains("WaitButton(str(Res.string.common_cancel), onCancel)"))

    @Test fun hiddenAreasAreRemembered_andNotDroppedAsStale() {
        val hide = flow.substringAfter("fun cancelLoadModal()").substringBefore("\n    }\n")
        assertTrue(hide.contains("background.hide("))
        assertTrue("the same run goes on", hide.indexOf("background.takeOver(mapWaits)") in 0 until hide.indexOf("hideLoadModal()"))
        assertTrue("a search closed afterwards must not drop the map", flow.substringAfter("override fun waiting()").substringBefore("override fun stillNear").contains("background.areas"))
    }

    /** Bonn (Chriss 2026-11-30 21:43): a wait for a map has the box, never the pill before it (the first map too: 22:02); routing data alone and routes as before. */
    @Test fun theUsersOwnMapWaitHasNoPill() {
        val m = src("MapLoad.kt").substringAfter("fun MapLoadModal(").substringBefore("/** The window's content")
        assertTrue(m.contains("ui?.opensBox(waited) == true"))
        assertTrue("no title for the pill", m.contains("gated == null && !it.asked"))
        assertTrue("also the first map at the start", flow.contains("asked = focus.isNotEmpty()"))
    }

    /**
     * The first map at the start (Chriss 2026-11-30 22:02): no pill. While the setup is open nothing stands over it and the wait's time does
     * not run – the window gets what [MapLoadWait.shown] lets through; closed, it comes at once, or not at all when the map is there.
     */
    @Test fun theFirstMapAtTheStart() {
        val first = MapLoadUi(MapLoadUi.Kind.LOADING, 40, null, asked = true)
        assertNull("over the setup: nothing", MapLoadWait.shown(first, setupOpen = true))
        assertTrue("closed: the box, without a pill", MapLoadWait.shown(first, setupOpen = false)!!.opensBox(400))
        assertFalse("there by then: nothing", MapLoadWait.shown(first.copy(kind = MapLoadUi.Kind.FINISHING, percent = 100), setupOpen = false)!!.opensBox(400))
        assertTrue(src("MapScreen.kt").contains("MapLoadModal(MapLoadWait.shown(loadUi, vm.setup.setupOpen"))
        assertTrue("the time runs from what is shown", src("MapLoad.kt").contains("rememberWaited(ui != null)"))
    }

    /** The map for here while the view has its map (a later start): quiet, no window (field bug 2026-11-08, unchanged). */
    @Test fun theMapForHereLaterStaysQuiet() {
        val a = com.onpath.app.cells.CellId(543, 361)
        val here = com.onpath.app.cells.CellJob(listOf(a), null, com.onpath.app.cells.CellWhy.HERE)
        val states = mapOf<com.onpath.app.cells.CellId, com.onpath.app.cells.CellState>(a to com.onpath.app.cells.CellState.Downloading(1, 9))
        assertFalse(MapLoadWait.waits(here, viewWithoutDetail = true))
        assertFalse(FirstMapCard.waits(here, states, emptyMap(), viewWithoutDetail = false, available = true))
    }

    /**
     * Samsung, 0.18.18 (Chriss 2026-12-04 18:29, „scheint zu hängen?“): the sign's tap in Navigate set `open`, but the window was drawn
     * only in Plan – nothing showed, and it popped up later in Plan by itself. Now: drawn once for both modes, closed at every mode
     * switch, every tap traced.
     */
    @Test fun theSignsWindowIsThereInNavigateToo() {
        val screen = src("MapScreen.kt")
        val plan = screen.substringAfter("private fun PlanBottom(").substringBefore("\n}\n")
        assertFalse("not only in Plan", plan.contains("MapBackgroundWindow("))
        assertTrue("drawn by the screen for both modes", screen.substringBefore("private fun PlanBottom(").contains("MapBackgroundWindow(vm, blocked = vm.mapData.loadWindowShown"))
        val ui = src("MapBackgroundUi.kt")
        assertFalse("every tap goes through tapped() (traced)", ui.contains("background.open = true"))
        assertTrue(ui.contains("background.tapped(\"Plan\")") && ui.contains("background.tapped(\"Navigate\")"))
        assertTrue("a mode switch closes it", ui.contains("data.background.modeChanged()"))
    }

    /**
     * Samsung, 0.18.18 (Chriss 2026-12-04 18:42, „Offline lädt geht ziemlich lange“): the offline state was computed only while PlanMode
     * was composed – in Navigate it stood at the last Plan answer for the whole tour. Now the screen computes it in both modes: in
     * Navigate for the followed line, without the trip's line; a change is traced.
     */
    @Test fun theOfflineStateIsComputedInNavigateToo() {
        val screen = src("MapScreen.kt")
        val planMode = screen.substringAfter("private fun PlanMode(").substringBefore("\n}\n")
        assertFalse("not only in Plan", planMode.contains("vm.offlineReady = "))
        assertTrue("the screen runs it for both modes", screen.substringBefore("private fun PlanMode(").contains("OfflineStateLoop(vm)"))
        val loop = src("MapBackgroundUi.kt").substringAfter("internal fun OfflineStateLoop(").substringBefore("\n}\n")
        assertTrue("Navigate: the followed line", loop.contains("vm.tourFollow.followLine ?: vm.route?.points"))
        assertTrue("Navigate: no trip line", loop.contains("vm.multiDay.tripMaps = if (nav) null"))
        assertTrue("its pace as before", loop.contains("3_000 else 20_000"))
        assertTrue("a change is traced", loop.contains("Problems.trace(\"cells\", \"Offline state of the"))
    }

    /** A mode switch closes the window (read from the source: building MapBackgroundState here made later Navigate pictures of the same JVM fail). */
    @Test fun aModeSwitchClosesTheWindow() {
        val st = src("MapBackgroundState.kt")
        assertTrue(st.contains("fun modeChanged() { open = false }"))
        assertTrue("a tap opens it, traced", st.contains("fun tapped(where: String) { Problems.trace(\"cells\", \"Map sign tapped in \$where: the loading window opens\"); open = true }"))
    }

    @Test fun oneLabelTopRight() {
        assertTrue(src("MapFooter.kt").contains("if (label != null) label() else if (trip != null)"))
        assertTrue(src("MapBackgroundUi.kt").contains("WaitMotion.othersMove()"))
    }
}
