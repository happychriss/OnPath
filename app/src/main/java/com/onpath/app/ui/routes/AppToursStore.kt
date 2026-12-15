package com.onpath.app.ui.routes

import android.app.Application
import com.onpath.app.data.TourKind
import com.onpath.app.time.TourTimesStore
import com.onpath.app.ui.AppViewModel
import java.io.File

/**
 * The app's [ToursStore]: the tour database behind Save, My routes and the multi-day slice (the one store they share).
 * The database and the files directory are read from the view model at each call.
 */
class AppToursStore(private val vm: AppViewModel) : ToursStore {
    override fun getTour(id: Long) = vm.db.getTour(id)
    override fun loadSegments(id: Long) = vm.db.loadSegments(id)
    override fun insertPlanned(name: String, row: PlannedRow) =
        vm.db.insertTour(kind = TourKind.PLANNED, name = name, activity = row.activity, sac = row.sac,
            distance = row.distanceM, ascent = row.ascentM, descent = row.descentM, duration = row.durationS,
            segments = row.segments, waypoints = row.stops, pinned = row.pins, difficulty = row.difficulty, days = row.days, anchors = row.anchors, trails = row.trails)
    override fun replacePlanned(id: Long, row: PlannedRow) =
        vm.db.replacePlanned(id = id, activity = row.activity, sac = row.sac,
            distance = row.distanceM, ascent = row.ascentM, descent = row.descentM, duration = row.durationS,
            segments = row.segments, waypoints = row.stops, pinned = row.pins, difficulty = row.difficulty, days = row.days, anchors = row.anchors, trails = row.trails)
    override fun rename(id: Long, name: String) = vm.db.rename(id, name)
    override fun setFavourite(id: Long, favourite: Boolean) = vm.db.setFavourite(id, favourite)
    override fun planPoints(id: Long) = vm.db.planPoints(id)
    override fun listTours() = vm.db.listTours()
    override fun getTourPlan(id: Long) = vm.db.getTourPlan(id)
    override fun tourTimes() =
        TourTimesStore(File(vm.getApplication<Application>().filesDir, TourTimesStore.FILE).path).all()
}
