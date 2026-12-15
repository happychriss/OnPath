package com.onpath.app.ui.tour

import com.onpath.app.domain.AppMode
import com.onpath.app.domain.plan.RouteRun
import com.onpath.app.ui.AppViewModel

/** The app's [ActivityCheckHost]: each member hands the call to the view model member the slice's old body called. */
class AppActivityCheckHost(private val vm: AppViewModel) : ActivityCheckHost {
    override val mode: AppMode get() = vm.tourSession.mode
    override fun enterNavigate() = vm.tourSession.enter(AppMode.NAVIGATE)
    override val followFromPlan: Boolean get() = vm.tourFollow.followFromPlan
    override val planPoints: Int get() = vm.plan.points.size
    override fun routeEvent(e: RouteRun.Event) { vm.planRun.routeEvent(e) }
    override fun rememberSac(level: Int) { vm.prefs.sac = level }
}
