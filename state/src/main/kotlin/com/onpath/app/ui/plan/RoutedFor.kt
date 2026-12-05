package com.onpath.app.ui.plan

import com.onpath.app.routing.Activity
import com.onpath.app.routing.GeoPoint
import com.onpath.app.routing.PlannedRoute

/**
 * A route as the plan run set it ([PlanRecalcState.routeOwner]), with what it was worked out for: [points], [activity], [sac].
 * [stored] = the saved route's stored line shown while the run routes again or while routing data is missing (the stand-in, set
 * only for exactly these points and this profile – RoutesSlice.loadStoredLine).
 */
class RouteOwner(val route: PlannedRoute, val points: List<GeoPoint>, val activity: Activity, val sac: Int, val stored: Boolean)

/**
 * The plan points the shown [route] was worked out for, else null (flow 6, 2026-12-05: new points were stored with the old plan's
 * km and line). During a run the map keeps the route from before the edit (faded, [PlanRecalcState.begin]) – it belongs to other
 * points, or (an activity / marked-trails change) to another profile: none while a run goes, except the stored line of a saved
 * route shown for exactly these points (captain 2026-12-05: a plan that IS this plan's keeps its numbers). Save, Los geht's and a
 * day's Save store a route only for exactly these points.
 */
object RoutedFor {
    fun of(route: PlannedRoute?, owner: RouteOwner?, routing: Boolean, activity: Activity, sac: Int): List<GeoPoint>? {
        val o = owner ?: return null
        if (route == null) return null
        // the same route, or a copy of it with another time (a pace change: PlanRouteSlice.retime → PlannedRoute.copy keeps the legs'
        // list; its `points` are a lazy of each copy, no identity)
        val same = o.route === route || (route.legs.isNotEmpty() && o.route.legs === route.legs)
        return o.points.takeIf { same && o.activity == activity && o.sac == sac && (!routing || o.stored) }
    }
}
