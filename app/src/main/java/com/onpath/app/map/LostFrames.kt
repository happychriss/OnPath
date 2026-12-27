package com.onpath.app.map

import android.os.Handler
import android.os.Looper
import com.onpath.app.debug.Problems
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapView

/**
 * A frame MapLibre started and never finished is asked for again. With OpenGL it takes an old GL error for „no memory“
 * (std::bad_alloc), drops the frame and asks for no other: the map keeps half a picture until somebody touches it
 * (maplibre-native issue 5114, open fix PR 4578; 13.7.1 and 13.8.1). Pixel 7, 2026-12-26: 9 of 15 first maps with our position
 * layer (useSpecializedLocationLayer), 0 of 15 without. The warning stays in the problem list. Goes when MapLibre has the fix.
 */
class LostFrames(private val mapView: MapView, private val map: MapLibreMap) {
    private val main = Handler(Looper.getMainLooper())
    private var open = false
    private var asked = 0
    private var toldAt = 0L

    private val check = Runnable {
        open = false
        if (asked >= MAX_ASKS) return@Runnable
        asked++
        val now = android.os.SystemClock.elapsedRealtime()
        if (toldAt == 0L || now - toldAt > TELL_MS) { toldAt = now; Problems.trace("map", "A map frame did not finish: asked for again") }
        try { map.triggerRepaint() } catch (e: Exception) { Problems.warn("map", "Repaint after a lost frame failed", e) }
    }
    private val started = MapView.OnWillStartRenderingFrameListener {
        if (!open) { open = true; main.postDelayed(check, WAIT_MS) }
    }
    private val finished = MapView.OnDidFinishRenderingFrameListener { _, _, _ -> open = false; asked = 0; main.removeCallbacks(check) }

    init {
        mapView.addOnWillStartRenderingFrameListener(started)
        mapView.addOnDidFinishRenderingFrameListener(finished)
    }

    fun end() {
        main.removeCallbacks(check)
        mapView.removeOnWillStartRenderingFrameListener(started)
        mapView.removeOnDidFinishRenderingFrameListener(finished)
    }

    private companion object {
        const val WAIT_MS = 500L
        /** In a row without a finished frame: a map in the background draws none. */
        const val MAX_ASKS = 3
        const val TELL_MS = 10_000L
    }
}
