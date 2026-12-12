package com.onpath.app.domain.tour

import com.onpath.app.navigation.NavKind
import com.onpath.app.navigation.NavSession

/**
 * Navigate's elevation profile shows the whole way, start to goal, with a mark where the walker is (Chriss 2026-12-12 –
 * like Komoot, Outdooractive, AllTrails: one sees what is done): the part behind pale, the part ahead in the steepness
 * colours, the plan's stops at their fixed places on the line, the goal's flag. The line is the one navigated now – a
 * multi-day trip's day, after a re-route the new line (its walked part is the old way up to the splice, [NavSession]).
 * Pure; the profile's paths are built once per line (ProfileCache), only the mark moves.
 */
object NavProfile {
    /** Metres done along the line of [totalM] when [remainingM] are left (never below 0, never past the end). */
    fun doneM(totalM: Double, remainingM: Double): Double = (totalM - remainingM).coerceIn(0.0, totalM.coerceAtLeast(0.0))

    /** The share of the line done (0..1) – where the mark stands and how far the pale part reaches. */
    fun doneShare(doneM: Double, totalM: Double): Float = if (totalM <= 0.0) 0f else (doneM / totalM).coerceIn(0.0, 1.0).toFloat()

    /** A plan stop on the whole profile: its place along the line, its map number, the goal. */
    data class Mark(val alongM: Double, val number: Int, val goal: Boolean)

    /**
     * The plan's stops on the whole line – reached and passed ones too (they stay where they are), never a left-out one
     * (not on the line any more) and never the start (the profile's left end); a followed track has none.
     */
    fun marks(s: NavSession): List<Mark> {
        if (s.kind != NavKind.PLAN || s.stops.isEmpty()) return emptyList()
        val at = NextStop.alongs(s)
        return s.stops.indices
            .filter { it !in s.skipped && (it > 0 || s.firstNumber > 1) }
            .mapNotNull { i -> at[i]?.let { Mark(it, s.numberOf(i), i == s.stops.lastIndex) } }
            .sortedBy { it.alongM }
    }
}
