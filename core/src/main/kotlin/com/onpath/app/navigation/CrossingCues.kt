package com.onpath.app.navigation

import com.onpath.app.routing.GeoPoint
import com.onpath.app.routing.JunctionShape
import kotlin.math.abs

/**
 * The crossing announcement (captain 2026-12-09, backlog "Junction announcement on the bike"; Developer tools →
 * „Kreuzungen ansagen“, on by default since Chriss 2026-12-10): voice only – nothing vibrates, no turn card, no lock screen line.
 *
 * - Bike: "Kreuzung überqueren, dann noch 2 Kilometer weiter." where the route goes straight across a road at least as
 *   important as its own ([crossing]) – the distance to the next turn said (or to the goal).
 * - On foot: "Geradeaus." at a lone side branch ([branch], no other junction within [LONE_M]) when the last sentence
 *   is at least [HIKE_AFTER_M] back (the doubt "should I turn here?"; dense town junctions drop out by themselves).
 * - Never within [QUIET_M] of a turn that is said (before or after it).
 *
 * The junctions are BRouter's own hints on the line ([GeoPoint.shape]): its turn hints the voice keeps quiet and its
 * "continue" hints (cmd C – a node where the route goes straight on although a bigger road or a straighter way is there;
 * [com.onpath.app.routing.JunctionCue.apply] keeps their ways, without a turn). A crossing BRouter gives no hint for at
 * all (a crossing of an equal street, nothing bigger there) is not seen – that needs the router patch
 * (`OsmTrack.detourMap`, backlog item).
 */
object CrossingCues {
    /** The route goes on within this of straight on. */
    const val STRAIGHT_DEG = 30f
    /** A way off to the side: between these angles (either side). */
    const val SIDE_MIN_DEG = 45f
    const val SIDE_MAX_DEG = 135f
    /** No crossing / "Geradeaus" this close to a turn that is said (before and after it). */
    const val QUIET_M = 100.0
    /** On foot: "Geradeaus" only this far after the last sentence. */
    const val HIKE_AFTER_M = 300.0
    /** On foot: a branch is lone when no other junction of the line is this close. */
    const val LONE_M = 50.0
    /** The bike profiles' class from which a way is a street (residential / service / cycleway 6, [CueRule.bikeKind] 2). */
    const val STREET_PRIO = 5

    /**
     * The bike's crossing: straight on, and a road off to both sides at least as important as the one ridden (its class
     * ≥ the class the route comes on, never a footway / path / track). One side is enough when that road is a oneway –
     * BRouter gives the arm against us apart ([JunctionShape.against]) – so: an important arm on one side and any arm, or that
     * same road's arm against us (a divided road's carriageway, Chriss 2026-12-10), on the other. A T-junction never counts.
     */
    fun crossing(s: JunctionShape): Boolean {
        if (abs(s.angle) > STRAIGHT_DEG) return false
        val own = maxOf(s.inPrio, s.outPrio)
        val big = s.others.filter { side(it.angle) != 0 && it.prio >= own && it.prio >= STREET_PRIO }
        if (big.isEmpty()) return false
        return big.any { b ->
            s.others.any { side(it.angle) == -side(b.angle) && it.prio >= STREET_PRIO } ||
                // a divided road (Chriss 2026-12-10): the same road's arm against us opposite – its carriageway is crossed
                s.against.any { side(it.angle) == -side(b.angle) && it.prio == b.prio }
        }
    }

    /** On foot: straight on, and a way branches off to a side. */
    fun branch(s: JunctionShape): Boolean = abs(s.angle) <= STRAIGHT_DEG && s.others.any { side(it.angle) != 0 }

    /** −1 left, 1 right, 0 neither (ahead / behind). */
    private fun side(a: Float): Int = when {
        a <= -SIDE_MIN_DEG && a >= -SIDE_MAX_DEG -> -1
        a >= SIDE_MIN_DEG && a <= SIDE_MAX_DEG -> 1
        else -> 0
    }

    /**
     * Where the voice may say a crossing (bike) or "Geradeaus" (on foot): metres along [line] ([cum] its metres), the
     * turns said at [saidAt] (metres, sorted). The hints the voice says as a turn are in [saidAt] and never a spot.
     */
    fun spots(line: List<GeoPoint>, cum: DoubleArray, saidAt: DoubleArray, bike: Boolean): DoubleArray {
        val shaped = line.indices.filter { line[it].shape != null }
        val out = ArrayList<Double>()
        for (i in shaped) {
            val at = cum[i]
            val s = line[i].shape!!
            if (saidAt.any { abs(it - at) < QUIET_M }) continue
            if (bike) {
                if (!crossing(s)) continue
            } else {
                if (!branch(s)) continue
                if (shaped.any { it != i && abs(cum[it] - at) < LONE_M }) continue
            }
            out += at
        }
        return out.toDoubleArray()
    }
}

/**
 * The voice's crossing sentences for one line ([CrossingCues]); [VoiceGuide] asks [next] after its turns and the goal
 * and tells [spoke] where every sentence was said.
 */
internal class CrossingVoice {
    private var spots = DoubleArray(0)
    private var saidAt = DoubleArray(0)
    private var lineLength = 0.0
    private var bike = false
    private val said = HashSet<Int>()
    /** Where the last sentence (any) was said; −∞ = none on this line. */
    private var lastSpokenAlong = Double.NEGATIVE_INFINITY
    private var lastAlong = Double.NEGATIVE_INFINITY

    fun load(line: List<GeoPoint>, cum: DoubleArray, saidAt: DoubleArray, bike: Boolean) {
        this.saidAt = saidAt; this.bike = bike; lineLength = cum.lastOrNull() ?: 0.0
        spots = try { CrossingCues.spots(line, cum, saidAt, bike) } catch (e: Exception) {
            com.onpath.app.debug.Problems.warn("voice", "Crossings of the line not read – none said", e); DoubleArray(0)
        }
        said.clear(); lastAlong = Double.NEGATIVE_INFINITY
    }

    /** A sentence was said at [along] (null = not on the line). */
    fun spoke(along: Double?) { if (along != null) lastSpokenAlong = along }

    /**
     * The crossing to say at [along] ([speed] m/s, [lagM] = the metres ridden until it is heard), or null. Said once,
     * about [BIKE_LEAD_S] (on foot [HIKE_LEAD_M]) before it; never after it.
     */
    fun next(along: Double, speed: Double, lagM: Double): Phrase? {
        if (lastAlong - along > JunctionCues.REWIND_M) { said.removeAll { spots[it] >= along }; lastSpokenAlong = Double.NEGATIVE_INFINITY }
        lastAlong = along
        val k = spots.indices.firstOrNull { it !in said && spots[it] >= along } ?: return null
        val d = spots[k] - along
        val lead = (if (bike) (speed * BIKE_LEAD_S).coerceIn(BIKE_MIN_M, BIKE_MAX_M) else HIKE_LEAD_M) + lagM
        if (d > lead) return null
        said += k
        if (d < lagM) return null   // heard after it
        if (!bike) {
            if (spots[k] - lastSpokenAlong < CrossingCues.HIKE_AFTER_M) return null
            return Phrase.StraightOn(atM = spots[k])
        }
        val then = saidAt.firstOrNull { it > spots[k] } ?: lineLength
        return Phrase.Crossing(then - spots[k], atM = spots[k])
    }

    companion object {
        /** Bike: said about this many seconds before the crossing, within [BIKE_MIN_M] … [BIKE_MAX_M]. */
        const val BIKE_LEAD_S = 8.0
        const val BIKE_MIN_M = 30.0
        const val BIKE_MAX_M = 100.0
        /** On foot: said about this far before the branch (as a turn's "Gleich"). */
        const val HIKE_LEAD_M = 15.0
    }
}
