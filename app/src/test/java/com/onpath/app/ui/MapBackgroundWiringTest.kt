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
        val b = src("MapLoad.kt").substringAfter("fun mapLoadButtons(").substringBefore("/** A tap on the world map")
        assertTrue(b.contains("Res.string.maps_to_background"))
        assertFalse(b.contains("Res.string.common_cancel"))
    }

    /** The route's window really stops the calculation: its word stays (Chriss 2026-11-27); the day's / map's box sends to the background (variant A 2026-12-04). */
    @Test fun theRouteWindowStillCancels() {
        val host = src("progress/PlanWait.kt")
        assertTrue(host.contains("OneWait.Content.ROUTE -> listOf(WaitButton(str(Res.string.common_cancel)) { stop(); vm.planRun.cancelRouting() })"))
        assertTrue(host.contains("WaitButton(str(Res.string.maps_to_background), toBackground)"))
        assertTrue("the box goes, the maps load on", host.contains("val toBackground = { owner.toBackground(); shown = OneWait.Shown.NONE; vm.mapData.cancelLoadModal() }"))
    }

    @Test fun hiddenAreasAreRemembered_andNotDroppedAsStale() {
        val hide = flow.substringAfter("fun cancelLoadModal()").substringBefore("\n    }\n")
        assertTrue(hide.contains("background.hide("))
        assertTrue("the same run goes on", hide.indexOf("background.takeOver(mapWaits)") in 0 until hide.indexOf("hideLoadModal()"))
        assertTrue("a search closed afterwards must not drop the map", flow.substringAfter("override fun waiting()").substringBefore("override fun stillNear").contains("background.areas"))
    }

    /** Bonn (Chriss 2026-11-30 21:43): a wait for a map has the box, never the pill before it (the first map too: 22:02); routing data alone and routes as before. */
    @Test fun theUsersOwnMapWaitHasNoPill() {
        // the one owner (OneWait, its rules in OneWaitTest): a map the user asked for is WaitForm.of(…, map = true) – the box at 0.4 s, no pill
        assertTrue(File("../state/src/main/kotlin/com/onpath/app/ui/progress/OneWait.kt").readText().contains("map = map?.asked == true"))
        assertTrue("also the first map at the start", flow.contains("asked = focus.isNotEmpty()"))
    }

    /**
     * The first map at the start (Chriss 2026-11-30 22:02): no pill. While the setup is open nothing stands over it and the wait's time does
     * not run – the window gets what [MapLoadWait.shown] lets through; closed, it comes at once, or not at all when the map is there.
     */
    @Test fun theFirstMapAtTheStart() {
        val first = MapLoadUi(MapLoadUi.Kind.LOADING, 40, null, asked = true)
        assertNull("over the setup: nothing", MapLoadWait.shown(first, setupOpen = true))
        assertTrue("closed: the box, without a pill", MapLoadWait.shown(first, setupOpen = false)!!.opensBox(1_000))
        assertFalse("there by then: nothing", MapLoadWait.shown(first.copy(kind = MapLoadUi.Kind.FINISHING, percent = 100), setupOpen = false)!!.opensBox(1_000))
        assertTrue(src("MapScreen.kt").contains("com.onpath.app.ui.progress.PlanWaitHost(vm, "))
        assertTrue("never over the setup or Settings", src("progress/PlanWait.kt").contains("val blocked by rememberUpdatedState(vm.setup.setupOpen || vm.settingsSlice.showSettings)"))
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

    /**
     * Owner 2026-12-06 („nach mehrmaligem Tippen reagiert es nicht mehr“): the sign's window is blocked while the Plan's own map
     * box stands ([MapDataFlow.loadWindowShown]). The box's host set it only when its box changed – when the host left (Plan →
     * Navigate, the box still up) the flag stood true and every later tap on the pill was blocked, in both modes. Rule: while
     * the pill is visible, every tap opens the window – the host gives the flag back when it goes.
     */
    @Test fun theBoxHostGivesTheBlockBackWhenItGoes() {
        val host = src("progress/PlanWait.kt").substringAfter("fun PlanWaitHost(").substringBefore("\n}\n")
        val dispose = host.substringAfter("DisposableEffect(Unit) { onDispose {").substringBefore("} }")
        assertTrue("onDispose resets the block: $dispose", dispose.contains("vm.mapData.loadWindowShown = false"))
    }

    /** A mode switch closes the window (read from the source: building MapBackgroundState here made later Navigate pictures of the same JVM fail). */
    @Test fun aModeSwitchClosesTheWindow() {
        val st = src("MapBackgroundState.kt")
        assertTrue(st.contains("fun modeChanged() { open = false }"))
        assertTrue("a tap opens it, traced", st.contains("fun tapped(where: String) { Problems.trace(\"cells\", \"Map sign tapped in \$where: the loading window opens\"); open = true }"))
    }

    /** Variant A 2026-12-04: while the box (or the pill) of a plan's / day's wait stands, the chip top right says nothing – one sign. */
    @Test fun theChipIsSilentWhileTheUserWaits() {
        val screen = src("MapScreen.kt")
        assertTrue(screen.contains("PlanWait.quiet(vm.offlineReady?.state)") && screen.contains("PlanWait.quiet(vm.multiDay.tripMaps)") &&
            screen.contains("PlanWait.quiet(mapBackgroundLabel(vm))"))
        assertFalse("one box, not two", screen.contains("MapLoadModal(") || screen.contains("RouteWaitWindow("))
    }

    @Test fun oneLabelTopRight() {
        assertTrue(src("MapFooter.kt").contains("if (label != null) label() else if (trip != null)"))
        assertTrue(src("MapBackgroundUi.kt").contains("WaitMotion.othersMove()"))
    }
}
