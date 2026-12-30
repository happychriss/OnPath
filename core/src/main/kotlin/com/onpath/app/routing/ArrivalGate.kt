package com.onpath.app.routing

import com.onpath.app.data.Geo

/**
 * Decides when to ask "You have arrived" (pure, unit-tested). Rules on top of [RouteProgress.arrived]:
 * - The user must first have been [awayM] from the destination: a round trip starts at its end, and a stale
 *   last-known fix at the car park must not end the tour before the first step.
 * - Fixes worse than [maxAccuracyM] never trigger it (a cell-tower fix in a tunnel).
 * - Asked once; when the user declines and walks [awayM] away again, it can ask again on return.
 * - Never by being near the goal alone (owner, round trip and park loop: "Ziel erreicht" after 544 m / with
 *   54 m and a turn still to go): every point of the plan reached ([openStops] = 0) and the progress along the line in
 *   its last [END_M] (the progress, not a match – off the line the furthest progress counts).
 */
class ArrivalGate(
    private val awayM: Double = 150.0,
    private val maxAccuracyM: Double = 50.0,
) {
    companion object {
        /** The progress along the line must be within this of its end. */
        const val END_M = 50.0

        /** "There": this close to the goal or the line's end (the voice's bike rule, for the question and on foot too). */
        const val THERE_M = 15.0
        /** A turn is done from this close to it ([com.onpath.app.navigation.JunctionCues.PASSED_M]: the card goes on there too). */
        const val TURN_DONE_M = 5.0
        /** Gone past the goal: this much farther than the closest. */
        const val PASSED_M = 15.0
        /** In the zone this long without getting there: asked all the same. 50 m on foot take about 40 s. */
        const val WAIT_MS = 60_000L

        /** A fix this good is taken at its word; a worse one (noise ±20–45 m) must be closer by the excess. */
        const val CLEAN_ACCURACY_M = 10.0
        /** The arrival radius / end window never shrink below this, however poor the fix (still under [maxAccuracyM]). */
        const val MIN_REACH_M = 10.0

        /** How much closer than the clean radius [accuracyM] asks for (0 for a clean or unknown accuracy). */
        fun noiseM(accuracyM: Double?): Double = if (accuracyM == null) 0.0 else (accuracyM - CLEAN_ACCURACY_M).coerceAtLeast(0.0)
    }

    /**
     * The user has been [awayM] from a destination of this tour. Survives a new followed line ([newLine]) and a service
     * restart (the trip file): field S10 – the plan edited ~75 m before the goal gave a new line, the old
     * [reset] forgot "away", and as the rider never got 150 m from the goal again no arrival came at all.
     */
    var away = false
        private set
    private var asked = false

    /** Start over (a new tour). */
    fun reset() { away = false; asked = false; nearSinceMs = null }

    /**
     * A new followed line during the tour (plan edit, position → points ahead, Guide me, Undo): asked again for it, but
     * "been away" stays – the rider did not teleport to the goal; the line's own rules (every point reached, the progress
     * at its end) still hold.
     */
    fun newLine() { asked = false; nearSinceMs = null }

    /** [away] as the trip file kept it (service restart during the tour). */
    fun restoreAway(wasAway: Boolean) { if (wasAway) away = true }

    /** Since when the user is within the arrival zone without being at the goal yet; null = not in it. */
    private var nearSinceMs: Long? = null
    private var closestM = 0.0
    private var closestToGoM = 0.0

    /**
     * True exactly when the arrival question should be shown now: in the zone (within [RouteProgress.ARRIVAL_RADIUS_M] and
     * the line's last [END_M]) and then really there ([THERE_M] from the goal or the line's end), gone past it, or
     * [WAIT_MS] in the zone (a door the line does not reach) – so nothing that enters the zone is ever missed.
     * [lastTurnToEndM] = the line's last turn, metres before its end (null = none): "there" only once it is done – the
     * arrival ends the guidance, and that turn must be told before it (owner's field 2026-12-30: asked 49 m before the goal,
     * its last left never said).
     */
    fun onFix(position: GeoPoint?, destination: GeoPoint?, remainingAlongM: Double?, accuracyM: Double?, openStops: Int = 0,
              nowMs: Long = 0L, lastTurnToEndM: Double? = null): Boolean {
        if (position == null || destination == null) return false
        if (accuracyM != null && accuracyM > maxAccuracyM) return tick(nowMs)
        val d = Geo.distance(position, destination)
        if (nearSinceMs == null) {
            if (d > awayM) { away = true; asked = false; return false }
            if (!away || asked) return false
            // noisy fix (accuracy above CLEAN): both the distance and the progress window shrink by the excess, never below MIN_REACH_M
            val noise = noiseM(accuracyM)
            if (openStops > 0 || remainingAlongM == null || remainingAlongM > maxOf(END_M - noise, MIN_REACH_M)) return false
            if (d > maxOf(RouteProgress.ARRIVAL_RADIUS_M - noise, MIN_REACH_M)) return false
            if (!RouteProgress.arrived(position, destination, remainingAlongM)) return false
            nearSinceMs = nowMs; closestM = d; closestToGoM = remainingAlongM
        }
        val toGo = remainingAlongM ?: closestToGoM
        if (d <= closestM) { closestM = d; closestToGoM = toGo }
        // farther from the goal while the line gets no shorter: gone past it (a line bending round the block does get shorter)
        val passed = d > closestM + PASSED_M && toGo > closestToGoM - PASSED_M / 2
        val turnDone = lastTurnToEndM == null || toGo <= lastTurnToEndM + TURN_DONE_M
        return if ((turnDone && minOf(d, toGo) <= THERE_M) || passed) ask() else tick(nowMs)
    }

    /** The service's clock: [WAIT_MS] in the zone are up, also without another fix (GPS lost in the hut, phone put away). */
    fun tick(nowMs: Long): Boolean = nearSinceMs?.let { nowMs - it >= WAIT_MS } == true && ask()

    /** Paused or in Plan: the wait in the zone starts over with the next fix after it (no arrival at once on "Continue"). */
    fun hold() { nearSinceMs = null }

    private fun ask(): Boolean { nearSinceMs = null; asked = true; return true }
}
