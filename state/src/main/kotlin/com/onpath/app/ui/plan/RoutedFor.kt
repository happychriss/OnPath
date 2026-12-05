package com.onpath.app.ui.plan

import com.onpath.app.routing.GeoPoint
import com.onpath.app.routing.PlanResult
import com.onpath.app.routing.PlannedRoute

/**
 * The plan points the shown [route] was worked out for: the last plan result while no run is going and it is still the shown
 * route; else null. During a run the map keeps the route from before the edit (faded, [PlanRecalcState.begin]) – it belongs to
 * other points. Save (flow 6, 2026-12-05: new points were stored with the old plan's km and line) and the day sheet store a route
 * only for exactly these points.
 */
object RoutedFor {
    fun of(route: PlannedRoute?, result: PlanResult?, routing: Boolean): List<GeoPoint>? =
        route?.takeIf { !routing }?.let { r -> result?.takeIf { it.route.snapped === r.snapped && it.route.skipped === r.skipped }?.points }
}
