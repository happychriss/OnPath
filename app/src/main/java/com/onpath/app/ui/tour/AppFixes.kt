package com.onpath.app.ui.tour

import com.onpath.app.routing.GeoPoint
import com.onpath.app.ui.AppViewModel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.filterNotNull

/** The app's [Fixes]: the location tracker's fix as a point (its altitude only when it has one). */
class AppFixes(private val vm: AppViewModel) : Fixes {
    private fun point(loc: android.location.Location) = GeoPoint(loc.latitude, loc.longitude, if (loc.hasAltitude()) loc.altitude else null)
    override fun now(): GeoPoint? = vm.tracker.location.value?.let { point(it) }
    override suspend fun first(): GeoPoint = point(vm.tracker.location.filterNotNull().first())
}
