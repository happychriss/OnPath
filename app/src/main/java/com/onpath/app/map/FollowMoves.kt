package com.onpath.app.map

import com.onpath.app.debug.Problems
import com.onpath.app.domain.AppMode
import org.maplibre.android.location.modes.CameraMode
import org.maplibre.android.maps.MapLibreMap

/** The follow camera's own small moves in MapLibre – padding and zoom while it tracks the position – and their end. */
internal class FollowMoves(private val map: MapLibreMap) {
    /** Room above the dot while following (Navigate, walking direction up: the dot sits low). */
    fun pad(top: Double) {
        try { map.locationComponent.paddingWhileTracking(doubleArrayOf(0.0, top, 0.0, 0.0), 450L) } catch (e: Exception) {
            Problems.warn("map", "Map padding while following not set", e)
        }
    }

    /**
     * Navigate's start zoom, made sure (field A-019: after "Continue" the map kept Plan's 1 km zoom). MapLibre zooms in
     * setCameraMode only when tracking starts from none: from Plan's own following (same or another tracking mode) it
     * does not zoom at all, and a transition can be cancelled. So when the transition ends and the map still follows,
     * the missing zoom is animated while tracking ([com.onpath.app.domain.AppMode.zoomStill]).
     */
    fun ensureStartZoom(wanted: Double?) {
        try {
            val lc = map.locationComponent
            if (lc.cameraMode == CameraMode.NONE) return // a gesture or a fit ended following: the user's / app's view stays
            val z = AppMode.zoomStill(map.cameraPosition.zoom, wanted) ?: return
            lc.zoomWhileTracking(z, 600L)
        } catch (e: Exception) {
            Problems.warn("map", "Navigate start zoom not set", e)
        }
    }

    /**
     * The app's own move comes now: [pad] and [ensureStartZoom] run on in MapLibre after following ended, and each of their
     * frames sets the camera – that cancelled the fit on Navigate → Plan with the walking direction up (Pixel 7).
     * For moves that bring their own padding.
     */
    fun end() {
        try {
            map.locationComponent.cancelPaddingWhileTrackingAnimation()
            map.locationComponent.cancelZoomWhileTrackingAnimation()
        } catch (e: Exception) {
            Problems.warn("map", "Follow camera's padding / zoom animation not ended before the app's own move", e)
        }
    }
}
