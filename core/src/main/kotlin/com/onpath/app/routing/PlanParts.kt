package com.onpath.app.routing

// What a plan carries beside its points ([SharedPlan], written by [PlanCode]): the days, their limits, numbers and nights.

/** One day's numbers as the planner worked them out (whole metres and seconds). */
data class DayFacts(val distanceM: Int, val ascentM: Int, val descentM: Int, val timeS: Int)

/**
 * An open day end as it travels: the place [lat] / [lon] on the leg that starts at plan point [after] (a line that passes the
 * same place on two legs is told apart by it) – a place, never a distance or a time.
 */
data class OpenEnd(val after: Int, val lat: Double, val lon: Double)

/** Limits per day of a multi-day tour (owner: "Natürlich bleiben die Grenzen pro Tag"); null = no limit. */
data class DayLimits(val maxTimeMin: Int? = null, val maxAscentM: Int? = null) {
    val isNone: Boolean get() = maxTimeMin == null && maxAscentM == null

    companion object {
        val NONE = DayLimits()
    }
}

/**
 * A night mark on a plan point (owner, round 3 variant A): [hotel] null = Übernachtung (blue moon, the point
 * stays on the route), else Hotel (green bed: the point sits at the hotel, the route leads there).
 */
data class NightMark(val hotel: Hotel? = null) {
    val isHotel: Boolean get() = hotel != null

    companion object {
        val OVERNIGHT = NightMark()
    }
}

/** A booked hotel: its name and an address and / or a link (Google Maps, Booking) – the phone shows them. */
data class Hotel(val name: String? = null, val address: String? = null, val link: String? = null)
