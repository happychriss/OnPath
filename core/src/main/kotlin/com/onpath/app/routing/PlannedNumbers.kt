package com.onpath.app.routing

import com.onpath.app.data.Format
import com.onpath.app.data.Tour

/**
 * One number for one thing (captain 2026-12-06): see the fix commit. This first version keeps today's behaviour (the whole
 * line, cut to minutes) so the test "trip = tile = Σ days" fails first.
 */
object PlannedNumbers {
    data class Trip(val timeS: Double, val ascentM: Double)

    fun trip(days: List<TourDay>?, wholeTimeS: Double, wholeAscentM: Double): Trip = Trip(wholeTimeS, wholeAscentM)

    fun ofTour(t: Tour): Trip = Trip(t.durationS, t.ascentM)

    fun time(s: Double): String = Format.duration(s)

    fun shown(s: Double): String = Format.duration(s)
}
