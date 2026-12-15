package com.onpath.app.ui.tour

import com.onpath.app.backup.Backups
import com.onpath.app.domain.plan.RouteRun
import com.onpath.app.routing.GeoPoint
import com.onpath.app.routing.PlannedRoute
import com.onpath.app.ui.AppViewModel
import com.onpath.app.ui.ShownTrack

/** The app's [TourFollowHost]: each member hands the call to the view model member the slice's old body called. */
class AppTourFollowHost(private val vm: AppViewModel) : TourFollowHost {
    override val route: PlannedRoute? get() = vm.route; override val routedFor get() = com.onpath.app.ui.plan.RoutedFor.of(route, vm.planRecalc.routeOwner, vm.planRoute.activity, vm.planRoute.sac, vm.planRoute.trails)
    override val shown: ShownTrack? get() = vm.routesFlow.shown
    override fun placeName(p: GeoPoint): String? = vm.searchFlow.stopName(p)
    override fun newRouteName(prefix: String) = vm.defaultName(prefix)
    override fun stopsAsSaved(pts: List<GeoPoint>) = vm.savedStops(pts)
    override fun savedTourUuid(id: Long): String? = vm.db.getTour(id)?.uuid?.takeIf { it.isNotEmpty() }
    override fun invalidateSplits() = vm.tourEdits.splitRequests.invalidate()
    override fun routeEvent(e: RouteRun.Event) { vm.planRun.routeEvent(e) }
    override fun tourChanged(id: Long) = Backups.tourChanged(vm.getApplication(), id)
    override fun followedDay() = vm.multiDay.followedDay() // a day of a multi-day route: the recorded tour remembers it
}
