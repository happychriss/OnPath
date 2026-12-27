package com.onpath.app.navigation

import com.onpath.app.recording.NET_MAX_ACCURACY_M
import com.onpath.app.recording.PointFilter
import com.onpath.app.recording.RecState

/**
 * A tour started indoors (owner: "at least take that as the start point – and still warn"). Until the recording
 * service's first usable GPS fix, Navigate stands on the app's own Wi-Fi / fused fix: the dot with its accuracy
 * circle, what is left, the turn card and the arrival clock count from it, and an amber line says it is approximate.
 *
 * What it never does (robust first): the fix never reaches the recording service (`tracksFix` in recording/RecordingService.kt)
 * – no track point, no off-route check, no re-route, no learned pace), and the arrival question is not asked on it.
 * Only until the first GPS fix: a later GPS gap (tunnel) is the normal "No GPS" line again. Pure.
 */
object Provisional {
    /** A fix older than this is no position to start from (the seed from an hour ago at home). */
    const val MAX_AGE_MS = 120_000L
    /** Wi-Fi accurate at least; a cell guess (km) is never a start point. */
    const val MAX_ACCURACY_M = NET_MAX_ACCURACY_M
    enum class Source { WIFI, WEAK_GPS }

    data class Fix(val source: Source, val accuracyM: Int)

    /**
     * The provisional position, or null (normal rules). [provider] / [hasAccuracy] / [accuracyM] / [ageMs] describe the
     * app's current fix. A GPS fix the service takes anyway (≤ [PointFilter.MAX_ACCURACY_M]) is never provisional –
     * it is the real thing a second later.
     */
    fun of(tourRunning: Boolean, paused: Boolean, serviceHadGps: Boolean,
           provider: String?, hasAccuracy: Boolean, accuracyM: Float, ageMs: Long): Fix? {
        if (!asksPosition(tourRunning, paused, serviceHadGps)) return null
        if (!hasAccuracy || accuracyM > MAX_ACCURACY_M || ageMs > MAX_AGE_MS) return null
        val gps = provider == "gps"
        if (gps && accuracyM <= PointFilter.MAX_ACCURACY_M) return null
        return Fix(if (gps) Source.WEAK_GPS else Source.WIFI, Math.round(accuracyM))
    }

    /**
     * Whether the app asks for a provisional (fused) position now: a running, not paused tour without a GPS fix yet.
     * Ends with the first GPS fix, a pause and the end of the tour (battery: never for the rest of the tour).
     */
    fun asksPosition(tourRunning: Boolean, paused: Boolean, serviceHadGps: Boolean): Boolean =
        tourRunning && !paused && !serviceHadGps

    /**
     * The service's state asks the location tracker for the fused position only on a CHANGE of [asksPosition] ([setWanted] true /
     * false): not on every state (a request that never stops, battery), and off again with the first GPS fix, a pause, the end.
     * Runs until [state] ends.
     */
    suspend fun follow(state: kotlinx.coroutines.flow.Flow<RecState?>, setWanted: (Boolean) -> Unit) {
        var asked = false
        state.collect { r ->
            val ask = asksPosition(r != null, r?.paused == true, r?.hadGpsFix == true)
            if (ask != asked) {
                asked = ask
                setWanted(ask)
            }
        }
    }

    /**
     * On the route: within the off-route distance [offRouteM], the same limit as with GPS ([OffRouteDetector.offDistance],
     * captain 2026-12-27). Else "not on route": no "to go", no turn from a far point of the line.
     */
    fun onRoute(offM: Double, fix: Fix, offRouteM: Double): Boolean = offM <= OffRouteDetector.offDistance(offRouteM, fix.accuracyM.toDouble())

    /** A fix good enough to count a distance from (the far start's number, [FarHint]), however old. */
    fun known(hasAccuracy: Boolean, accuracyM: Float): Boolean = hasAccuracy && accuracyM <= MAX_ACCURACY_M

    /** The arrival question is never asked on a provisional position (a ±40 m Wi-Fi fix passes the arrival gate). */
    fun arrivalCheck(fix: Fix?): Boolean = fix == null
}
