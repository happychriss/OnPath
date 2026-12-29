package com.onpath.app.map

import com.onpath.app.debug.Problems
import org.maplibre.android.location.modes.CameraMode
import org.maplibre.android.maps.MapLibreMap

/**
 * How the map glides on after the finger leaves it. MapLibre's own values stop it after about 0.3 s, and at once below
 * 1000 dp/s; an Android list glides about 0.75 s. The glide always starts at the finger's speed: a longer time only means
 * a longer way. The planner's twin is GLIDE in web/app/src/main.ts.
 */
object MapGlide {
    /** The glide's shortest time; MapLibre adds the finger's speed (dp/s) / 10.5 to it. 1500 dp/s: 0.74 s, 312 dp. */
    const val BASE_MS = 600L

    /** Slower than this (dp/s) the finger was put down, not swiped: the map stays where it is. */
    const val FROM_DP_S = 150L

    /** While the map follows the position a glide also ends the following: only a real flick may, as MapLibre has it. */
    const val FROM_FOLLOWING_DP_S = 1000L

    fun setUp(map: MapLibreMap) {
        map.uiSettings.flingAnimationBaseTime = BASE_MS
        map.uiSettings.flingThreshold = FROM_DP_S
    }

    /** Before MapLibre gets the finger's lift: a drag has ended the following by now, a short nudge has not. */
    fun fingerLifts(map: MapLibreMap) {
        map.uiSettings.flingThreshold = if (following(map)) FROM_FOLLOWING_DP_S else FROM_DP_S
    }

    private fun following(map: MapLibreMap): Boolean = try {
        val c = map.locationComponent
        c.isLocationComponentActivated && c.cameraMode != CameraMode.NONE
    } catch (e: Exception) {
        Problems.warn("map", "Camera mode not readable: a slow swipe does not glide", e)
        true
    }
}
