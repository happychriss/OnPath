package com.onpath.app.map

import com.onpath.app.data.Geo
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
                val inner = line.indices.filter { cum[it] > from && cum[it] < to }.map { line[it] }
                val end = at(line, cum, to)
                // the head looks along the last bit of the piece, so a kink of a metre does not turn it aside
                val back = at(line, cum, maxOf(turn.distanceFromStart.coerceAtMost(to - 0.5), to - arm / 3).coerceAtLeast(from))
                Piece(if (z == ZOOMS.first) 0 else z, if (z == ZOOMS.last) 99 else z + 1,
                    listOf(at(line, cum, from)) + inner + end, Geo.bearing(back, end))
            }
            return if (pieces.isEmpty()) null else TurnArrow(turn.point, pieces, false)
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
