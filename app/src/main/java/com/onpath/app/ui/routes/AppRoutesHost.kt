package com.onpath.app.ui.routes

import com.onpath.app.backup.Backups
import com.onpath.app.data.RoutingTiles
import com.onpath.app.data.Tour
import com.onpath.app.domain.AppMode
import com.onpath.app.domain.plan.RouteRun
import com.onpath.app.gpx.GpxFile
import com.onpath.app.routing.Activity
import com.onpath.app.routing.GeoPoint
import com.onpath.app.routing.PlannedRoute
import com.onpath.app.routing.StoredLine
import com.onpath.app.ui.AppViewModel
import com.onpath.app.ui.NoticeKind
import com.onpath.app.ui.NoticePlace
import com.onpath.app.ui.plan.PlanRecalcSlice
import com.onpath.app.ui.plan.RoutedFor

/** The app's [RoutesHost]: each member hands the call to the view model member the slices' old body called. */
class AppRoutesHost(private val vm: AppViewModel) : RoutesHost {
    override val touring: Boolean get() = vm.recState.value != null
    override val routingDataLoading get() = vm.mapData.routingLoading
    override val recordingTourId: Long? get() = vm.recState.value?.tourId
    override val mode: AppMode get() = vm.tourSession.mode
    override fun enterMode(m: AppMode) = vm.tourSession.enter(m)
    override fun syncMarkSeen(t: Tour) = vm.syncMarkSeen(t)
    override fun rememberActivity(a: Activity) { vm.prefs.activity = a }
    override fun rememberSac(level: Int) { vm.prefs.sac = level }
    override fun loadedOnTheWay(on: Boolean) { vm.tourEdits.loadedOnTheWay = on }
    override fun routeEvent(e: RouteRun.Event) { vm.planRun.routeEvent(e) }
    override fun change(block: MutableList<GeoPoint>.() -> Unit) = vm.planEdit.change(block)
    override fun rememberPlaceName(p: GeoPoint, name: String) = vm.searchFlow.rememberPlaceName(p, name)
    override fun saved(name: String?, id: Long, points: List<GeoPoint>?) = vm.tourFollow.setSaved(name, id, points)
    override fun opened(t: Tour, pts: List<GeoPoint>) = vm.multiDay.opened(t, pts)
    override fun openDays(t: Tour) { vm.routesGo.openRoutes(); vm.dayPick.open(t) } // a trip opens as its day sheet
    override fun routeSavedPlan(id: Long) = vm.syncedRouting.routeSyncedPlans(listOf(id), routed = vm.dayPick::routed)
    override fun syncRoutingCheck(t: Tour, pts: List<GeoPoint>) = vm.syncedRouting.syncRoutingCheck(t, pts)
    override fun standIn(pts: List<GeoPoint>, act: Activity, level: Int, preview: StoredLine.Preview) {
        vm.planRecalc.standIn = PlanRecalcSlice.StandIn(pts, act, level, preview)
    }
    override fun withMaps(t: Tour) = vm.multiDay.withMaps(t)
    override fun kickThumbs() = vm.pictures.kickThumbs()
    override fun clearHighlight() { vm.highlight = null }
    override fun followShownNow() = vm.tourEdits.followShownNow()
    override fun ensureRoutingData(parts: List<String>) = vm.mapData.routingData.ensure(parts)
    override fun routingParts(track: List<GeoPoint>, act: Activity) = RoutingTiles.forLine(track, act)
    override fun tourChanged(id: Long) = Backups.tourChanged(vm.getApplication(), id)
    override fun syncForget(uuid: String) { vm.sync.files.marks.remove(uuid) }
    override fun syncChanged(why: String) = vm.sync.changed(why)
    override val route: PlannedRoute? get() = vm.route
    override val routedFor get() = RoutedFor.of(route, vm.planRecalc.routeOwner, vm.planRoute.activity, vm.planRoute.sac, vm.planRoute.trails) // Save stores the route only for its points
    override val routing: Boolean get() = vm.planRun.routing
    override val followIsTrack: Boolean get() = vm.tourFollow.followIsTrack
    override fun undoStep() = vm.planEdit.undoStep()
    override fun continueNavigation() = vm.tourSession.continueNavigation()
    override suspend fun share(name: String, gpx: () -> GpxFile) = vm.share(name, gpx)
    override fun stopName(p: GeoPoint) = vm.searchFlow.stopName(p)
    override fun holdCameraForSharedPlace() = vm.searchFlow.holdCameraForSharedPlace()
    override var followMe: Boolean
        get() = vm.map.followMe
        set(v) { vm.map.followMe = v }
    override var freeLookAt: GeoPoint?
        get() = vm.map.freeLookAt
        set(v) { vm.map.freeLookAt = v }
    override fun say(text: String, kind: NoticeKind, place: NoticePlace) = vm.notices.say(text, kind, place)
}
