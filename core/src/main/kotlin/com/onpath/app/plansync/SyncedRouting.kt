package com.onpath.app.plansync

import com.onpath.app.data.Tour
import com.onpath.app.data.TourKind
import com.onpath.app.routing.GeoPoint
import com.onpath.app.routing.PlannedRoute
import com.onpath.app.routing.RouteCost

/**
 * A route from the browser is routed on the phone before it is stored (review routing M5): only a real route goes into
 * My routes and the backup. Without routing data there (a holiday region) the planner gives straight legs – ascent 0,
 * flat time – so the route keeps just its points and is routed when the data arrives or when it is opened. Pure.
 */
object SyncedRouting {
    fun storable(r: PlannedRoute): Boolean = r.error == null && r.legs.isNotEmpty() && r.legs.none { it.straight }

    /** The straight km of [points]: the sum of the straight lines between each point and the next. */
    fun straightKm(points: List<GeoPoint>): Double = (0 until (points.size - 1).coerceAtLeast(0)).sumOf { RouteCost.legKm(points, it) }

    /**
     * A planned route without days (a browser trip keeps its own rules, [RouteItems.browserTrip]) longer than the phone's
     * [RouteCost.PHONE_CAP_KM] – the sum of the straight lines between its points ([straightKm]): never routed whole in the
     * background, only when it is opened, after the long-route question over the whole route (field 2026-12-09, Pixel 7:
     * 2 936 km in ~200 short legs were routed twice unasked, 2 min 14 s and 1 min 13 s; captain variant A). App only: the
     * planner routes itself up to 1 500 km.
     */
    fun routedWhenOpened(t: Tour): Boolean = t.kind == TourKind.PLANNED && t.days == null && t.waypoints.size >= 2 &&
        straightKm(t.waypoints.map { GeoPoint(it.lat, it.lon) }) > RouteCost.PHONE_CAP_KM

    /** [routedWhenOpened] and not routed yet ([Tour.lineUnrouted]): My routes' card says „Wird beim Öffnen berechnet“. */
    fun waitsForOpen(t: Tour): Boolean = t.lineUnrouted && routedWhenOpened(t)
}
