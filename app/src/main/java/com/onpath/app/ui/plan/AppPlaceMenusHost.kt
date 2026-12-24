package com.onpath.app.ui.plan

import com.onpath.app.domain.AppMode
import com.onpath.app.routing.Activity
import com.onpath.app.routing.GeoPoint
import com.onpath.app.routing.PlannedRoute
import com.onpath.app.routing.RouteCost
import com.onpath.app.search.Place
import com.onpath.app.ui.AppViewModel

/** The app's [PlaceMenusHost]: each member hands the call to the view model member the slice's old body called. */
class AppPlaceMenusHost(private val vm: AppViewModel) : PlaceMenusHost {
    override fun planMode(): Boolean = vm.tourSession.mode == AppMode.PLAN
    override fun touring(): Boolean = vm.recState.value != null
    override fun activity(): Activity = vm.planRoute.activity
    override fun sac(): Int = vm.planRoute.sac
    override fun capKm(): Double = RouteCost.CAPACITY_KM
    override fun route(): PlannedRoute? = vm.route
    override fun wayThereFrom(): GeoPoint? = vm.tourEdits.wayThereFrom()
    override fun routeIndexOf(place: Place): Int? = vm.routeIndexOf(place)
    override var searchMark: Place?
        get() = vm.searchFlow.searchMark
        set(v) { vm.searchFlow.searchMark = v }
    override var searchPlace: Place?
        get() = vm.searchFlow.searchPlace
        set(v) { vm.searchFlow.searchPlace = v }
    override suspend fun offlineIndex(): PlaceLookup {
        val index = vm.search.offlineIndex()
        return PlaceLookup { minLat, minLon, maxLat, maxLon, kinds -> index.placesIn(minLat, minLon, maxLat, maxLon, kinds) }
    }
}
