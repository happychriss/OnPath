package com.onpath.app.ui.sync

import com.onpath.app.domain.RoutesTab
import com.onpath.app.ui.AppViewModel
import com.onpath.app.ui.NoticePlace
import com.onpath.strings.*

/** The app's [SyncHost]: each member hands the call to the view model member the slice's old body called. */
class AppSyncHost(private val vm: AppViewModel) : SyncHost {
    override val screen = androidx.compose.runtime.snapshotFlow {
        vm.map.appOnScreen to com.onpath.app.plansync.SyncPoll.routesScreen(vm.routes.open, vm.settingsSlice.showSettings, vm.settingsSlice.settingsPage?.showsSync == true)
    }
    override val shown = androidx.compose.runtime.snapshotFlow {
        com.onpath.app.plansync.SyncPoll.shown(vm.map.appOnScreen, vm.routes.open, vm.routes.tab == RoutesTab.PLANNED, vm.settingsSlice.showSettings,
            vm.settingsSlice.settingsPage?.showsSync == true)
    }
    override fun ended() { vm.notices.sayInfo(Txt.s(Res.string.sync_ended), NoticePlace.SETTINGS) }
    override fun placesChanged() { vm.keptPlaces.savedPlaces = null }
    override fun toursChanged(toRoute: List<Long>) { vm.routesFlow.refreshTours(); vm.syncedRouting.followSyncedSavedPlan(); vm.syncedRouting.routeSyncedPlans(toRoute) { vm.toursMapCount.recheck() } }
    override fun newerData(tiles: List<String>) { vm.refreshRoutingTiles(tiles, "a plan from the browser was routed with newer data") }
    override fun passEnded(toursChanged: Boolean) { vm.toursMapCount.afterPass(toursChanged) }
}
