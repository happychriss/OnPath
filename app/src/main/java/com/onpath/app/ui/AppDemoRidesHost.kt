package com.onpath.app.ui

import com.onpath.app.data.Tour
import com.onpath.app.recording.RecState
import com.onpath.app.routing.Activity
import com.onpath.app.routing.PlannedRoute
import kotlinx.coroutines.flow.StateFlow

/** The app's [DemoRidesHost]: each member hands the call to the view model member the slice's old body called. */
class AppDemoRidesHost(private val vm: AppViewModel) : DemoRidesHost {
    override val route: PlannedRoute? get() = vm.route
    override val shown: ShownTrack? get() = vm.routesFlow.shown
    override val activity: Activity get() = vm.planRoute.activity
    override val recState: StateFlow<RecState?> get() = vm.recState
    override val tours: List<Tour> get() = vm.routes.tours
    override fun planFactors() = vm.planRoute.planFactors()
    override fun sayInfo(text: String, place: NoticePlace) = vm.notices.sayInfo(text, place)
    override fun sayError(text: String, place: NoticePlace) = vm.notices.sayError(text, place)
    override fun initialCamera() = vm.initialCamera()
}
