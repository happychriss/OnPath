package com.onpath.app.ui

import com.onpath.app.domain.AppMode
import com.onpath.app.routing.GeoPoint
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

/** The app's [SearchFlow.Host]: each member hands the call to the view model member the slice's old body called. */
class AppSearchHost(private val vm: AppViewModel) : SearchFlow.Host {
    override val mode: AppMode get() = vm.tourSession.mode
    override val startModeKnown: Boolean get() = vm.map.startModeKnown
    override val canEditMap: Boolean get() = vm.canEditMap
    override val mapOverlayOpen: Boolean get() = vm.placeMenus.mapOverlayOpen
    override val routesOpen: Boolean get() = vm.routes.open
    override val showSettings: Boolean get() = vm.settingsSlice.showSettings
    override val mapWaitSeen: Boolean get() = vm.mapWaitSeen
    override val waypoints: List<GeoPoint> get() = vm.plan.points
    override fun historyPoints(): Set<GeoPoint> = vm.plan.historyPoints()
    override fun enter(m: AppMode) = vm.tourSession.enter(m)
    override fun closeMapOverlays(why: String) = vm.placeMenus.closeMapOverlays(why)
    override fun backToMap() {
        vm.routes.open = false; vm.settingsSlice.showSettings = false
        vm.mapData.offlineResult = null; vm.planRoute.timeDetails = null; vm.planEdit.routeDetailsOpen = false
    }
    override fun closeShownTrack() { if (vm.routesFlow.shown != null) vm.routesFlow.closeShown() }
    override fun flyTo(at: GeoPoint, zoom: Double) {
        vm.map.followMe = false; vm.map.freeLookAt = null
        // an intended fly to a found place: the start camera must not jump back to a late first fix afterwards
        // (field 2026-11-07, S10: the far destination left the screen once its map had loaded)
        vm.map.startCameraDone = true; vm.map.userMovedMap = true
        vm.events += UiEvent.CenterOn(at, vm.map.zoomFor(at, zoom)) // farther away while its detailed map is missing (FarView)
    }
    override fun loadMapsFor(at: GeoPoint, name: String) = vm.mapData.placeSearched(at, name)
    override fun stopFollowing() { vm.map.followMe = false }
    override fun holdStartCamera() { vm.map.startCameraDone = true; vm.map.userMovedMap = true }
    override fun openPoiMenu(poi: com.onpath.app.poi.Poi) = vm.placeMenus.openPoiMenu(poi)
    override fun say(text: String, kind: NoticeKind, place: NoticePlace) = vm.notices.say(text, kind, place)
}

/** The user still sees a map wait: it loads, is drawn ([MapReadyHold]), or its window stands – no menu opens by itself meanwhile. */
internal val AppViewModel.mapWaitSeen: Boolean get() = with(mapData) { loadModalOpen || drawing || loadWindowShown }
