package com.onpath.app.ui.plan

import com.onpath.app.domain.AppMode
import com.onpath.app.routing.Activity
import com.onpath.app.routing.GeoPoint
import com.onpath.app.ui.AppViewModel

/** The app's [PlaceAddHost]: each member hands the call to the view model member the slice's old body called. */
class AppPlaceAddHost(private val vm: AppViewModel) : PlaceAddHost {
    override fun closeMapOverlays(why: String) = vm.placeMenus.closeMapOverlays(why)
    override fun openPointMenu(index: Int, via: String) = vm.placeMenus.openPointMenu(index, via = via)
    override fun closePlaceCard() = vm.placeMenus.closePlaceCard()
    override fun planMode(): Boolean = vm.tourSession.mode == AppMode.PLAN
    override fun canEditMap(): Boolean = vm.canEditMap
    override fun activity(): Activity = vm.planRoute.activity
    override fun sac(): Int = vm.planRoute.sac
    override fun routeLine(): List<GeoPoint>? = vm.route?.points
    override fun touring(): Boolean = vm.recState.value != null
    override fun myPosition(): GeoPoint? = vm.myPosition()
    override fun tourPassed(plan: List<GeoPoint>): Set<Int> = vm.tourEdits.tourPassed(plan)
    override fun followLine(): List<GeoPoint>? = vm.tourFollow.followLine
    override fun wayThereFrom(): GeoPoint? = vm.tourEdits.wayThereFrom()
    override fun fromMeStart(): com.onpath.app.domain.FromMe.Start? = vm.tracker.fromMeStart()
    override fun searchMark(): com.onpath.app.search.Place? = vm.searchFlow.searchMark
    override fun takePin(lat: Double, lon: Double): com.onpath.app.search.Place? = vm.takePin(lat, lon)
    override fun isCandidate(poi: com.onpath.app.poi.Poi): Boolean = vm.searchFlow.isCandidate(poi)
    override fun rememberPlaceName(p: GeoPoint, name: String) = vm.searchFlow.rememberPlaceName(p, name)
    override fun rememberPoiKind(p: GeoPoint, kind: String?) = vm.placeMenus.rememberPoiKind(p, kind)
    override fun stopIndexAt(lat: Double, lon: Double): Int = vm.plan.points.indexOfFirst { vm.sameSpot(it, lat, lon) }
    override fun routeIndexOf(place: com.onpath.app.search.Place): Int? = vm.routeIndexOf(place)
}
