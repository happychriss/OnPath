package com.onpath.app.routing

import com.onpath.app.data.Format
import com.onpath.app.data.Tour
import com.onpath.app.data.TourKind
import com.onpath.app.plansync.RouteItems
import com.onpath.app.time.TimeEstimate

/**
 * One number for one thing: a PLANNED time is rounded the same everywhere ([TimeEstimate.round]) and a
 * trip with days shows the SUM OF ITS SHOWN (rounded) day values, so the reader can add them up (13 + 16 = 29, never 30).
 * Without days it is the rounded whole line. Recorded / driven times are not planned: they keep [Format.duration] as is.
 * Pure; the phone's trip header, the tile in My routes and the day table's „Gesamt“ read it (the planner does the same by hand).
 */
object PlannedNumbers {
    /** A day's planned time as shown, seconds ([TimeEstimate.round]). */
    fun dayTimeS(s: Double): Double = TimeEstimate.round(s.coerceAtLeast(0.0))

    /** A day's ascent as shown, whole metres (like [DayTable.up]). */
    fun dayAscentM(m: Double): Double = Math.round(m.coerceAtLeast(0.0)).toDouble()

    /** A trip's time and ascent as shown (already rounded / summed – write them with [shown] and [Format.meters]). */
    data class Trip(val timeS: Double, val ascentM: Double)

    /** A trip of [days] (the sum of their shown values), or without days the rounded [wholeTimeS] / [wholeAscentM]. */
    fun trip(days: List<TourDay>?, wholeTimeS: Double, wholeAscentM: Double): Trip =
        if (days.isNullOrEmpty()) Trip(dayTimeS(wholeTimeS), dayAscentM(wholeAscentM))
        else Trip(days.sumOf { dayTimeS(it.timeS) }, days.sumOf { dayAscentM(it.ascentM) })

    /** The same for a trip whose days are the planner's numbers ([DayFacts], every day known); not all known = the whole line. */
    fun tripOfFacts(facts: List<DayFacts?>?, wholeTimeS: Double, wholeAscentM: Double): Trip =
        if (facts.isNullOrEmpty() || facts.any { it == null }) trip(null, wholeTimeS, wholeAscentM)
        else Trip(facts.sumOf { dayTimeS(it!!.timeS.toDouble()) }, facts.sumOf { dayAscentM(it!!.ascentM.toDouble()) })

    /**
     * Tour [t]'s time and ascent for its tile and preview: a planned trip whose days all have numbers ([RouteItems.shownFacts])
     * the sum of them; any other planned tour its rounded whole line; anything not planned (recorded, imported) as it is.
     * (A trip the phone routed itself keeps no per-day numbers in the tour: its whole line, rounded.)
     */
    fun ofTour(t: Tour): Trip =
        if (t.kind != TourKind.PLANNED) Trip(t.durationS, t.ascentM)
        else tripOfFacts(RouteItems.shownFacts(t), t.durationS, t.ascentM)

    /** A planned time as the app writes a time ([Format.duration]: „1 h 05 min“), rounded like every planned time. */
    fun time(s: Double): String = shown(dayTimeS(s))

    /** An already shown (rounded or summed) time in that same format – no second rounding (13 + 16 stays 29). */
    fun shown(s: Double): String = Format.duration(s + 1.0) // +1 s: whole minutes, never cut down by float noise
}
