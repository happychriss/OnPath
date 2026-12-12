package com.onpath.app.ui.plan

import com.onpath.app.routing.Activity
import com.onpath.app.routing.GeoPoint
import com.onpath.app.routing.PlannedRoute

/**
 * What the route on the map was worked out for, set by the plan run TOGETHER with the route ([PlanRecalcState.routeOwner], its one
 * setter `show`): [points], [activity], [sac] and the marked-trails level [trails] (null = not known: the planner's scratch plan).
 * [stored] = the saved route's stored line shown while the run routes again or while routing data is missing (the stand-in, set
 * only for exactly these points and this profile – RoutesSlice.loadStoredLine).
 */
class RouteOwner(val points: List<GeoPoint>, val activity: Activity, val sac: Int, val stored: Boolean, val trails: Int? = null)

/**
 * The plan points the shown [route] was worked out for, else null (flow 6, 2026-12-05: new points were stored with the old plan's
 * km and line). Points and profile decide, never the identity of route objects or lists – identity was the gap twice (a pace copy;
 * donald's device: after „Plan computed again after routing data arrived“ the route shown was a new object of the same plan). During
 * a run after an edit the map keeps the route from before it (faded) – its owner names the old points: none. A profile change
 * (activity, T level, marked trails) runs again for the same points – the old route's owner names the old profile: none. A run for
 * the SAME points and profile (newer routing data or maps, a retry, the settling) leaves the route this plan's. The pace is no part
 * of it: it only gives the route a new time ([PlanRouteSlice.retime]). What the sheet shows as numbers for exactly these points is
 * what Save, Los geht's and a day's Save store.
 */
object RoutedFor {
    fun of(route: PlannedRoute?, owner: RouteOwner?, activity: Activity, sac: Int, trails: Int?): List<GeoPoint>? {
        if (route == null) return null
        val o = owner ?: return null
        return o.points.takeIf { sameProfile(o, activity, sac, trails) }
    }

    private fun sameProfile(o: RouteOwner, activity: Activity, sac: Int, trails: Int?) =
        o.activity == activity && o.sac == sac && (o.trails == null || trails == null || o.trails == trails)

    /**
     * Why the route shown is not this plan's [points] – the line Save and Los geht's write to Problems (the field's watch, captain
     * 2026-12-05). Null = it is this plan's. Never coordinates: counts, the first differing index and its distance in metres.
     */
    fun why(route: PlannedRoute?, owner: RouteOwner?, activity: Activity, sac: Int, trails: Int?, points: List<GeoPoint>): String? {
        if (route == null) return null
        val o = owner ?: return "no owner (no run set a route yet)"
        val reasons = ArrayList<String>()
        if (!sameProfile(o, activity, sac, trails)) reasons += "profile differs (owner ${o.activity.name} T${o.sac} trails ${o.trails}, now ${activity.name} T$sac trails $trails)"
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
