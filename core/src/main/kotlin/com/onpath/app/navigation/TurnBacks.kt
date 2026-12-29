package com.onpath.app.navigation

import com.onpath.app.routing.GeoPoint

/**
 * The voice around the places where the line goes back the way it came ([Reversals]: a stop at the end of a spur). First
 * "Stopp 4 erreicht. Bitte umdrehen, dann gleich rechts.", then the turn behind it (owner). Used by [VoiceGuide] only.
 *
 * - A turn behind a turning back ahead is held until that is ridden ([holds]) – but only while it can still be said after
 *   it: 10 m behind it there is no time left, so its "now" is heard at the turning back itself. Every turn has its "now".
 * - The stop's sentence goes before that "now" ([first]); it is cut only when the turn could not be said after it.
 * - "Bitte umdrehen" is never said to someone who has turned back already ([fresh]): then only "Stopp 4 erreicht."
 */
internal class TurnBacks {
    /** Where the line turns back (metres along it). */
    var at = DoubleArray(0)
        private set
    /** The turn (metres along the line) the stop's sentence named, and when that was said. */
    private var namedM: Double? = null
    private var namedMs = 0L

    fun load(line: List<GeoPoint>, cum: DoubleArray) {
        at = if (line.size >= 3) Reversals.of(line, cum).map { cum[it] }.toDoubleArray() else DoubleArray(0)
        forget()
    }

    /** The line is ridden again ([VoiceGuide]'s rewind). */
    fun forget() { namedM = null }

    /** The turning back at a stop [stopM] along the line, or null. */
    fun near(stopM: Double): Double? = at.firstOrNull { kotlin.math.abs(it - stopM) < Reversals.SAME_M }

    /**
     * Must the turn at [turnM] wait? [heardM] = where the rider is when a word said now is heard, [roomM] = the way a turn
     * needs to be said in time at the next fix.
     */
    fun holds(along: Double, turnM: Double, heardM: Double, roomM: Double, nowMs: Long): Boolean {
        val named = turnM == namedM
        if (named && nowMs - namedMs < SENTENCE_MS && turnM - along >= roomM) return true
        val back = at.lastOrNull { it > along && it < turnM } ?: return false
        return named || turnM - back >= roomM || heardM < back
    }

    /** Is [p] a stop's "Bitte umdrehen" that goes before every turn's "now"? Not while a turn before it is still ahead ([nextTurnM]). */
    fun first(p: Phrase, along: Double, nextTurnM: Double?): Boolean {
        val back = (p as? Phrase.StopReached)?.turnBackM ?: return false
        return fresh(p, along) == p && (nextTurnM == null || nextTurnM > back)
    }

    /** [p] as it is still true at [along]: a stop's "Bitte umdrehen" only until that is ridden. */
    fun fresh(p: Phrase, along: Double?): Phrase {
        val back = (p as? Phrase.StopReached)?.turnBackM ?: return p
        val done = along != null && (along > back + DONE_M || p.then?.atM?.let { along > it } == true)
        return if (done) p.copy(turnRound = false, then = null, turnBackM = null) else p
    }

    fun spoke(p: Phrase, nowMs: Long) {
        if (p is Phrase.StopReached && p.turnRound) { namedM = p.then?.atM; namedMs = nowMs }
    }

    private companion object {
        /** This far past the turning back it is ridden (a stop beside the way counts only when moving away from it). */
        const val DONE_M = 10.0
        /** "Stopp 4 erreicht. Bitte umdrehen, dann gleich rechts." takes this long. */
        const val SENTENCE_MS = 5_000L
    }
}
