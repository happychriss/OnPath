package com.onpath.app.navigation

import com.onpath.app.routing.Activity

/**
 * How far away (straight line) the route's start may be for „Hinführen“ (Chriss 2026-11-29 14:18): 30 km on foot, 80 km for
 * every bike activity. Further = „Zu weit zum Hinführen“ and only „Ohne Route weiter“. Pure.
 */
object FarLead {
    const val HIKE_M = 30_000.0
    const val BIKE_M = 80_000.0
    fun maxM(activity: Activity): Double = if (activity == Activity.HIKE) HIKE_M else BIKE_M
}
