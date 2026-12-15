package com.onpath.app.ui

import com.onpath.app.routing.GeoPoint

/** The app's [Camera]: a fit / centre / pan is an event the map screen takes. */
class AppCamera(private val vm: AppViewModel) : Camera {
    override fun fit(points: List<GeoPoint>) { vm.events += UiEvent.Fit(points) }
    override fun centerOn(point: GeoPoint, zoom: Double) { vm.events += UiEvent.CenterOn(point, zoom) }
    override fun panTo(point: GeoPoint) { vm.events += UiEvent.PanTo(point) }
}
