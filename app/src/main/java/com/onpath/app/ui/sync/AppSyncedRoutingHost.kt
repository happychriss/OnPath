package com.onpath.app.ui.sync

import com.onpath.app.backup.Backups
import com.onpath.app.routing.GeoPoint
import com.onpath.app.ui.AppViewModel
import com.onpath.app.ui.SyncedPlanData

/** The app's [SyncedRoutingHost]: each member hands the call to the view model member the slice's old body called. */
class AppSyncedRoutingHost(private val vm: AppViewModel) : SyncedRoutingHost {
    override fun opened(uuid: String, points: List<GeoPoint>) = vm.sync.opened(uuid, points)
    override fun refreshRoutingTiles(tiles: List<String>, why: String) = vm.refreshRoutingTiles(tiles, why)
    override fun refreshTours() = vm.routesFlow.refreshTours()
    override fun setSaved(name: String?, id: Long, points: List<GeoPoint>?) = vm.tourFollow.setSaved(name, id, points)
    override fun tourChanged(id: Long) = Backups.tourChanged(vm.getApplication(), id); override fun loadRoutingData(points: List<GeoPoint>) = SyncedPlanData.load(points, vm.cells, vm.mapData.routingData, vm.mapData.mapsLocked)
}
