package com.onpath.app.domain

import com.onpath.app.recording.GpsStatus

/**
 * „Als Ziel“ from my position: which position a route may start from. Pure.
 */
object FromMe {
    const val MAX_AGE_MS = 120_000L
    const val APPROX_MAX_M = 300f
    /** The app's current fix as the tracker holds it: [provider] ("gps", "network", "fused"), accuracy, age. */
    data class Fix(val provider: String?, val hasAccuracy: Boolean, val accuracyM: Float, val ageMs: Long)

    /** A usable start: [approxM] = how approximate (±m) when it is no GPS fix, null = a GPS fix (as before). */
    data class Use(val approxM: Int?)

    /** The position a route may start from now, or null (none usable). */
    fun use(status: GpsStatus, fix: Fix?): Use? = when (status) {
        GpsStatus.NO_PERMISSION, GpsStatus.OFF, GpsStatus.SEARCHING -> null
        GpsStatus.WEAK, GpsStatus.GOOD -> if (fix != null) Use(null) else null
    }
}
