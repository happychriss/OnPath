package com.onpath.app.map

import android.graphics.PointF
import com.onpath.app.debug.Problems
import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.camera.CameraUpdate
import org.maplibre.android.gestures.StandardScaleGestureDetector
import org.maplibre.android.location.modes.CameraMode
import org.maplibre.android.maps.MapLibreMap
import kotlin.math.abs

/**
 * How the map glides and zooms on after the finger leaves it. MapLibre's own values stop it after about 0.3 s, and at once below
 * 1000 dp/s; an Android list glides about 0.75 s. The glide always starts at the finger's speed: a longer time only means
 * a longer way. The planner's twin is GLIDE in web/app/src/main.ts.
 *
 * After a pinch the map zooms on ([Pinch]), around the spot between the fingers. MapLibre's own way of doing so
 * cannot be tuned: nothing after a gentle pinch, up to 2.5 levels after a fast one. While following it stays MapLibre's.
 */
object MapGlide {
    /** The glide's shortest time; MapLibre adds the finger's speed (dp/s) / 10.5 to it. 1500 dp/s: 0.74 s, 312 dp. */
    const val BASE_MS = 600L

    /** Slower than this (dp/s) the finger was put down, not swiped: the map stays where it is. */
    const val FROM_DP_S = 150L

    /** While the map follows the position a glide also ends the following: only a real flick may, as MapLibre has it. */
    const val FROM_FOLLOWING_DP_S = 1000L

    /** The zoom after a pinch grows with the fingers' speed: from nothing in the short time to this many levels in the long one. */
    const val ZOOM_MOST = 1.0
    const val ZOOM_SHORT_MS = 300
    const val ZOOM_LONG_MS = 600

    /** The start of MapLibre's ease is this much steeper than its mean: a way of speed · time / 4 starts at the fingers' speed. */
    private const val EASE_START = 4

    /** The speed is taken over this last part of the pinch; both fingers leave within [LIFT_MS], else it was no swing. */
    private const val SPEED_MS = 100L
    private const val LIFT_MS = 150L

    fun setUp(map: MapLibreMap) {
        map.uiSettings.flingAnimationBaseTime = BASE_MS
        map.uiSettings.flingThreshold = FROM_DP_S
    }

    /** Before MapLibre gets the finger's lift: a drag has ended the following by now, a short nudge has not. */
    fun fingerLifts(map: MapLibreMap) {
        map.uiSettings.flingThreshold = if (following(map)) FROM_FOLLOWING_DP_S else FROM_DP_S
    }

    /** The speed (levels/s) that zooms on by [ZOOM_MOST] in [ZOOM_LONG_MS]; a faster pinch adds no more. */
    private const val ZOOM_FAST = ZOOM_MOST * EASE_START * 1000 / ZOOM_LONG_MS

    private fun zoomMs(speed: Double): Int =
        (ZOOM_SHORT_MS + (ZOOM_LONG_MS - ZOOM_SHORT_MS) * (abs(speed) / ZOOM_FAST).coerceAtMost(1.0)).toInt()

    /** The levels the map zooms on after a pinch that ended at [speed] levels/s (minus: zooming out). 2.5 levels/s: 0.26. */
    private fun zoomWay(speed: Double): Double =
        (speed * zoomMs(speed) / 1000 / EASE_START).coerceIn(-ZOOM_MOST, ZOOM_MOST)

    /** One map's pinch, from its scale listener; [lifted] after MapLibre handled the last finger's lift. */
    class Pinch(private val map: MapLibreMap) {
        private val seen = ArrayDeque<Pair<Long, Double>>() // event time, zoom
        private var mid: PointF? = null
        private var speed = 0.0 // levels/s
        private var endedAt = 0L

        fun begin(d: StandardScaleGestureDetector) {
            seen.clear(); mid = null
            // one finger (double tap and drag) stays MapLibre's too
            map.uiSettings.isScaleVelocityAnimationEnabled = d.pointersCount < 2 || following(map)
        }

        fun moved(d: StandardScaleGestureDetector) {
            seen.addLast(d.currentEvent.eventTime to map.zoom)
            while (seen.size > 2 && seen[1].first <= d.currentEvent.eventTime - SPEED_MS) seen.removeFirst()
            mid = if (d.pointersCount > 1) PointF(d.focalPoint.x, d.focalPoint.y) else null
        }

        /** Up to the lift, not to the last move: fingers held still before it have no speed left. */
        fun end(d: StandardScaleGestureDetector) {
            endedAt = d.currentEvent.eventTime
            val from = seen.firstOrNull() ?: return
            speed = (map.zoom - from.second) * 1000 / (d.currentEvent.eventTime - from.first).coerceAtLeast(1)
        }

        /** The last finger left at [upAt] (event time). True when the map zooms on now. */
        fun lifted(upAt: Long): Boolean {
            val at = mid ?: return false
            mid = null
            if (upAt - endedAt > LIFT_MS || following(map)) return false
            val to = (map.zoom + zoomWay(speed)).coerceIn(map.minZoomLevel, map.maxZoomLevel)
            val by = to - map.zoom
            if (abs(by) < 0.01) return false
            map.easeCamera(object : CameraUpdate {
                override fun getCameraPosition(maplibreMap: MapLibreMap): CameraPosition? {
                    val now = maplibreMap.cameraPosition
                    val c = maplibreMap.projection.toScreenLocation(now.target ?: return null)
                    // the spot between the fingers stays: the new middle is what now lies this much nearer to it
                    val k = Math.pow(2.0, -by).toFloat()
                    val target = maplibreMap.projection.fromScreenLocation(PointF(at.x + (c.x - at.x) * k, at.y + (c.y - at.y) * k))
                    return CameraPosition.Builder(now).target(target).zoom(to).build()
                }
            }, zoomMs(speed))
            return true
        }
    }

    private fun following(map: MapLibreMap): Boolean = try {
        val c = map.locationComponent
        c.isLocationComponentActivated && c.cameraMode != CameraMode.NONE
    } catch (e: Exception) {
        Problems.warn("map", "Camera mode not readable: a slow swipe does not glide", e)
        true
    }
}
