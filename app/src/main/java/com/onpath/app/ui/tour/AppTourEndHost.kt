package com.onpath.app.ui.tour

import com.onpath.app.backup.Backups
import com.onpath.app.data.Tour
import com.onpath.app.domain.AppMode
import com.onpath.app.routing.Activity
import com.onpath.app.ui.AppViewModel
import com.onpath.app.ui.PlanSize

/** The app's [TourEndHost]: each member hands the call to the view model member the slice's old body called. */
class AppTourEndHost(private val vm: AppViewModel) : TourEndHost {
    override val activity: Activity get() = vm.planRoute.activity
    override fun activityOrNull(name: String?): Activity? = vm.planRoute.activityOrNull(name)
    override fun tourTimes(t: Tour): com.onpath.app.time.TourTimes? = vm.planRoute.tourTimes(t)
    override fun nameRecordedTour(t: Tour) = vm.nameRecordedTour(t)
    override fun refreshTours() = vm.routesFlow.refreshTours()
    override fun clearFollow() = vm.tourFollow.clearFollow()
    override fun enterMode(m: AppMode) = vm.tourSession.enter(m)
    override fun endGuidanceFlag() { vm.tourFollow.guidanceEndedByEmptyPlan = false }
    override fun kickThumbs() = vm.pictures.kickThumbs()
    override fun demoEndedWithTour() { if (com.onpath.app.recording.DemoLocation.endWithTour()) vm.demo.navSimLine = null }
    override fun tourChanged(id: Long) = Backups.tourChanged(vm.getApplication(), id)
    override fun clearInterruptedNote() = vm.clearInterruptedNote()
    override val planPoints: Int get() = vm.plan.points.size; override val planPointList get() = vm.plan.points.toList()
    override fun clearPlan(keepDraft: Boolean) = if (keepDraft) vm.planEdit.clearPlan() else vm.planEdit.clearPlanKeptByTour()
    override var routeBackAsk: Boolean
        get() = vm.planEdit.routeBackAsk
        set(v) { vm.planEdit.routeBackAsk = v }
    override var planSize: PlanSize
        get() = vm.planEdit.planSize
        set(v) { vm.planEdit.planSize = v }
    override val shownTourId: Long? get() = vm.routesFlow.shown?.tourId
    override fun reopenShownTour(t: Tour) = vm.openTour(t)
}
