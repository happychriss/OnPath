package com.onpath.app.navigation

import com.onpath.app.data.Geo
import com.onpath.app.routing.Activity
import com.onpath.app.routing.GeoPoint

/**
 * How far away (straight line) the route's start may be for „Hinführen“ (Chriss 2026-11-29 14:18): 30 km on foot, 80 km for
 * every bike activity. Further = „Zu weit zum Hinführen“ and only „Ohne Route weiter“. Pure.
 */
object FarLead {
    const val HIKE_M = 30_000.0
    const val BIKE_M = 80_000.0
    fun maxM(activity: Activity): Double = if (activity == Activity.HIKE) HIKE_M else BIKE_M

    /** The box on a provisional position has no question in the service yet; the service's own ids start at 1. */
    const val PROVISIONAL_ID = 0

    /**
     * „Zu weit zum Hinführen“ already on the Wi-Fi position (Chriss 2026-11-29 21:58): until the first GPS fix [fix] stands in
     * at [here]. Only when the start is too far even at the outer edge of its accuracy; nearer = the usual question with
     * GPS. Never reached, nothing else asked, not answered yet ([NavState.quiet]).
     */
    fun onProvisional(nav: NavState?, here: GeoPoint?, fix: Provisional.Fix?): NavPrompt.FarStart? {
        val s = nav?.session ?: return null
        if (here == null || fix == null || nav.prompt != null || nav.quiet || s.reached || s.rerouted) return null
        val start = s.original.firstOrNull() ?: return null
        val d = Geo.distance(here, start)
        val max = maxM(s.activity)
        return if (d - fix.accuracyM > max) NavPrompt.FarStart(PROVISIONAL_ID, d, Geo.bearing(here, start), maxM = max) else null
    }
}
