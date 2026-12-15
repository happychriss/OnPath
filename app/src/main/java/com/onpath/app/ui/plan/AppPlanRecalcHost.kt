package com.onpath.app.ui.plan

import com.onpath.app.domain.AppMode
import com.onpath.app.routing.GeoPoint
import com.onpath.app.routing.PlannedRoute
import com.onpath.app.ui.AppViewModel

/** The app's [PlanRecalcHost]: each member hands the call to the view model member the slice's old body called. */
class AppPlanRecalcHost(private val vm: AppViewModel) : PlanRecalcHost {
    override var route: PlannedRoute?
        get() = vm.route
        set(v) { vm.route = v }
    override var routeError: String?
        get() = vm.routeError
        set(v) { vm.routeError = v }
    override var highlight: GeoPoint?
        get() = vm.highlight
        set(v) { vm.highlight = v }
    override var planReach: com.onpath.app.routing.PlanReach?
        get() = vm.planReach
        set(v) { vm.planReach = v }
    override var planResult: com.onpath.app.routing.PlanResult?
        get() = vm.planResult
        set(v) { vm.planResult = v }
    override val mode: AppMode get() = vm.tourSession.mode
    override fun nameOfStop(p: GeoPoint): String? = vm.searchFlow.stopName(p)
    override val multiDayOverview: Boolean get() = vm.multiDay.overview
    override fun menuFollowsSnap(moves: Map<GeoPoint, GeoPoint>) = vm.placeMenus.followSnapped(moves)
    override fun checkRoutingDataFor(line: List<GeoPoint>) = vm.checkRoutingData(line)
}
