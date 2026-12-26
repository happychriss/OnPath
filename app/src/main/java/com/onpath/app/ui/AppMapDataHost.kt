package com.onpath.app.ui

import com.onpath.app.data.AppSettings
import com.onpath.app.data.DataFiles
import com.onpath.app.domain.AppMode
import com.onpath.app.recording.LocationTracker
import com.onpath.app.recording.RecState
import com.onpath.app.routing.Activity
import com.onpath.app.routing.GeoPoint
import com.onpath.app.routing.PlannedRoute
import com.onpath.app.search.Place
import kotlinx.coroutines.flow.StateFlow

/** The app's [MapDataFlow.Host]: each member hands the call to the view model member the slice's old body called. */
class AppMapDataHost(private val vm: AppViewModel) : MapDataFlow.Host {
    override val mode: AppMode get() = vm.tourSession.mode
    override val startWaits: Boolean get() = vm.tourSession.waiting
    override val recState: StateFlow<RecState?> get() = vm.recState
    override val waypoints: List<GeoPoint> get() = vm.plan.points
    override val route: PlannedRoute? get() = vm.route
    override val tracker: LocationTracker get() = vm.tracker
    override val settings: AppSettings get() = vm.settingsSlice.settings
    override val missing: List<DataFiles.Check> get() = vm.missing
    override val startModeKnown: Boolean get() = vm.map.startModeKnown
    override val searchMark: Place? get() = vm.searchFlow.searchMark
    override val activity: Activity get() = vm.planRoute.activity
    override var routeError: String?
        get() = vm.routeError
        set(v) { vm.routeError = v }
    override var dataBusy: String?
        get() = vm.dataBusy
        set(v) { vm.dataBusy = v }
    override fun initialCamera() = vm.initialCamera()
    override fun placeName(at: GeoPoint): String? = vm.searchFlow.stopName(at) ?: vm.planEdit.nearbyNames[at]
    override suspend fun offlineIndex() = vm.search.offlineIndex()
    override fun invalidateEngine() { vm.planRoute.dropEngine() }
    override fun routingDataArrived(names: List<String>) = vm.routingDataArrived(names)
    override fun routingDataStopped() { if (vm.planRecalc.waitsForData && !vm.planRun.routing && RoutingLoads.recalcOnArrival(mode, recState.value != null, vm.plan.points.size)) vm.recalc() }
    override fun say(text: String, kind: NoticeKind, place: NoticePlace) = vm.notices.say(text, kind, place)
}
