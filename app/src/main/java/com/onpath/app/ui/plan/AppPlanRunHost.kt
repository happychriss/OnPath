package com.onpath.app.ui.plan

import com.onpath.app.domain.NotRouted
import com.onpath.app.routing.GeoPoint
import com.onpath.app.ui.LongLegs
import com.onpath.app.ui.AppViewModel

/** The app's [PlanRunHost]: each member hands the call to the view model member the slice's old body called. */
class AppPlanRunHost(private val vm: AppViewModel) : PlanRunHost {
    override fun points(): List<GeoPoint> = vm.plan.points.toList()
    override fun clearRoute() { vm.route = null; vm.routeError = null }
    override fun noCorridor() = vm.mapData.corridorFollowsPlan(null)
    override fun loadDeferredMaps(before: List<GeoPoint>) = vm.cellsForNewPoints(before, vm.plan.points)
    override fun recalc() = vm.recalc()
    override fun cancelRun(why: NotRouted) = vm.planEdit.cancelRun(why)
    override fun longAsked(ask: com.onpath.app.routing.LongAsk) = LongLegs.asked(ask, vm.planPointRows(), vm.plan.points.size, vm.planEdit.farNewPoint(ask))
}
