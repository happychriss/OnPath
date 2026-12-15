package com.onpath.app.ui.plan

import com.onpath.app.domain.AppMode
import com.onpath.app.domain.PlanStatus
import com.onpath.app.navigation.TourSplit
import com.onpath.app.recording.RecordingService
import com.onpath.app.routing.GeoPoint
import com.onpath.app.search.Place
import com.onpath.app.search.RouteNamer
import com.onpath.app.ui.AppViewModel

/** The app's [PlanEditHost]: each member hands the call to the view model member the slice's old body called. */
class AppPlanEditHost(private val vm: AppViewModel) : PlanEditHost {
    override fun cancelHoldMeasure(why: String) = vm.placeAdd.cancelHoldMeasure(why)
    override fun stopFollowingWhenMapTurns() { if (vm.tourSession.mode == AppMode.PLAN && vm.map.headingUp && vm.map.followMe) vm.map.followMe = false }
    override fun closePointMenu(why: String) = vm.placeMenus.closePointMenu(why)
    override fun clearFirstPointMenu() { vm.placeAdd.firstPointMenu = null }
    override fun clearHoldAddMenu() { vm.placeAdd.holdAddMenu = null }
    override fun clearHighlight() { vm.highlight = null }
    override fun removePin(why: String) = vm.placeMenus.removePin(why)
    override fun menuAction(what: String): Int? = vm.placeMenus.menuAction(what)
    override fun setRoutingSpot(spot: GeoPoint?) { vm.routingSpot = spot }
    override fun loadMapsForNewPoints(before: List<GeoPoint>) = vm.cellsForNewPoints(before, vm.plan.points)
    override fun keepAsDraft(why: String) = vm.save.keepAsDraft(why)
    override fun newPlan(before: List<GeoPoint>) = vm.planRoute.newPlan(before)
    override fun planStepped(before: List<GeoPoint>, now: List<GeoPoint>) = vm.planRoute.planStepped(before, now)
    override fun routeLine(): List<GeoPoint>? = vm.route?.points
    override fun recalc() = vm.recalc()
    override fun restoreActivity(c: PlanStatus.Cause.ActivityChange) = vm.restoreActivity(c)
    override fun planChanged() = vm.planRoute.planChanged()
    override fun myPosition(): GeoPoint? = vm.myPosition()
    override fun touring(): Boolean = vm.recState.value != null
    override fun following(): Boolean = vm.tourFollow.followLine != null
    override fun followIsTrack(): Boolean = vm.tourFollow.followIsTrack
    override fun followsLine(line: List<GeoPoint>): Boolean = vm.tourFollow.followLine == line
    override fun followFromPlan(): Boolean = vm.tourFollow.followFromPlan
    override fun splitOf(before: List<GeoPoint>, after: List<GeoPoint>): TourSplit.Outcome? = vm.tourEdits.splitOf(before, after)
    override fun sayNoDestination() = vm.sayEvent(RecordingService.SAY_NO_DESTINATION)
    override fun oneLeftGoesFromHere(before: List<GeoPoint>, mayEmpty: Boolean) = vm.tourEdits.oneLeftGoesFromHere(before, mayEmpty)
    override fun endGuidanceIfPlanEmpty() = vm.tourEdits.endGuidanceIfPlanEmpty()
    override fun clearFollow() = vm.tourFollow.clearFollow()
    override fun guidanceEndedByEmptyPlan() { vm.tourFollow.guidanceEndedByEmptyPlan = true }
    override fun stopName(p: GeoPoint): String? = vm.searchFlow.stopName(p)
    override suspend fun pointNames(): PointNames {
        val index = vm.search.offlineIndex()
        return PointNames { p ->
            RouteNamer.label(p, RouteNamer.placesNear(index, listOf(p)))
        }
    }
    override var searchMark: Place?
        get() = vm.searchFlow.searchMark
        set(v) { vm.searchFlow.searchMark = v }
}
