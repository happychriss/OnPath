package com.onpath.app.navigation

import com.onpath.app.data.Geo
import com.onpath.app.routing.GeoPoint
import com.onpath.app.routing.JunctionCue
import kotlin.math.abs

/**
 * A paved footway that goes round a corner (Chriss 2026-12-27: a clear right turn in a town, no card, no vibration, no
 * voice). On foot the pavement of one street often turns into the next street as one way, without a junction in the bend, so
 * the router gives no hint there – the walker still sees a crossing and turns. Such a bend gets a hint of its own.
 *
 * On foot only ([JogRule.approach] calls it, so card, vibration and voice agree). The heading over [ARM_M] before and after
 * the corner, [SKIP_M] left out on each side, both arms nearly straight, differs by [BEND_DEG] … [JogRule.SHARP_DEG]; no
 * other hint within [CLEAR_M]. Paved footways only: a mountain path bends all the time (925 more cues on 655 km there, with
 * this limit 1); a way that turns back on itself is a ramp or [Reversals]. Pure.
 */
object BendCue {
    const val BEND_DEG = 60.0
    const val ARM_M = 15.0
    const val SKIP_M = 3.0
    /** As far as the vibration joins close cues: a bend never takes one away from a junction. */
    const val CLEAR_M = JunctionCues.MERGE_M
    /** The straight distance of an arm to its length: from here on it is one direction, not a curve. */
    private const val STRAIGHT = 0.95

    /** [line] with a hint at each such bend; [cum] = its metres. The same list when there is none. */
    fun add(line: List<GeoPoint>, cum: DoubleArray): List<GeoPoint> {
        val bends = (1 until line.lastIndex).filter { pavement(line[it]) && pavement(line[it - 1]) }
            .mapNotNull { i -> bend(line, cum, i)?.let { i to it } }
        if (bends.isEmpty()) return line
        val taken = line.indices.filter { line[it].turn != null }.mapTo(ArrayList()) { cum[it] }
        val out = line.toMutableList()
        for ((i, deg) in bends.sortedByDescending { abs(it.second) }) {
            if (taken.any { abs(it - cum[i]) < CLEAR_M }) continue
            taken += cum[i]
            if (abs(deg) > JogRule.SHARP_DEG) continue
            out[i] = line[i].copy(turn = if (deg < 0) JunctionCue.LEFT else JunctionCue.RIGHT, turnAngle = deg.toFloat())
        }
        return out
    }

    private fun pavement(p: GeoPoint) = p.way?.let { it.wayType == "footway" && it.surface == "paved" } == true

    /** The turn at point [i] (> 0 right) from [BEND_DEG] on; null = less, an arm is a curve or the line ends before. */
    private fun bend(line: List<GeoPoint>, cum: DoubleArray, i: Int): Double? {
        val far = SKIP_M + ARM_M
        if (cum[i] < far || cum.last() - cum[i] < far) return null
        fun arm(from: Double): Double? {
            val a = JogRule.at(line, cum, cum[i] + from); val b = JogRule.at(line, cum, cum[i] + from + ARM_M)
            return if (Geo.distance(a, b) < ARM_M * STRAIGHT) null else Geo.bearing(a, b)
        }
        val net = Geo.angleDiff(arm(-far) ?: return null, arm(SKIP_M) ?: return null)
        return net.takeIf { abs(it) >= BEND_DEG }
    }
}
