package com.onpath.app.ui

import com.onpath.app.domain.AppMode
import com.onpath.app.routing.Activity
import com.onpath.app.routing.GeoPoint

/** The app's [MapViewHost]: each member hands the call to the view model member the slice's old body called. */
class AppMapViewHost(private val vm: AppViewModel) : MapViewHost {
    override val mode: AppMode get() = vm.tourSession.mode
    override val activity: Activity get() = vm.planRoute.activity
    override val headingUp: Boolean get() = vm.settingsSlice.settings.navHeadingUp
    override var navStartZoom: Double?
        get() = vm.tourSession.navStartZoom
        set(v) { vm.tourSession.navStartZoom = v }
    override val routePoints: List<GeoPoint>? get() = vm.route?.points
    override val waypoints: List<GeoPoint> get() = vm.plan.points
    override val shown: ShownTrack? get() = vm.routesFlow.shown
    override val followLine: List<GeoPoint>? get() = vm.tourFollow.followLine
    override val navOriginal: List<GeoPoint>? get() = vm.recState.value?.nav?.original
    override val touring: Boolean get() = vm.recState.value != null
    override val keepCameraUntilMs: Long get() = vm.searchFlow.keepCameraUntil
    override fun hasDetailedMap(p: GeoPoint): Boolean = vm.cells.hasDetailedMap(p)
    override fun highlight(at: GeoPoint?) { vm.highlight = at }
    override fun closeSpots() { vm.planRoute.spotsOpen = false }
    override fun spotLine(piece: List<GeoPoint>) { vm.planRoute.spotLine = piece }
    override fun appReturned(inPlan: Boolean) {
        vm.mapData.onReturn(inPlan = inPlan) // T3 in Plan: the next usable fix checks the own area
        vm.sync.request("back in the app")
    }
    override fun appLeft() { vm.mapData.onLeave() }
}
