package com.onpath.app.ui.routes

import com.onpath.app.backup.Backups
import com.onpath.app.routing.Activity
import com.onpath.app.routing.GeoPoint
import com.onpath.app.routing.PlannedRoute
import com.onpath.app.ui.AppViewModel
import com.onpath.app.ui.NoticeKind
import com.onpath.app.ui.NoticePlace
import com.onpath.app.ui.plan.RoutedFor
import com.onpath.strings.*

/** The app's [SaveHost]: each member hands the call to the view model member the slice's old body called. */
class AppSaveHost(private val vm: AppViewModel) : SaveHost {
    override val route: PlannedRoute? get() = vm.route
    override val routedFor get() = RoutedFor.of(route, vm.planRecalc.routeOwner, vm.planRoute.activity, vm.planRoute.sac, vm.planRoute.trails)
    override fun routeNotThePlansWhy(points: List<GeoPoint>) = RoutedFor.why(route, vm.planRecalc.routeOwner, vm.planRoute.activity, vm.planRoute.sac, vm.planRoute.trails, points)
    override val activity: Activity get() = vm.planRoute.activity
    override val sac: Int get() = vm.planRoute.sac
    override val trails: Int get() = vm.planRoute.trails
    override fun stops(points: List<GeoPoint>) = vm.savedStops(points)
    override fun difficulty(route: PlannedRoute?, activity: Activity) = vm.planRoute.difficultyOf(route, activity)
    override fun days(points: List<GeoPoint>) = vm.multiDay.daysFor(points)
    override fun overwriteWhole(name: String, then: (() -> Unit)?) = vm.multiDay.overwriteWhole(name, then)
    override fun leavesTrip() = vm.multiDay.leavesTrip()
    override fun leavesTripNote() = vm.multiDay.leavesTripNote() ?: super.leavesTripNote()
    override suspend fun proposeName(points: List<GeoPoint>, route: PlannedRoute?) = vm.proposeName(points, route)
    override fun datedName() = vm.defaultName(Txt.s(Res.string.msg_name_route))
    override fun storeTimes(id: Long, route: PlannedRoute?, activity: Activity) = vm.planRoute.storePlanTimes(id, route, activity)
    override fun forgetTimes(id: Long) { vm.planRoute.plannedTimes.remove(id) }
    override fun copyTimes(from: Long, to: Long, distanceM: Double) { vm.planTimes.get(from, distanceM)?.let { vm.planTimes.put(to, distanceM, it) } }
    override fun tourChanged(id: Long) = Backups.tourChanged(vm.getApplication(), id)
    override fun syncChanged(why: String) = vm.sync.changed(why)
    override fun refreshTours() = vm.routesFlow.refreshTours()
    override fun saved(name: String?, id: Long, points: List<GeoPoint>?) = vm.tourFollow.setSaved(name, id, points)
    override fun shownRenamed(id: Long, name: String) { vm.routesFlow.shown?.let { if (it.tourId == id) vm.routesFlow.shown = it.copy(name = name) } }
    override fun say(text: String, kind: NoticeKind, place: NoticePlace) = vm.notices.say(text, kind, place)
}
