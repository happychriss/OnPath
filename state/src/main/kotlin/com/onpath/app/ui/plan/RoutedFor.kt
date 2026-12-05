package com.onpath.app.ui.plan

import com.onpath.app.routing.Activity
import com.onpath.app.routing.GeoPoint
import com.onpath.app.routing.PlannedRoute

/**
 * A route as the plan run set it ([PlanRecalcState.routeOwner]), with what it was worked out for: [points], [activity], [sac] and the
 * marked-trails level [trails] (null = not known: the planner's scratch plan).
 * [stored] = the saved route's stored line shown while the run routes again or while routing data is missing (the stand-in, set
 * only for exactly these points and this profile – RoutesSlice.loadStoredLine).
 */
class RouteOwner(val route: PlannedRoute, val points: List<GeoPoint>, val activity: Activity, val sac: Int, val stored: Boolean, val trails: Int? = null)

/**
 * The plan points the shown [route] was worked out for, else null (flow 6, 2026-12-05: new points were stored with the old plan's
 * km and line). During a run the map keeps the route from before the edit (faded, [PlanRecalcState.begin]) – it belongs to other
 * points, or (an activity / T level / marked-trails change) to another profile: then none. A run for the SAME points and profile
 * (newer routing data or maps, a retry, the settling) does not make the route shown any less this plan's – it stays (captain
 * 2026-12-05, donald's chain on 5e2561505: a plan computed again after its routing data arrived was saved without numbers). What
 * the sheet shows as numbers for exactly these points is what Save, Los geht's and a day's Save store. The pace is no part of it: a
 * pace change only gives the route a new time (a copy, [PlanRouteSlice.retime]).
 */
object RoutedFor {
    fun of(route: PlannedRoute?, owner: RouteOwner?, activity: Activity, sac: Int, trails: Int?): List<GeoPoint>? {
        val o = owner ?: return null
        if (route == null) return null
        // the same route, or a copy of it with another time (a pace change: PlanRouteSlice.retime → PlannedRoute.copy keeps the legs'
        // list; its `points` are a lazy of each copy, no identity)
        val same = o.route === route || (route.legs.isNotEmpty() && o.route.legs === route.legs)
        return o.points.takeIf { same && o.activity == activity && o.sac == sac && (o.trails == null || trails == null || o.trails == trails) }
    }

    /**
     * Why [of] gives no points for the plan [points] although a route is shown – a line for Problems (diagnosis of donald's chain,
     * captain 2026-12-05: a plan computed again after its routing data arrived was saved without numbers). Null = it is this plan's.
     * Never coordinates: counts, the first differing index and its distance in metres.
     */
    fun why(route: PlannedRoute?, owner: RouteOwner?, routing: Boolean, activity: Activity, sac: Int, points: List<GeoPoint>): String? {
        if (route == null) return null
        val o = owner ?: return "no owner (no run set a route yet)"
        val sameObject = o.route === route
        val sameLegs = route.legs.isNotEmpty() && o.route.legs === route.legs
        val reasons = ArrayList<String>()
        if (!sameObject && !sameLegs) reasons += "not the owner's route (neither the object nor its legs list; owner ${o.route.legs.size} legs " +
            "${Math.round(o.route.distanceM)} m, shown ${route.legs.size} legs ${Math.round(route.distanceM)} m)"
        if (o.activity != activity || o.sac != sac) reasons += "profile differs (owner ${o.activity.name} T${o.sac}, now ${activity.name} T$sac)"
        if (routing && !o.stored) reasons += "a run is going"
        if (o.points != points) {
            val i = (0 until minOf(o.points.size, points.size)).firstOrNull { o.points[it] != points[it] }
            reasons += "points differ (owner ${o.points.size}, plan ${points.size}" + (i?.let { k ->
                val same = o.points[k].lat == points[k].lat && o.points[k].lon == points[k].lon
                ", first at ${k + 1}: " + if (same) "same place, other fields" else "${Math.round(metres(o.points[k], points[k]))} m apart"
            } ?: "") + ")"
        }
        return reasons.takeIf { it.isNotEmpty() }?.joinToString("; ")
    }

    private fun metres(a: GeoPoint, b: GeoPoint): Double {
        val r = 6_371_000.0
        val dLat = Math.toRadians(b.lat - a.lat); val dLon = Math.toRadians(b.lon - a.lon)
        val h = Math.sin(dLat / 2).let { it * it } + Math.cos(Math.toRadians(a.lat)) * Math.cos(Math.toRadians(b.lat)) * Math.sin(dLon / 2).let { it * it }
        return 2 * r * Math.asin(Math.sqrt(h))
    }
}
