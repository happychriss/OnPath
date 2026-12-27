package com.onpath.app.navigation

import com.onpath.app.data.Geo
import com.onpath.app.routing.GeoPoint
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * Where the way offered by „Neue Route nehmen?“ differs from the one followed (Chriss 2026-12-27: „nimmst diesen Abschnitt und
 * zoomst einmal raus“). [fresh] = the pieces of the new line away from the old one (only they are dashed), [old] = the pieces of the
 * old line away from the new one. All pieces count together: one answer decides about all of them. Pure; costs time on a long
 * route – off the main thread.
 */
class RouteDifference(val fresh: List<List<GeoPoint>>, val old: List<List<GeoPoint>>) {
    val none: Boolean get() = fresh.isEmpty() && old.isEmpty()

    /**
     * The two corners of what the map shows: every piece, [here] too when that hardly makes the view wider (else a short piece far
     * ahead would be a dot), and [ROOM] times as much around it. Empty when nothing differs.
     */
    fun view(here: GeoPoint?): List<GeoPoint> {
        val pts = (fresh + old).flatten()
        if (pts.isEmpty()) return emptyList()
        val own = Box.of(pts)
        val b = here?.let { Box.of(pts + it) }?.takeIf { it.sizeM <= HERE_MAX * own.sizeM } ?: own
        val lat = (b.south + b.north) / 2; val lon = (b.west + b.east) / 2
        val dLat = (b.north - b.south) / 2 * ROOM; val dLon = (b.east - b.west) / 2 * ROOM
        return listOf(GeoPoint(lat - dLat, lon - dLon), GeoPoint(lat + dLat, lon + dLon))
    }

    private class Box(val south: Double, val west: Double, val north: Double, val east: Double) {
        val sizeM get() = Geo.distance(GeoPoint(south, west), GeoPoint(north, east))
        companion object { fun of(p: List<GeoPoint>) = Box(p.minOf { it.lat }, p.minOf { it.lon }, p.maxOf { it.lat }, p.maxOf { it.lon }) }
    }

    companion object {
        /** Further apart than this = another way (a cycle path beside its road is the same). */
        const val APART_M = 30.0
        /** Shorter than this = a kink, not a difference. */
        const val MIN_M = 80.0
        /** Together again for less than this = still the same difference. */
        const val JOIN_M = 200.0
        /** „Einmal rauszoomen“: one zoom step = twice the stretch. */
        const val ROOM = 2.0
        /** The own position is in the view when it makes it at most this much larger. */
        const val HERE_MAX = 1.6
        private const val STEP_M = 15.0
        /** Long routes are looked at in this many places at most (a 200 km tour: every 67 m). */
        private const val MAX_STEPS = 3000
        /** The next place is looked for this near the last one first: the shared way costs next to nothing. */
        private const val NEAR_M = 400.0

        /** [oldLine] from [progressM] on (what is behind does not count) against [newLine]. */
        fun of(oldLine: List<GeoPoint>, progressM: Double, newLine: List<GeoPoint>): RouteDifference {
            val rest = ahead(oldLine, progressM)
            if (rest.size < 2 || newLine.size < 2) return RouteDifference(emptyList(), emptyList())
            val o = NavLine(rest); val n = NavLine(newLine)
            return RouteDifference(pieces(n, o), pieces(o, n))
        }

        /**
         * Both lines are the same way, walked in the same order: nothing to ask. Compared place by place at the same part of the
         * way, so a round trip the other way round, or a loop left out, is another way although no spot of it is new.
         */
        fun same(oldLine: List<GeoPoint>, newLine: List<GeoPoint>): Boolean {
            if (oldLine.size < 2 || newLine.size < 2) return false
            val o = NavLine(oldLine); val n = NavLine(newLine)
            val slack = max(NEAR_M / 2, 0.02 * o.lengthM)
            if (abs(o.lengthM - n.lengthM) > slack) return false
            fun follows(a: NavLine, b: NavLine): Boolean {
                val steps = steps(a); val m = a.lengthM / steps
                var apartM = 0.0; var last = 0.0
                for (i in 0..steps) {
                    val at = b.lengthM * i / steps
                    val hit = b.match(a.pointAt(i * m), max(0.0, max(last - APART_M, at - slack)), min(b.lengthM, at + slack))
                    if (hit != null && hit.distanceM <= APART_M) { apartM = 0.0; last = max(last, hit.alongM) }
                    else { apartM += m; if (apartM >= MIN_M) return false }
                }
                return true
            }
            return follows(n, o) && follows(o, n)
        }

        private fun ahead(line: List<GeoPoint>, progressM: Double): List<GeoPoint> {
            val l = NavLine(line)
            return if (!l.isUsable || progressM <= 0.0) line else l.restFrom(min(progressM, l.lengthM))
        }

        private fun steps(l: NavLine) = (l.lengthM / STEP_M).toInt().coerceIn(1, MAX_STEPS)

        /** The pieces of [a] away from [b], each a step longer at both ends so it touches the shared way. */
        private fun pieces(a: NavLine, b: NavLine): List<List<GeoPoint>> {
            if (!a.isUsable || !b.isUsable) return emptyList()
            val steps = steps(a); val m = a.lengthM / steps
            var last = 0.0
            val apart = BooleanArray(steps + 1) { i ->
                val p = a.pointAt(i * m)
                val hit = b.match(p, max(0.0, last - NEAR_M), min(b.lengthM, last + NEAR_M))?.takeIf { it.distanceM <= APART_M } ?: b.match(p)
                if (hit != null && hit.distanceM <= APART_M) { last = hit.alongM; false } else true
            }
            val runs = ArrayList<IntRange>()
            var i = 0
            while (i <= steps) {
                if (!apart[i]) { i++; continue }
                val from = i
                while (i <= steps && apart[i]) i++
                val before = runs.lastOrNull()
                if (before != null && (from - before.last) * m < JOIN_M) runs[runs.size - 1] = before.first..(i - 1) else runs += from..(i - 1)
            }
            return runs.filter { (it.last - it.first + 1) * m >= MIN_M }.map { r ->
                val lo = max(0.0, (r.first - 2) * m); val hi = min(a.lengthM, (r.last + 2) * m)
                listOf(a.pointAt(lo)) + a.points.filterIndexed { k, _ -> a.cum[k] > lo && a.cum[k] < hi } + a.pointAt(hi)
            }
        }
    }
}
