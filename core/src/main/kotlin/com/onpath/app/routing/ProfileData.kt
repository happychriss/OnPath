package com.onpath.app.routing

import com.onpath.app.data.Geo

/**
 * The elevation profile's numbers (pure; the app's `ui/ElevationProfile` draws them, the web planner gets them through
 * [PlanResult] – the same curve in both): the points of a line that have an elevation, at their distance along the
 * WHOLE line ([Geo.cumulative] over every point, with or without elevation).
 *
 * [dist] / [ele] per kept point, [idx] = its index in the line (the cursor's map marker), [min] / [max] elevation,
 * [total] = the whole line's length – LONGER than `dist.last()` where the way ends without heights (a leg cut from a synced
 * trip's overview line, a straight leg): the drawing ends at the last height, its axis at [total].
 */
class ProfileData(val dist: DoubleArray, val ele: DoubleArray, val idx: IntArray, val min: Double, val max: Double, val total: Double) {
    /** Gradient class per piece between two kept points ([RouteSummary.steepness], 100 m window) – the coloured line. */
    fun steepness(): List<RouteSummary.Steepness> = RouteSummary.steepness(dist, ele)

    /**
     * Metres climbed from the start up to each kept point – the plan's climb: BRouter's 10 m filter ([Planner.ELE_FILTER_M])
     * along the whole profile ([Geo.routeClimbAlong]), as the head and the day rows count it. The finger on the profile
     * says it („↑ 200 m“, app `ProfileScrub` + planner `profile.ts`; Pixel 7 check: every up was summed).
     */
    fun climbAlong(): DoubleArray = Geo.routeClimbAlong(ele.toList(), Planner.ELE_FILTER_M).first

    /**
     * [steepness] for the colour of the area under the line (Chriss 2026-12-27, „Punkte und zusammenfassen“): a stretch of
     * one step shorter than [FILL_MIN_M] takes the step of its longer neighbour, the shortest one first – no thin stripes.
     * Only the colour: the line, the heights and every number stay as they are. App and planner fill from this.
     */
    fun fillSteps(): List<RouteSummary.Steepness> {
        val steep = steepness()
        if (steep.isEmpty()) return steep
        // stretches as a linked list: from (first piece) .. to (last piece), its step and its metres
        val from = ArrayList<Int>(); val step = ArrayList<RouteSummary.Steepness>()
        for (i in steep.indices) if (i == 0 || steep[i] != steep[i - 1]) { from += i; step += steep[i] }
        val n = from.size
        val len = DoubleArray(n) { r -> dist[if (r + 1 < n) from[r + 1] else steep.size] - dist[from[r]] }
        val prev = IntArray(n) { it - 1 }; val next = IntArray(n) { if (it + 1 < n) it + 1 else -1 }
        val gone = BooleanArray(n)
        val short = java.util.PriorityQueue<Pair<Double, Int>>(compareBy({ it.first }, { it.second }))
        for (r in 0 until n) if (len[r] < FILL_MIN_M) short += len[r] to r
        /** Stretch [r] becomes part of its neighbour [into]. */
        fun join(r: Int, into: Int) {
            gone[r] = true
            len[into] += len[r]
            if (into == prev[r]) { next[into] = next[r]; if (next[r] >= 0) prev[next[r]] = into }
            else { prev[into] = prev[r]; if (prev[r] >= 0) next[prev[r]] = into; from[into] = from[r] }
        }
        while (short.isNotEmpty()) {
            val (m, r) = short.poll()!!
            if (gone[r] || len[r] != m) continue // an old entry: the stretch went or grew
            val a = prev[r]; val b = next[r]
            val into = if (a < 0) b else if (b < 0 || len[a] >= len[b]) a else b
            if (into < 0) break // the whole way is one stretch
            join(r, into)
            // the two sides of it had the same step: one stretch now
            val far = if (into == a) next[into] else prev[into]
            if (far >= 0 && step[far] == step[into]) join(far, into)
            if (len[into] < FILL_MIN_M) short += len[into] to into
        }
        val out = steep.toMutableList()
        var r = (0 until n).first { !gone[it] && prev[it] < 0 }
        while (r >= 0) {
            val end = if (next[r] >= 0) from[next[r]] else steep.size
            for (i in from[r] until end) out[i] = step[r]
            r = next[r]
        }
        return out
    }

    companion object {
        /** The shortest coloured stretch of the profile's area ([fillSteps]). */
        const val FILL_MIN_M = 150.0

        /** Keeps only points with elevation; null if there is not enough data (fewer than 2 such points, no length). */
        fun of(points: List<GeoPoint>): ProfileData? {
            if (points.size < 2) return null
            val cum = Geo.cumulative(points)
            val keep = points.indices.filter { points[it].ele != null }
            if (keep.size < 2 || cum.last() <= 0) return null
            val d = DoubleArray(keep.size) { cum[keep[it]] }
            val e = DoubleArray(keep.size) { points[keep[it]].ele!! }
            return ProfileData(d, e, keep.toIntArray(), e.min(), e.max(), cum.last())
        }
    }
}
