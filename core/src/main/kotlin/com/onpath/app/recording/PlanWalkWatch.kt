package com.onpath.app.recording

import com.onpath.app.data.Geo

/**
 * In Plan during a tour, walking on with the screen off (Chriss 2026-12-03 22:41–22:44, option a): the guidance is quiet in
 * Plan ([ModeQuiet]), so one who looked at the plan and walked on gets one reminder „Du bist unterwegs – zurück zur
 * Navigation?“ – like [PauseWatch]: the first good fix after entering Plan is the anchor, a good fix more than [MOVE_M] away
 * reminds once. Only with the screen off (with it on, the user looks at the app). Never goes back by itself; entering Plan
 * again or going back to Navigate is a new anchor ([reset]). Pure, unit-tested (`PlanWalkWatchTest`).
 */
class PlanWalkWatch {
    companion object {
        /** Walked this far from where Plan was entered → remind (as [PauseWatch.MOVE_M]). */
        const val MOVE_M = PauseWatch.MOVE_M
        /** Fixes worse than this are ignored (as [PauseWatch.MAX_ACCURACY_M]). */
        const val MAX_ACCURACY_M = PauseWatch.MAX_ACCURACY_M
    }

    private var anchorLat = Double.NaN
    private var anchorLon = Double.NaN
    var reminded = false; private set

    fun reset() { anchorLat = Double.NaN; anchorLon = Double.NaN; reminded = false }

    /** A fix while the app is in Plan during the tour; true exactly once when the walker has moved on with the screen off. */
    fun onFix(lat: Double, lon: Double, accuracyM: Double, screenOff: Boolean): Boolean {
        if (reminded || accuracyM.isNaN() || accuracyM > MAX_ACCURACY_M) return false
        if (anchorLat.isNaN()) { anchorLat = lat; anchorLon = lon; return false }
        if (!screenOff || Geo.distance(anchorLat, anchorLon, lat, lon) <= MOVE_M) return false
        reminded = true
        return true
    }
}
