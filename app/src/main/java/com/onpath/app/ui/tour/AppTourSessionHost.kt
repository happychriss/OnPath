package com.onpath.app.ui.tour

import com.onpath.app.routing.Activity
import com.onpath.app.routing.GeoPoint
import com.onpath.app.routing.PlannedRoute
import com.onpath.app.ui.AppViewModel
import com.onpath.app.ui.ShownTrack

/** The app's [TourSessionHost]: each member hands the call to the view model member the slice's old body called. */
class AppTourSessionHost(private val vm: AppViewModel) : TourSessionHost {
    override val errorCard: String? get() = vm.notices.errorCard
    override val route: PlannedRoute? get() = vm.route; override val routedFor get() = com.onpath.app.ui.plan.RoutedFor.of(route, vm.planRecalc.routeOwner, vm.planRoute.activity, vm.planRoute.sac, vm.planRoute.trails); override fun routeNotThePlansWhy(points: List<com.onpath.app.routing.GeoPoint>) = com.onpath.app.ui.plan.RoutedFor.why(route, vm.planRecalc.routeOwner, vm.planRoute.activity, vm.planRoute.sac, vm.planRoute.trails, points)
    override var shown: ShownTrack?
        get() = vm.routesFlow.shown
        set(v) { vm.routesFlow.shown = v }
    override val hasGpsFix: Boolean get() = vm.tracker.location.value != null
    override fun prepareVoice() = com.onpath.app.recording.ReadyVoice.tourComes(vm.getApplication())
    override val inFront: Boolean get() = com.onpath.app.recording.AppVisibility.visible
    override val mapsLoading: Boolean get() = com.onpath.app.ui.boxLoad(vm)?.loading == true
    override fun startedWithoutMaps() { com.onpath.app.recording.StartWaitNotes.startedWithoutMaps(vm.getApplication()) }
    override fun clearHints() { vm.tapHoldHint = false; vm.offlineInfo = false }
    override fun closeMenusForNavigate() { vm.placeMenus.planPoi = null; vm.placeMenus.poiMenu = null; vm.placeMenus.closePointMenu("mode change to Navigate"); vm.placeAdd.firstPointMenu = null; vm.placeAdd.holdAddMenu = null; vm.placeAdd.cancelHoldMeasure("mode change to Navigate"); vm.highlight = null; vm.activityCheckSlice.closeActivityCheck() }
    override fun secureTourCorridor(line: List<GeoPoint>, last: GeoPoint?, activity: Activity) = vm.mapData.secureTourCorridor(line, last, activity)
    override fun mapsMissing(line: List<GeoPoint>, activity: Activity, fresh: Boolean, done: (Boolean) -> Unit) = vm.mapData.mapsMissing(line, activity, fresh) { missing -> if (line === vm.route?.points) vm.mapData.knownOffline(line, activity)?.let { vm.offlineReady = it }; done(missing) }; override fun loadMissingMaps(line: List<GeoPoint>, activity: Activity) = vm.mapData.loadMissingMaps(line, activity)
}
