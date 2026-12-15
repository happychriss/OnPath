package com.onpath.app.ui.sync

import com.onpath.app.testkit.sourceFile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * What the flows of [SyncedRoutingSlice] and [SyncDriver] cannot see: the view model's own wiring of them (rebuild phase 2
 * piece 15). Both are tested against fakes; these pins say the app's real adapters hand the sync, the stores and the view model
 * exactly what the old code did, member by member, and that the forwarders the screens and the other slices call are still
 * there. Each block is cut out of the file by its own anchors (a pin in another block does not count).
 */
class SyncWiringTest {
    private val vm = sourceFile("ui/AppViewModel.kt").readText()

    private fun between(start: String, end: String): String {
        assertTrue("anchor found: $start", vm.contains(start))
        val from = vm.substringAfter(start)
        assertTrue("end anchor found after it: $end", from.contains(end))
        return from.substringBefore(end)
    }

    private val routingHost get() = sourceFile("ui/sync/AppSyncedRoutingHost.kt").readText()
    private val driverEngine get() = sourceFile("ui/sync/AppSyncEngine.kt").readText()
    private val driverHost get() = sourceFile("ui/sync/AppSyncHost.kt").readText()

    @Test fun theRoutingHostHandsEachCallToTheMemberTheOldBodyUsed() {
        for (line in listOf(
            "override fun opened(uuid: String, points: List<GeoPoint>) = vm.sync.opened(uuid, points)",
            "override fun refreshRoutingTiles(tiles: List<String>, why: String) = vm.refreshRoutingTiles(tiles, why)",
            "override fun refreshTours() = vm.routesFlow.refreshTours()",
            "override fun setSaved(name: String?, id: Long, points: List<GeoPoint>?) = vm.tourFollow.setSaved(name, id, points)",
            "override fun tourChanged(id: Long) = Backups.tourChanged(vm.getApplication(), id)",
            "override fun loadRoutingData(points: List<GeoPoint>) = SyncedPlanData.load(points, vm.cells, vm.mapData.routingData, vm.mapData.mapsLocked)",
        )) assertTrue("routing host: $line", routingHost.contains(line))
        assertEquals("nothing else is handed over", 6, Regex("override fun ").findAll(routingHost).count())
    }

    @Test fun theForwardersTheScreensAndTheOtherSlicesCallStayAndTheArrivedDataRoutesWhatWaited() {
        for (line in listOf(
            "internal fun syncMarkSeen(t: Tour) = syncDriver.markSeen(t.uuid)",
        )) assertTrue("forwarder: $line", vm.contains(line))
        // review routing M5: the routes that waited for routing data are routed after the batch of arriving parts (once)
        val arrived = between("internal fun routingDataArrived", "\n    }\n")
        assertTrue(arrived.contains("syncedRouting.routeWaiting()"))
        // rule 1 (S10 field case 0.18.19: the user's route waited ~23 s behind them): the user's route first, then the browser's
        assertTrue("after the gate: inside the batch's lambda, after the recalc of the open plan",
            arrived.indexOf("syncedRouting.routeWaiting()") > arrived.indexOf("recalc()") && arrived.indexOf("recalc()") > arrived.indexOf("gated("))
    }

    /** The sync object is given the same recording check as before; the driver's engine port is one call each. */
    @Test fun theDriversEnginePortIsOneCallOfThePlanSyncEach() {
        for (line in listOf(
            "override val state get() = vm.sync.state",
            "override val marks get() = vm.sync.files.marks.state",
            "override fun loadMarks() { vm.sync.files.marks.all() }",
            "override fun markSeen(uuid: String) { vm.sync.files.marks.remove(uuid) }",
            "override fun start() { vm.sync.start() }",
            "override fun quiet() = vm.sync.quiet()",
            "override fun busy() = vm.sync.busy()",
            "override fun request(why: String, manual: Boolean) { vm.sync.request(why, manual) }",
            "override fun poll(why: String) = vm.sync.poll(why)",
        )) assertTrue("engine: $line", driverEngine.contains(line))
        assertEquals(9, Regex("override ").findAll(driverEngine).count())
        assertTrue(vm.contains("recording = { recState.value != null }, onReport = { r -> syncDriver.onReport(r) }, followed = { plan.linkId })"))
        assertTrue(vm.contains("recording = recState.map { it != null }, isRecording = { recState.value != null },"))
        assertTrue(vm.contains("scope = viewModelScope, io = Dispatchers.IO, clock = { android.os.SystemClock.elapsedRealtime() })"))
    }

    /**
     * The driver's host: what a pass's report does in the app. `toursChanged` is the order the old code had – the list, the open
     * plan follows its saved route, the plans that came are routed (SyncedRoutingFlowTest drives the same three through the real
     * driver; this pins that the app's host is that).
     */
    @Test fun theDriversHostSaysItInTheSamePlacesAndRunsTheThreeStepsInOrder() {
        assertTrue(driverHost.contains("override fun ended() { vm.notices.sayInfo(Txt.s(Res.string.sync_ended), NoticePlace.SETTINGS) }"))
        assertTrue(driverHost.contains("override fun placesChanged() { vm.keptPlaces.savedPlaces = null }"))
        // a routed plan makes the browser tours' map queue look again (its routed corridor – ToursMapCount, owner 2026-12-06)
        assertTrue(driverHost.contains("override fun toursChanged(toRoute: List<Long>) { vm.routesFlow.refreshTours(); vm.syncedRouting.followSyncedSavedPlan(); vm.syncedRouting.routeSyncedPlans(toRoute) { vm.toursMapCount.recheck() } }"))
        assertTrue(driverHost.contains("override fun passEnded(toursChanged: Boolean) { vm.toursMapCount.afterPass(toursChanged) }"))
        assertTrue(driverHost.contains("override fun newerData(tiles: List<String>) { vm.refreshRoutingTiles(tiles, \"a plan from the browser was routed with newer data\") }"))
        assertTrue(driverHost.contains("SyncPoll.routesScreen(vm.routes.open, vm.settingsSlice.showSettings, vm.settingsSlice.settingsPage?.showsSync == true)"))
        assertTrue(driverHost.contains("SyncPoll.shown(vm.map.appOnScreen, vm.routes.open, vm.routes.tab == RoutesTab.PLANNED, vm.settingsSlice.showSettings,"))
        assertTrue("the driver starts once, in its own init", vm.contains("init { syncDriver.start() }"))
    }

    /**
     * Every way into the pair window is walked by a functional test (BrowserRowE2ETest: the card in Meine Touren, the card at the top of
     * the Settings list, ← back, a broken link; PairFromToursE2ETest: a link; PlanLinkFlowTest: what a link does); what none of them can
     * see is an entry that is NOT there: ☰ has no browser entry (Chriss 2026-11-30).
     */
    @Test fun theMapMenuHasNoBrowserEntry() {
        assertFalse(sourceFile("ui/MapScreen.kt").readText().contains("pairing.startPairing"))
    }
}
