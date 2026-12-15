package com.onpath.app.ui.plan

import android.app.Application
import com.onpath.app.time.TourTimesStore
import com.onpath.app.ui.AppViewModel
import java.io.File

/** The app's [TimesStore]: the segments of the tour database and the stored model times. */
class AppTimesStore(private val vm: AppViewModel) : TimesStore {
    override fun loadSegments(id: Long) = vm.db.loadSegments(id)
    override fun planGroups(id: Long, distanceM: Double) = vm.planTimes.get(tourId = id, distanceM = distanceM)
    override fun putPlanGroups(id: Long, distanceM: Double, groups: DoubleArray) = vm.planTimes.put(tourId = id, distanceM = distanceM, groups = groups)
    override fun tourTimes(id: Long) =
        TourTimesStore(File(vm.getApplication<Application>().filesDir, TourTimesStore.FILE).path).get(id)
}
