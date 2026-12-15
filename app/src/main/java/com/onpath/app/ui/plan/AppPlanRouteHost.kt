package com.onpath.app.ui.plan

import com.onpath.app.data.AppSettings
import com.onpath.app.domain.AppMode
import com.onpath.app.domain.plan.RouteRun
import com.onpath.app.routing.GeoPoint
import com.onpath.app.routing.PlannedRoute
import com.onpath.app.ui.UiEvent
import com.onpath.app.ui.AppViewModel

/** The app's [PlanRouteHost]: each member hands the call to the view model member the slice's old body called. */
class AppPlanRouteHost(private val vm: AppViewModel) : PlanRouteHost {
    override val settings: AppSettings get() = vm.settingsSlice.settings
    override var route: PlannedRoute?
        get() = vm.route
        set(v) { vm.route = v }
    override val routing: Boolean get() = vm.planRun.routing
    override val longRouteAsk: Double? get() = vm.planRun.longRouteAsk
    override val mode: AppMode get() = vm.tourSession.mode
    override val touring: Boolean get() = vm.recState.value != null
    override fun recalc() = vm.recalc()
    override fun routeEvent(e: RouteRun.Event) { vm.planRun.routeEvent(e) }
    override fun refreshTours() = vm.routesFlow.refreshTours()
    override fun clearShownNote() { vm.routesFlow.shown?.let { if (it.note != null) vm.routesFlow.shown = it.copy(note = null) } }
    override fun showWhole(points: List<GeoPoint>) { vm.map.followMe = false; vm.events += UiEvent.Fit(points) }
}
