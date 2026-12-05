package com.onpath.app.ui.plan

import com.onpath.app.backup.Backups
import com.onpath.app.cells.CellId
import com.onpath.app.cells.MapCells
import com.onpath.app.domain.AppMode
import com.onpath.app.routing.GeoPoint
import com.onpath.app.routing.PlannedRoute
import com.onpath.app.ui.AppViewModel
import com.onpath.app.ui.MapDataFlow
import com.onpath.app.ui.TourMapAreas

/**
 * The app's [MultiDayHost] (rebuild phase 2 piece 20): each member hands the call to the view model member (or the map data flow
 * [mapData], a lazy the view model keeps private) that the slice's old body called – the Android edge of the multi-day slice
 * (`Backups`, the offline index, the map data). The slice itself knows neither this class nor the view model.
 */
class AppMultiDayHost(private val vm: AppViewModel, private val mapData: () -> MapDataFlow) : MultiDayHost {
    override val mode: AppMode get() = vm.tourSession.mode
    override val route: PlannedRoute? get() = vm.route
    // the last result while no run is going and it is still the shown route (as AppViewModel.planGaps checks it); else none
    override val routedFor: List<GeoPoint>? get() = vm.route?.takeIf { !vm.planRun.routing }?.let { r ->
        vm.planResult?.takeIf { it.route.snapped === r.snapped && it.route.skipped === r.skipped }?.points }
    override val touring: Boolean get() = vm.recState.value != null
    override val cells: MapCells get() = vm.cells
    override fun placeNameOf(p: GeoPoint): String? = vm.searchFlow.stopName(p)
    override fun showDays(id: Long) { vm.routesGo.openRoutes(); vm.dayPick.show(id) }
    override fun reloadTourList() = vm.routesFlow.refreshTours()
    override fun showSaveProblem(text: String) { vm.save.problem = text }
    override fun tourChanged(id: Long) = Backups.tourChanged(vm.getApplication(), id)
    override fun syncChanged(why: String) = vm.sync.changed(why)
    override fun tourMaps(line: List<GeoPoint>): TourMapAreas? = mapData().tourMaps(line)
    override fun loadTourMaps(day: List<CellId>, rest: List<CellId>, dayLine: List<GeoPoint>, line: List<GeoPoint>) { mapData().loadTourMaps(day, rest, dayLine, line) }
    // a trip changed here lost the browser's numbers (MultiDay.routePending): routed whole in the background, as a synced trip is
    override fun routeWhole(id: Long) = vm.syncedRouting.routeSyncedPlans(listOf(id), routed = vm.dayPick::routed)
}
