package com.onpath.app.ui.tour

import com.onpath.app.data.TourPlan
import com.onpath.app.rides.RideStore
import com.onpath.app.rides.TourDbRides
import com.onpath.app.ui.AppViewModel

/** The app's [TourRows]: what the tour pieces write into the tour database, over `TourDb`, every argument by name. */
class AppTourRows(private val vm: AppViewModel) : TourRows {
    override fun findActiveRecording() = vm.db.findActiveRecording()
    override fun updateActivity(id: Long, activity: String, sac: Int) = vm.db.updateActivity(tourId = id, activity = activity, sac = sac)
    override fun updateStats(id: Long, distance: Double, ascent: Double, descent: Double, duration: Double, state: String) =
        vm.db.updateStats(tourId = id, distance = distance, ascent = ascent, descent = descent, duration = duration, state = state)
    override fun setDeleted(id: Long, deletedMs: Long?) = vm.db.setDeleted(id = id, deletedMs = deletedMs)
    override fun setTourPlan(id: Long, plan: TourPlan) = vm.db.setTourPlan(tourId = id, plan = plan)
    override fun rides(): RideStore = TourDbRides(vm.db)
}
