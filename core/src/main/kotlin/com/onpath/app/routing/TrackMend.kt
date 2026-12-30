package com.onpath.app.routing

import com.onpath.app.data.Geo

/**
 * The last pass of the GPX import (Chriss 2026-12-27, München–Venedig: a closed 1.2 km river path made the plan leave its
 * track for 7 km, a 20 m bridge being built for 3 km): where the plan leaves the track, it follows the track up to the last
 * place it may, goes round only the gap on ways the router may take, and is back on the track at the first place behind it.
 *
 * Every bad spot of the plan (track not covered, or route beside the track) becomes a zone with [PAD_M] of good track on
 * either side. In it short pieces of the track are routed one by one; the ones the router can follow join into *runs*. The way
 * from run to run is chosen by the smallest [legCost]: track metres missed + route metres beside the track ×[OFF_WEIGHT]. So
 * a dead end in front of a gap is not ridden into and back, a short run between two gaps is only taken when the way there is
 * worth it, and a street against its one-way direction is passed on the street beside it instead of round the block.
 * The plan is only ever replaced by a cheaper one. Pure apart from the routing calls; blocking.
 */
internal class TrackMend(
    private val t: List<GeoPoint>, private val along: DoubleArray, private val fixed: Set<Int>,
    private val route: (Int, Int) -> List<GeoPoint>?, private val stopped: () -> Boolean,
    private val greedy: (Int, Int) -> List<Int>, private val bar: ImportBar? = null,
) {
    companion object {
        /** A spot worth mending costs at least this ([legCost], m). */
        const val MIN_COST_M = 80.0
        /** Good track taken into a zone on either side (a dead end in front of a gap is up to this long). */
        const val PAD_M = 1_000.0
        /** A straight step of the file twice as long or longer has a place every so many metres. */
        const val PLACE_M = 50.0
        /** The track is probed in pieces of this length … */
        const val PROBE_M = 100.0
        /** … or longer ones, so a zone has at most so many. */
        const val MAX_PROBES = 400
        /** A metre beside the track counts more than a metre of track missed: never into a dead end and out again. */
        const val OFF_WEIGHT = 1.5
        /** What one more route point must save at least. */
        const val POINT_M = 15.0
        /** Ways are looked for from a run to so many runs behind it. */
        const val RUNS_AHEAD = 6
        /** A gap between two runs up to this long is tried again from up to [REACH] probes before and behind it ([over]). */
        const val BRIDGE_M = 500.0
        const val REACH = 3
        /**
         * A piece of track the router follows is never left out when it is this long, however far the way there is – and ridden
         * for at least half of it: never a ride there and back just to have been on it (a 1.6 km piece between two gaps: 960 m
         * in and out for 240 m of track). A shorter piece is taken only when the way there is worth it.
         */
        const val KEEP_M = 3_000.0
        /**
         * A zone's new plan is only taken when it misses at most this much more of the track in all (field 2026-12-30: 77 points
         * gave way to 6 over 180 km, cheaper by its few metres beside the track, the longest stretch beside it 93 km after 29).
         */
        const val TAKE_M = 1_500.0
        /** The route lies on the track within this (where it leaves the track for a detour). */
        const val ON_TRACK_M = 20.0
        private const val NO_ROUTE = 1e7
    }

    private val costs = HashMap<Pair<Int, Int>, Double>()

    /** Track metres of i..j the leg does not cover + [OFF_WEIGHT] × its metres away from that part of the track. */
    fun legCost(i: Int, j: Int): Double = costs.getOrPut(i to j) {
        val l = route(i, j) ?: return@getOrPut if (along[j] - along[i] < TrackToPlan.MIN_GAP_M) 0.0 else NO_ROUTE + along[j] - along[i]
        val spots = spots(i, j, l)
        spots.missed.sumOf { it.second } + OFF_WEIGHT * spots.off.sumOf { it.second }
    }

    private fun missedM(i: Int, j: Int): Double = misses.getOrPut(i to j) {
        route(i, j)?.let { l -> spots(i, j, l).missed.sumOf { it.second } } ?: (along[j] - along[i]) }
    private val misses = HashMap<Pair<Int, Int>, Double>()

    private class Spots(val missed: List<Pair<Int, Double>>, val off: List<Pair<Int, Double>>)

    /** (track sample, metres) of what the leg misses, and of what it rides beside the track. */
    private fun spots(i: Int, j: Int, l: List<GeoPoint>): Spots {
        val d = TrackToPlan.DEVIATION_M
        val onRoute = TrackCorridor.Grid(l, d)
        val missed = (i..j).filter { !onRoute.near(t[it]) }.map { k ->
            k to ((if (k > i) along[k] - along[k - 1] else 0.0) + (if (k < j) along[k + 1] - along[k] else 0.0)) / 2 }
        val part = t.subList(i, j + 1); val onTrack = TrackCorridor.Grid(part, d)
        val off = ArrayList<Pair<Int, Double>>()
        var at = i; var n = 0
        for ((p, q) in l.zipWithNext()) {
            // a long step in pieces: its middle alone says nothing about its ends
            val m = Geo.distance(p, q); val pieces = kotlin.math.ceil(m / TrackToPlan.STEP_M).toInt().coerceAtLeast(1)
            for (s in 0 until pieces) {
                val f = (s + 0.5) / pieces
                val c = GeoPoint(p.lat + (q.lat - p.lat) * f, p.lon + (q.lon - p.lon) * f)
                if (onTrack.near(c)) continue
                // the track sample nearest to it (looked up for every fourth piece: they lie close together)
                if (n++ % 4 == 0) at = (i..j).minBy { Geo.distance(t[it], c) }
                off += at to m / pieces
            }
        }
        return Spots(missed, off)
    }

    /** Metres of the track in the gaps of the plan [points] (with their padding): what [mend] has to work on. */
    fun gapM(points: List<Int>): Double = zones(points).sumOf { along[it.second] - along[it.first] }

    fun mend(points: List<Int>): List<Int> {
        var plan = points
        val zones = zones(plan)
        fun progress(share: Double) { bar?.at(ImportBar.Pass.MEND, share) }
        // a zone counts by its length: a long one takes its time
        val all = zones.sumOf { along[it.second] - along[it.first] }.coerceAtLeast(1.0)
        bar?.work(ImportBar.Pass.MEND, all)
        var done = 0.0
        for (z in zones) {
            if (stopped()) return plan
            val m = along[z.second] - along[z.first]
            plan = mendZone(plan, z.first, z.second, true) { progress((done + m * it) / all) }
            done += m
            progress(done / all)
        }
        progress(1.0)
        return plan
    }

    /** The bad stretches of the track (sample from … to) with their padding, those that touch joined. */
    private fun zones(plan: List<Int>): List<Pair<Int, Int>> {
        val bad = java.util.TreeMap<Int, Double>()
        for ((a, b) in plan.zipWithNext()) {
            if (stopped()) return emptyList()
            if (b - a < 2 || legCost(a, b) < MIN_COST_M) continue
            val l = route(a, b)
            if (l == null) { bad.merge(a, NO_ROUTE) { x, y -> x + y }; bad.merge(b, NO_ROUTE) { x, y -> x + y }; continue }
            val s = spots(a, b, l)
            for ((k, m) in s.missed) bad.merge(k, m) { x, y -> x + y }
            for ((k, m) in s.off) bad.merge(k, OFF_WEIGHT * m) { x, y -> x + y }
        }
        val out = ArrayList<Pair<Int, Int>>()
        var from = -1; var to = -1; var cost = 0.0
        fun close() { if (from >= 0 && cost >= MIN_COST_M) out += pad(from, to, PAD_M) }
        for ((k, m) in bad) {
            if (from >= 0 && along[k] - along[to] <= 300) { to = k; cost += m } else { close(); from = k; to = k; cost = m }
        }
        close()
        val joined = ArrayList<Pair<Int, Int>>()
        for (z in out) if (joined.isNotEmpty() && z.first <= joined.last().second) joined[joined.lastIndex] = joined.last().first to maxOf(z.second, joined.last().second) else joined += z
        return joined
    }

    /** [from]..[to] made [m] longer on either side, never past a fixed point (start, goal, a round trip's far point). */
    private fun pad(from: Int, to: Int, m: Double): Pair<Int, Int> {
        var a = from; while (a > 0 && (a == from || a !in fixed) && along[from] - along[a] < m) a--
        var b = to; while (b < t.lastIndex && (b == to || b !in fixed) && along[b] - along[to] < m) b++
        return a to b
    }

    /** [say]: 0..1 of this zone. */
    private fun mendZone(plan: List<Int>, a0: Int, b0: Int, mayWiden: Boolean, say: (Double) -> Unit): List<Int> {
        val inner = fixed.filter { it > a0 && it < b0 }.sorted()
        // a fixed point inside: each side on its own
        if (inner.isNotEmpty()) return (listOf(a0) + inner + b0).zipWithNext().foldIndexed(plan) { n, p, (x, y) ->
            mendZone(p, x, y, false) { say((n + it) / (inner.size + 1)) } }
        if (along[b0] - along[a0] < 2 * TrackToPlan.MIN_GAP_M) return plan
        val before = plan.filter { it < a0 }; val after = plan.filter { it > b0 }; val old = plan.filter { it in a0..b0 }
        val chain = chain(a0, b0) { say(if (mayWiden) it / 2 else it) } ?: return plan
        // the way round starts at the zone's very edge: it may start further out still
        if (mayWiden && (along[chain.leaves] - along[a0] < 100 && a0 !in fixed || along[b0] - along[chain.returns] < 100 && b0 !in fixed)) {
            val (a, b) = pad(a0, b0, 3 * PAD_M)
            return mendZone(plan, a, b, false) { say((1 + it) / 2) }
        }
        val left = before.lastOrNull(); val right = after.firstOrNull()
        fun total(p: List<Int>) = (listOfNotNull(left) + p + listOfNotNull(right)).zipWithNext().sumOf { (x, y) -> legCost(x, y) } + p.size * POINT_M
        val whole = thin(listOfNotNull(left) + chain.points + listOfNotNull(right)).let { w -> w.filter { it != left && it != right } }
        if (stopped()) return plan
        fun missed(p: List<Int>) = (listOfNotNull(left) + p + listOfNotNull(right)).zipWithNext().sumOf { (x, y) -> missedM(x, y) }
        // the longest stretch off the track: a piece left out may join two gaps, never more than that ([KEEP_M])
        fun longest(p: List<Int>): Double {
            var most = 0.0; var now = 0.0; var last = -2
            for ((x, y) in (listOfNotNull(left) + p + listOfNotNull(right)).zipWithNext()) {
                val l = route(x, y)
                val off = if (l == null) (x..y).map { it to if (it > x) along[it] - along[it - 1] else 0.0 } else spots(x, y, l).missed
                for ((k, d) in off) { now = if (k - last <= 1) now + d else d; last = k; most = maxOf(most, now) }
            }
            return most
        }
        return if (total(whole) < total(old) && missed(whole) < missed(old) + TAKE_M && longest(whole) < longest(old) + KEEP_M) before + whole + after else plan
    }

    /** Points the legs do without go (never the first and last of [p], never a fixed one). */
    private fun thin(p: List<Int>): List<Int> {
        val out = p.distinct().toMutableList()
        do {
            val n = out.size; var k = 1
            while (k < out.size - 1 && !stopped()) {
                val (a, x, b) = Triple(out[k - 1], out[k], out[k + 1])
                if (x !in fixed && legCost(a, b) <= legCost(a, x) + legCost(x, b) + POINT_M && missedM(a, b) < missedM(a, x) + missedM(x, b) + KEEP_M) out.removeAt(k) else k++
            }
        } while (out.size < n)
        return out
    }

    /** The points through a zone; [leaves] / [returns] = the samples of its first and last way beside the track. */
    private class Chain(val points: List<Int>, val leaves: Int, val returns: Int)

    private fun chain(a: Int, b: Int, say: (Double) -> Unit): Chain? {
        val step = maxOf(PROBE_M, (along[b] - along[a]) / MAX_PROBES)
        val s = arrayListOf(a)
        for (k in a + 1 until b) if (along[k] - along[s.last()] >= step && along[b] - along[k] >= step / 2) s += k
        s += b
        // the runs: pieces the router follows, one after the other
        val runs = ArrayList<IntArray>()
        for ((x, y) in s.zipWithNext()) {
            if (stopped()) return null
            say((along[x] - along[a]) / (along[b] - along[a]) / 2) // the ways from run to run are the other half
            if (!follows(x, y)) continue
            if (runs.isNotEmpty() && runs.last()[1] == x) runs.last()[1] = y else runs += intArrayOf(x, y)
        }
        if (runs.firstOrNull()?.get(0) != a) runs.add(0, intArrayOf(a, a))
        if (runs.last()[1] != b) runs += intArrayOf(b, b)
        fun length(run: IntArray) = along[run[1]] - along[run[0]]
        // cheapest way from a to b over the runs: positions (run, sample), a run is ridden for nothing
        val enter = runs.map { sortedMapOf<Int, Pair<Double, Step?>>() }
        enter[0][a] = 0.0 to null
        for (q in runs.indices) for (p in maxOf(0, q - RUNS_AHEAD) until q) {
            if (stopped()) return null
            say(0.5 + q / (2.0 * runs.size))
            if ((p + 1 until q).any { length(runs[it]) >= KEEP_M }) continue
            val least = if (p > 0 && length(runs[p]) >= KEEP_M) length(runs[p]) / 2 else 0.0
            val x = runs[p][1]; val y = runs[q][0]
            val pairs = linkedSetOf(x to y)
            route(x, y)?.let { pairs += trimmed(runs[p], runs[q], it) }
            if (q == p + 1) over(s, runs[p], runs[q])?.let { pairs += it }
            for ((e, f) in pairs) {
                val came = enter[p].headMap(e + 1).entries.filter { along[e] - along[it.key] >= least }.minByOrNull { it.value.first } ?: continue
                val c = came.value.first + legCost(e, f) + 2 * POINT_M
                if (c < (enter[q][f]?.first ?: Double.MAX_VALUE)) enter[q][f] = c to Step(p, came.key, e)
            }
        }
        val pts = ArrayList<Int>(); var leaves = b; var returns = a
        var q = runs.lastIndex; var at = (enter[q].entries.minByOrNull { it.value.first } ?: return null).key; var end = b
        while (true) {
            if (at < end) pts.addAll(0, greedy(at, end)) else pts.add(0, at)
            val st = enter[q].getValue(at).second ?: break
            returns = maxOf(returns, at); leaves = minOf(leaves, st.leave)
            q = st.run; end = st.leave; at = st.enter
        }
        return Chain(pts.distinct(), leaves, returns)
    }

    /**
     * The leg over the gap between the runs [p] and [q] that follows the track after all, from a little before the gap to a
     * little behind it: a probe often only fails because one of its ends fell badly (on the other lane, just behind a turn).
     */
    private fun over(probes: List<Int>, p: IntArray, q: IntArray): Pair<Int, Int>? {
        if (along[q[0]] - along[p[1]] > BRIDGE_M) return null
        val i = probes.indexOf(p[1]); val j = probes.indexOf(q[0])
        for (n in 1..2 * REACH) for (back in maxOf(0, n - REACH)..minOf(n, REACH)) {
            val x = probes.getOrNull(i - back) ?: continue; val y = probes.getOrNull(j + n - back) ?: continue
            if (x >= p[0] && y <= q[1] && follows(x, y)) return x to y
        }
        return null
    }

    private class Step(val run: Int, val enter: Int, val leave: Int)

    /** The router takes the track from [x] to [y] (neighbouring probes), no loop and no way beside it. */
    private fun follows(x: Int, y: Int): Boolean {
        val l = route(x, y) ?: return false
        return Geo.length(l) <= (along[y] - along[x]) * 1.25 + 50 && legCost(x, y) == 0.0
    }

    /**
     * A way [l] from the end of run [p] to the start of run [q] often goes back along the track first, or comes back to it
     * further on and rides back to the run's start (a dead end at the gap): the samples where it really leaves and returns.
     */
    private fun trimmed(p: IntArray, q: IntArray, l: List<GeoPoint>): Pair<Int, Int> {
        fun walk(pts: List<GeoPoint>, run: IntArray, best: Int, better: (Int, Int) -> Boolean): Int {
            var at = best
            val near = TrackCorridor.Grid(t.subList(run[0], run[1] + 1), ON_TRACK_M)
            for (c in pts) {
                if (run[0] == run[1] || !near.near(c)) { if (Geo.distance(c, t[at]) > TrackToPlan.DEVIATION_M) break else continue }
                val k = (run[0]..run[1]).minBy { Geo.distance(t[it], c) }
                if (better(k, at)) at = k
            }
            return at
        }
        return walk(l, p, p[1]) { k, at -> k < at } to walk(l.asReversed(), q, q[0]) { k, at -> k > at }
    }
}
