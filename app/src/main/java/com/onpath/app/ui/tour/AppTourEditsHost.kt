package com.onpath.app.ui.tour

import com.onpath.app.domain.plan.RouteRun
import com.onpath.app.routing.GeoPoint
import com.onpath.app.routing.PlannedRoute
import com.onpath.app.ui.AppViewModel
import com.onpath.app.ui.PlanGps

/** The app's [TourEditsHost]: each member hands the call to the view model member the slice's old body called. */
class AppTourEditsHost(private val vm: AppViewModel) : TourEditsHost {
    override val route: PlannedRoute? get() = vm.route
    override fun replan() = vm.recalc()
    override fun mapsForNewPoints(before: List<GeoPoint>, after: List<GeoPoint>) = vm.cellsForNewPoints(before, after)
    override fun noPositionNote(note: PlanGps.Note, text: org.jetbrains.compose.resources.StringResource) = vm.map.noPositionForEdit(note, text)
    override fun placeName(p: GeoPoint): String? = vm.searchFlow.stopName(p)
    override fun newRouteName(prefix: String) = vm.defaultName(prefix)
    override fun routeRunEvent(e: RouteRun.Event) { vm.planRun.routeEvent(e) }
    override fun closeShownTrack() = vm.routesFlow.closeShown()
    override fun resumeNavigation() = vm.tourSession.continueNavigation()
}
