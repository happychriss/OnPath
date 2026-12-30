package com.onpath.app.map

import com.onpath.app.data.Geo
import com.onpath.app.navigation.JogRule
import com.onpath.app.routing.GeoPoint
import com.onpath.app.routing.Turn
import kotlin.math.cos
import kotlin.math.pow

/**
 * The arrow at the next turn while navigating (Chriss 2026-12-26): it lies on the route, comes along the way one is on,
 * follows the corner and points into the way one takes. Pure, unit-tested; map/MapController draws it.
 *
 * Its size on the screen stays about the same: per whole zoom level one [Piece] of the route, [ARM_DP] long on each side
 * of the turn at that level (up to twice that just before the next level).
 *
 * The arrow and the turn card never contradict each other (captain 2026-12-27, Meran: "slightly left" with a head that
 * pointed right, into the next bend): the arrow ends before the way bends back; does its head still look to the other
 * side than the card says, it gets shorter, down to [MIN_ARM]; and if the way itself wriggles there, the head looks where
 * the card says.
 */
data class TurnArrow(
    /** Where the turn is. */
    val at: GeoPoint,
    /** One piece of route per zoom level; empty = turn round on the same way ([turnRound], a sign instead of an arrow). */
    val pieces: List<Piece>,
    val turnRound: Boolean,
) {
    /** Shown from zoom [minZoom] up to (not including) [maxZoom]; the head stands at the end of [line], turned to [bearing]. */
    data class Piece(val minZoom: Int, val maxZoom: Int, val line: List<GeoPoint>, val bearing: Double)

    companion object {
        const val ARM_DP = 34.0
        /** The levels with a piece of their own; the first and the last also stand for everything beyond them. */
        val ZOOMS = 13..18
        /** The shortest arm after the turn, as a part of the whole one: the head still stands clear of the corner. */
        const val MIN_ARM = 0.12
        /** The head this far on the other side still reads as straight on. */
        const val SIDE_DEG = 5.0
        private const val STEPS = 6
        private const val METRES_PER_DP_Z0 = 78_271.517

        fun of(line: List<GeoPoint>, turn: Turn): TurnArrow? {
            if (line.size < 2) return null
            if (turn.turnRound) return TurnArrow(turn.point, emptyList(), true)
            val cum = Geo.cumulative(line)
            val perDp = METRES_PER_DP_Z0 * cos(Math.toRadians(turn.point.lat))
            val pieces = ZOOMS.mapNotNull { z ->
                val arm = ARM_DP * perDp / 2.0.pow(z)
                val from = (turn.distanceFromStart - arm).coerceAtLeast(0.0)
                val to = (turn.distanceFromStart + arm).coerceAtMost(cum.last())
                if (to - from < 1.0) return@mapNotNull null
                val (end, bearing) = head(line, cum, turn, arm, to)
                val inner = line.indices.filter { cum[it] > from && cum[it] < end }.map { line[it] }
                Piece(if (z == ZOOMS.first) 0 else z, if (z == ZOOMS.last) 99 else z + 1,
                    listOf(at(line, cum, from)) + inner + at(line, cum, end), bearing)
            }
            return if (pieces.isEmpty()) null else TurnArrow(turn.point, pieces, false)
        }

        /** Does a head turned to [bearing] look to the other side than the card's word for [turn]? */
        fun contradicts(turn: Turn, bearing: Double): Boolean =
            Geo.angleDiff(turn.bearingIn, bearing) * (if (turn.angle > 0) 1 else -1) < -SIDE_DEG

        /** Where the arrow ends (metres along [line], [to] at most) and where its head looks. */
        private fun head(line: List<GeoPoint>, cum: DoubleArray, turn: Turn, arm: Double, to: Double): Pair<Double, Double> {
            val at = turn.distanceFromStart
            val least = minOf(at + arm * MIN_ARM, to)
            // the head looks along the last bit of the piece, so a kink of a metre does not turn it aside
            fun look(end: Double) = Geo.bearing(at(line, cum, maxOf(at.coerceAtMost(end - 0.5), end - arm / 3).coerceAtLeast(0.0)), at(line, cum, end))
            val longest = bendsBack(line, cum, turn, arm, to)?.coerceIn(least, to) ?: to
            for (k in 0..STEPS) {
                val end = longest - (longest - least) * k / STEPS
                val b = look(end)
                if (!contradicts(turn, b)) return end to b
            }
            return least to (turn.bearingIn + turn.angle + 360.0) % 360.0
        }

        /** Where the way, after the turn, bends to the other side by more than what counts as straight on; null = not before [to]. */
        private fun bendsBack(line: List<GeoPoint>, cum: DoubleArray, turn: Turn, arm: Double, to: Double): Double? {
            val at = turn.distanceFromStart
            val taken = Geo.bearing(at(line, cum, at), at(line, cum, minOf(at + maxOf(3.0, arm * 0.15), cum.last())))
            val side = if (turn.angle > 0) 1 else -1
            fun back(from: Double, b: Double) = Geo.angleDiff(from, b) * side < -JogRule.STRAIGHT_DEG
            return (0 until line.lastIndex).firstOrNull { i ->
                val b = Geo.bearing(line[i], line[i + 1])
                cum[i] > at && cum[i] < to && cum[i + 1] > cum[i] && back(taken, b) &&
                    // a small offset ([JogRule]): the turn is the whole of it, the arrow goes on through
                    (turn.angle * side > JogRule.STRAIGHT_DEG || back(turn.bearingIn + turn.angle, b))
            }?.let { cum[it] }
        }

        /** The point [m] metres along [line]. */
        private fun at(line: List<GeoPoint>, cum: DoubleArray, m: Double): GeoPoint {
            val hi = cum.indexOfFirst { it >= m }.let { if (it < 0) line.lastIndex else it }
            if (hi == 0) return line[0]
            val seg = cum[hi] - cum[hi - 1]
            val f = if (seg <= 0) 0.0 else ((m - cum[hi - 1]) / seg).coerceIn(0.0, 1.0)
            val a = line[hi - 1]; val b = line[hi]
            return GeoPoint(a.lat + (b.lat - a.lat) * f, a.lon + (b.lon - a.lon) * f)
        }
    }
}
