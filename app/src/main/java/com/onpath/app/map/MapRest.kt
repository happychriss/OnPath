package com.onpath.app.map

import org.maplibre.android.maps.MapView

/**
 * Tells when what the map loaded last is drawn: it is idle, nothing more was asked for within [StillPicture.REST_MS] (a new style is
 * idle once before its tiles are asked for), and no flight runs or is about to ([moves]). A finished frame in between –
 * the position's dot glides – does not count. Main thread.
 */
internal class MapRest(private val view: MapView, private val moves: () -> Boolean, private val rests: () -> Unit) {
    private var looks = false
    /** A frame since the idle still missed something. */
    private var unfinished = false
    private val look = Runnable { looks = false; com.onpath.app.debug.Problems.trace("rest", "look unfinished=$unfinished moves=${moves()}"); if (!unfinished && !moves()) rests() }

    fun idle() {
        if (looks && !unfinished) return // idle after every step of the dot: the look comes all the same
        looks = true; unfinished = false
        com.onpath.app.debug.Problems.trace("rest", "idle")
        view.removeCallbacks(look)
        view.postDelayed(look, StillPicture.REST_MS)
    }

    fun frame(fully: Boolean) { if (!fully) unfinished = true }
}
