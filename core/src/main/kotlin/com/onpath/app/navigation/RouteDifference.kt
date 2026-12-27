package com.onpath.app.navigation

import com.onpath.app.data.Geo
import com.onpath.app.routing.GeoPoint

/**
 * DRAFT (Chriss 2026-12-27): where the way offered by „Neue Route nehmen?“ differs from the one followed. [fresh] = the pieces of
 * the new line away from the old one, [old] = the stretches of the old line they replace.
 */
class RouteDifference(val fresh: List<List<GeoPoint>>, val old: List<List<GeoPoint>>) {
    val freshM: Double get() = fresh.sumOf { Geo.length(it) }

    /** What the map shows: both ways where they differ, [here] too when that hardly makes the view wider, and [ROOM] times as much around. */
    fun view(here: GeoPoint?, room: Double = ROOM): List<GeoPoint> {
        val pts = (fresh + old).flatten()
        if (pts.isEmpty()) return emptyList()
        val own = box(pts)
        val all = here?.let { box(pts + it) }?.takeIf { size(it) <= HERE_MAX * size(own) } ?: own
        val lat = (all[0] + all[2]) / 2; val lon = (all[1] + all[3]) / 2
        val dLat = (all[2] - all[0]) / 2 * room; val dLon = (all[3] - all[1]) / 2 * room
        return listOf(GeoPoint(lat - dLat, lon - dLon), GeoPoint(lat + dLat, lon + dLon))
    }

    private fun box(p: List<GeoPoint>) = doubleArrayOf(p.minOf { it.lat }, p.minOf { it.lon }, p.maxOf { it.lat }, p.maxOf { it.lon })
    private fun size(b: DoubleArray) = Geo.distance(GeoPoint(b[0], b[1]), GeoPoint(b[2], b[3]))

    companion object {
        /** Further apart than this = another way (a cycle path beside its road is the same). */
        const val APART_M = 30.0
        /** Shorter than this = a kink, not a difference. */
        const val MIN_M = 80.0
        /** Together again for less than this = still the same difference. */
        const val JOIN_M = 200.0
        /** One zoom step further out: twice the stretch. */
        const val ROOM = 2.0
        const val HERE_MAX = 1.6
        private const val STEP_M = 15.0

        fun of(oldLine: List<GeoPoint>, newLine: List<GeoPoint>): RouteDifference {
            if (oldLine.size < 2 || newLine.size < 2) return RouteDifference(emptyList(), emptyList())
            val o = NavLine(oldLine); val n = NavLine(newLine)
            val steps = (n.lengthM / STEP_M).toInt().coerceAtLeast(1)
            val apart = BooleanArray(steps + 1) { i -> (o.match(n.pointAt(n.lengthM * i / steps))?.distanceM ?: 0.0) > APART_M }
            val runs = ArrayList<IntRange>()
            var i = 0
            while (i <= steps) {
                if (!apart[i]) { i++; continue }
                val from = i
                while (i <= steps && apart[i]) i++
                val last = runs.lastOrNull()
                if (last != null && (from - last.last) * STEP_M < JOIN_M) runs[runs.size - 1] = last.first..(i - 1) else runs += from..(i - 1)
            }
            val m = n.lengthM / steps
            val fresh = runs.filter { (it.last - it.first) * m >= MIN_M }
                .map { r -> ((r.first - 2).coerceAtLeast(0)..(r.last + 2).coerceAtMost(steps)).map { n.pointAt(it * m) } }
            val old = fresh.mapNotNull { f ->
                val a = o.match(f.first()) ?: return@mapNotNull null; val b = o.match(f.last()) ?: return@mapNotNull null
                val lo = minOf(a.alongM, b.alongM); val hi = maxOf(a.alongM, b.alongM)
                listOf(o.pointAt(lo)) + oldLine.filterIndexed { k, _ -> o.cum[k] > lo && o.cum[k] < hi } + o.pointAt(hi)
            }
            return RouteDifference(fresh, old)
        }
    }
}
