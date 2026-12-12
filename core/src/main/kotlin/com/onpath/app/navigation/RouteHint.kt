package com.onpath.app.navigation

import com.onpath.app.routing.GeoPoint

/** Straight-line direction to the nearest route point ahead (arrow mode). [alongM]: metres past where the route was left; null = the way to the start. */
data class RouteHint(val distanceM: Double, val bearingDeg: Double, val target: GeoPoint, val alongM: Double? = null)
