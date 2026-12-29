package com.onpath.app.navigation

import com.onpath.app.data.Geo
import com.onpath.app.routing.GeoPoint

/**
 * The voice around the places where the line goes back the way it came ([Reversals]: a stop at the end of a spur). First
 * "Stopp 4 erreicht. Bitte umdrehen, dann gleich rechts.", then the turn behind it (owner). Used by [VoiceGuide] only.
 *
 * - A turn behind a turning back ahead is held until that is ridden ([holds]) – but only while it can still be said after
 *   it: 10 m behind it there is no time left, so its "now" is heard at the turning back itself. Every turn has its "now".
 * - The stop's sentence goes before that "now" ([first]); it is cut only when the turn could not be said after it.
 * - "Bitte umdrehen" is left out only for someone who has clearly turned back already ([fresh]: behind it on the line and
 *   riding another way than on the way in): then only "Stopp 4 erreicht." Standing or in doubt it is said.
 */
internal class TurnBacks {
    /** Where the line turns back (metres along it). */
    var at = DoubleArray(0)
        private set
    /** The heading on the way in to each of [at]. */
    private var bearingIn = DoubleArray(0)
    /** The turn (metres along the line) the stop's sentence named, and when that was said. */
    private var namedM: Double? = null
    private var namedMs = 0L

    fun load(line: List<GeoPoint>, cum: DoubleArray) {
        val back = if (line.size >= 3) Reversals.of(line, cum) else emptyList()
        at = DoubleArray(back.size) { cum[back[it]] }
        bearingIn = DoubleArray(back.size) { b ->
            val i = back[b]
            Geo.bearing(line[(i downTo 0).firstOrNull { cum[i] - cum[it] >= Reversals.ARM_M } ?: 0], line[i])
        }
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
    fun first(p: Phrase, nextTurnM: Double?): Boolean {
        val back = (p as? Phrase.StopReached)?.turnBackM ?: return false
        return nextTurnM == null || nextTurnM > back
    }

    /**
     * [p] as it is still true at [along]: a stop's "Bitte umdrehen" until that is done. The place on the line alone does not
     * tell (the way in and the way back lie on each other): only a heading away from the way in does, and only one that was
     * ridden – at [GoalSide.MOVING_MPS] or more, some metres behind it. Standing at the stop the heading is noise: said.
     */
    fun fresh(p: Phrase, along: Double?, headingDeg: Double?, speedMps: Double?): Phrase {
        val back = (p as? Phrase.StopReached)?.turnBackM ?: return p
        if (along == null || along < back + RIDDEN_M || headingDeg == null || speedMps == null || speedMps < GoalSide.MOVING_MPS) return p
        val inward = at.indexOfFirst { it == back }.let { if (it < 0) return p else bearingIn[it] }
        val well = along > back + DONE_M || p.then?.atM?.let { along > it } == true
        val turned = kotlin.math.abs(Geo.angleDiff(inward, headingDeg)) > (if (well) AWAY_DEG else BACK_DEG)
        return if (turned) p.copy(turnRound = false, then = null, turnBackM = null) else p
    }

    fun spoke(p: Phrase, nowMs: Long) {
        if (p is Phrase.StopReached && p.turnRound) { namedM = p.then?.atM; namedMs = nowMs }
    }

    private companion object {
        /** Turned back = at least this far behind the turning back, riding [BACK_DEG] or more another way than on the way in … */
        const val RIDDEN_M = 5.0
        const val BACK_DEG = 120.0
        /** … or, more than [DONE_M] behind it (there it may already go round the next corner), [AWAY_DEG]. */
        const val DONE_M = 10.0
        const val AWAY_DEG = 60.0
        /** "Stopp 4 erreicht. Bitte umdrehen, dann gleich rechts." takes this long. */
        const val SENTENCE_MS = 5_000L
    }
}
