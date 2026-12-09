package com.onpath.app.routing

import com.onpath.app.data.Geo
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.sqrt

/**
 * A GPX track as a plan with the fewest route points (Chriss 2026-12-08: „optimised for the fewest plan points – the plan
 * follows the official routes, not the GPX line“). A corridor instead of the line: from each route point, the FARTHEST
 * track point our router still reaches inside the corridor becomes the next one (galloping, then halving). The corridor
 * is [TrackToPlan.DEVIATION_M] for a day tour and grows with the track's length ([corridorFor]); a plan over [CAP]
 * points is fitted again with a wider corridor (each pass with its own call budget). A clean-up pass drops every point
 * the route does without. A long straight step of the file (a ferry drawn as one line, a long straight road) is routed
 * like any leg – the router takes the ferry; a route far longer than the track there (round a lake) never fits.
 * Pure apart from the [RoutingEngine] calls; blocking.
 */
object TrackCorridor {
    /** Plan points at most – room below [PlanCode.MAX_POINTS] to edit the plan afterwards. */
    const val CAP = PlanCode.MAX_POINTS - 100
    /** The widest corridor (a long tour that still does not fit [CAP]). */
    const val MAX_CORRIDOR_M = 2_000.0
    /** The first try reaches this far along the track; each success doubles the reach. */
    const val FIRST_REACH_M = 2_000.0
    /** Halving stops when the reach is known this exactly. */
    const val EXACT_M = 250.0

    /** The corridor for a track of [lengthM]: exact for a day tour, wider for a long one. */
    fun corridorFor(lengthM: Double): Double = when {
        lengthM <= 100_000 -> TrackToPlan.DEVIATION_M
        lengthM <= 400_000 -> 150.0
        else -> 500.0
    }

    fun fit(track: List<GeoPoint>, engine: RoutingEngine, activity: Activity, sacLimit: Int = 3,
            cancelled: () -> Boolean = { false }, cancel: RouteCancel? = null,
            progress: (Int, Int) -> Unit = { _, _ -> },
            /** The corridor instead of [corridorFor] (measurements). */
            corridorM: Double? = null,
            /** Plan points to start from instead of the farthest-reach pass (track samples, e.g. [TrackToPlan.fit]'s): only the clean-up runs. */
            startFrom: List<GeoPoint>? = null,
            /** Fixed steps along the track instead of the galloping reach (halving only where a step does not fit; the clean-up joins them). */
            stepM: Double? = null,
            /** Halving stops when the reach is known this exactly. */
            exactM: Double = EXACT_M): TrackToPlan.Result {
        val t = TrackToPlan.resample(track, TrackToPlan.STEP_M)
        if (t.size < 2) return TrackToPlan.Result(t, 1.0, 0, 0)
        val along = Geo.cumulative(t)
        val total = along.last()
        // calls per pass: one a km; a day tour (short legs, quick calls) up to [DAY_CALLS_PER_KM] – it follows its track
        // to the end (≥ 99 %, captain 2026-12-09), never stopped by the budget half-way
        val perKm = if (total <= THIN_EXACT_UP_TO_M) DAY_CALLS_PER_KM else 1
        val budget = maxOf(TrackToPlan.MAX_CALLS, kotlin.math.ceil(total / 1_000.0 * perKm).toInt())
        var calls = 0
        val lines = HashMap<Pair<Int, Int>, List<GeoPoint>?>()
        fun stopped() = cancelled() || cancel?.isCancelled == true
        fun route(i: Int, j: Int): List<GeoPoint>? = lines.getOrPut(i to j) {
            calls++
            try {
                val r = if (cancel == null) engine.route(listOf(t[i], t[j]), activity, sacLimit)
                    else engine.route(listOf(t[i], t[j]), activity, sacLimit, RouteLimits(TrackToPlan.LEG_TIMEOUT_MS, cancel))
                r.points.takeIf { it.size >= 2 }
            } catch (e: RoutingException) { null } // expected: no route here – the leg is narrowed, or kept as a leg not routed
            finally { progress(calls, budget) }
        }
        val fixed = mutableSetOf(0, t.lastIndex)
        val round = Geo.distance(t.first(), t.last()) < TrackToPlan.ROUND_TRIP_M && t.size > 4
        if (round) fixed += t.indices.maxBy { Geo.distance(t.first(), t[it]) }

        var corridor = corridorM ?: corridorFor(total)
        var idx: List<Int>
        if (startFrom != null) {
            val at = HashMap<GeoPoint, Int>(); t.forEachIndexed { i, p -> at.putIfAbsent(p, i) }
            val from = (startFrom.map { p -> at[p] ?: t.indices.minBy { Geo.distance(t[it], p) } } + fixed).distinct().sorted()
            // a leg of the start points that leaves the corridor (the first pass ran out of calls before it – field
            // 2026-12-09: a day tour's last 15 km beside the track) gets its points here, by the farthest reach
            val start = calls
            val out = { calls - start >= budget * 2 || stopped() }
            val fixedUp = ArrayList<Int>().apply { add(from.first()) }
            for ((a, b) in from.zipWithNext()) {
                if (out() || fits(t, along, a, b, route(a, b), corridor)) fixedUp += b
                else fixedUp += greedy(t, along, listOf(a, b), corridor, ::route, out).drop(1)
            }
            idx = fixedUp.distinct()
        } else while (true) {
            val start = calls
            idx = greedy(t, along, fixed.sorted(), corridor, ::route, { calls - start >= budget * 2 || stopped() }, stepM, exactM)
            if (idx.size <= CAP || corridor >= MAX_CORRIDOR_M || stopped()) break
            corridor = minOf(MAX_CORRIDOR_M, corridor * 2)
        }
        // clean-up: a point the route does without goes (not the fixed ones)
        val kept = idx.toMutableList()
        var k = 1
        val cleanStart = calls
        while (k < kept.size - 1 && !stopped() && calls - cleanStart < budget) {
            val a = kept[k - 1]; val b = kept[k + 1]
            if (kept[k] !in fixed && fits(t, along, a, b, route(a, b), corridor)) kept.removeAt(k) else k++
        }
        // never over the cap (legs without a route are never dropped by the clean-up): evenly fewer, start, goal and the
        // fixed points kept (field 2026-12-09: 1 171 points from a refused download could not be saved)
        if (kept.size > CAP) {
            val must = kept.filter { it in fixed }.toSet()
            val free = kept.filter { it !in must }
            val room = maxOf(0, CAP - must.size)
            val pick = if (room == 0) emptyList() else (0 until room).map { free[(it.toLong() * free.size / room).toInt()] }
            val capped = (must + pick).sorted()
            kept.clear(); kept += capped
        }
        // how well the plan follows the track: share of track samples within DEVIATION_M of its legs
        var near = 0
        var failed = 0
        for ((a, b) in kept.zipWithNext()) {
            val l = route(a, b)
            if (l == null) { failed++; continue }
            val g = Grid(l, TrackToPlan.DEVIATION_M)
            for (s in a..b) if (g.near(t[s])) near++
        }
        val n = t.size + kept.size - 2
        return TrackToPlan.Result(kept.map { t[it] }, if (n > 0) near.toDouble() / n else 1.0, calls, failed)
    }

    /** The clean-up corridor of the import ([thinned]): a day tour stays exact, a longer one takes a parallel way up to here. */
    const val THIN_LONG_M = 150.0
    /** Up to this length the import thins in [TrackToPlan.DEVIATION_M]: a day tour, also a long bike day (captain 2026-12-09: 100 km; a 101.6 km sample tour followed only 98.3 % with 150 m) */
    const val THIN_EXACT_UP_TO_M = 150_000.0

    /** Routing calls a km a day tour's pass may use (a cap, not a target: most tours need far fewer). */
    const val DAY_CALLS_PER_KM = 5

    /** The import's clean-up corridor for a track of [lengthM]. */
    fun thinCorridor(lengthM: Double): Double = if (lengthM <= THIN_EXACT_UP_TO_M) TrackToPlan.DEVIATION_M else THIN_LONG_M

    /**
     * A GPX track as a plan – the import of app and planner (captain 2026-12-09, measured „F150“: Chriss' 2 691 km tour
     * 470 → 210 points, follows 98.9 %, ~1.9× the time): [TrackToPlan.fit]'s short legs first, then only the clean-up
     * pass in [corridorM] (default [thinCorridor]) – each point the route between its neighbours does without goes.
     * [progress] runs once over both passes (the clean-up as the last fifth).
     */
    fun thinned(track: List<GeoPoint>, engine: RoutingEngine, activity: Activity, sacLimit: Int = 3, corridorM: Double? = null,
                cancelled: () -> Boolean = { false }, cancel: RouteCancel? = null,
                progress: (Int, Int) -> Unit = { _, _ -> }): TrackToPlan.Result {
        var firstBudget = 1
        val first = TrackToPlan.fit(track, engine, activity, sacLimit, cancelled, cancel) { c, b -> firstBudget = b; progress(c, b + b / 4) }
        if (cancelled() || cancel?.isCancelled == true || first.points.size <= 2) return first
        val total = firstBudget + firstBudget / 4
        val n = maxOf(1, first.points.size)
        val corridor = corridorM ?: thinCorridor(Geo.length(track))
        val r = fit(track, engine, activity, sacLimit, cancelled, cancel,
            { c, _ -> progress(firstBudget + minOf(c, n) * (firstBudget / 4) / n, total) }, corridor, first.points)
        return r.copy(calls = first.calls + r.calls)
    }

    /** From each point the farthest track sample the route reaches inside [corridor]; [fixed] points are always taken. */
    private fun greedy(t: List<GeoPoint>, along: DoubleArray, fixed: List<Int>, corridor: Double,
                       route: (Int, Int) -> List<GeoPoint>?, out: () -> Boolean, step: Double? = null, exact: Double = EXACT_M): List<Int> {
        val idx = arrayListOf(fixed.first())
        for ((from, to) in fixed.zipWithNext()) {
            var i = from
            var reach = step ?: FIRST_REACH_M
            while (i < to) {
                if (out()) { idx += to; break } // the budget is used: the rest as one leg
                fun at(m: Double) = (i + 1..to).firstOrNull { along[it] - along[i] >= m } ?: to
                var ok = i + 1
                var bad = -1
                var j = at(reach)
                while (true) {
                    if (fits(t, along, i, j, route(i, j), corridor)) { ok = j; if (j == to || step != null) break; j = at((along[j] - along[i]) * 2) }
                    else { bad = j; break }
                }
                while (bad > 0 && along[bad] - along[ok] > exact && bad - ok > 1 && !out()) {
                    val m = (ok + bad) / 2
                    if (fits(t, along, i, m, route(i, m), corridor)) ok = m else bad = m
                }
                if (ok == i + 1 && bad == i + 1) ok = i + 1 // not even the next sample: one short straight step
                idx += ok
                reach = step ?: maxOf(FIRST_REACH_M, along[ok] - along[i])
                i = ok
            }
        }
        return idx.distinct()
    }

    /** The route [l] between samples [i] and [j] stays inside [corridor] of the track, and the track inside it of the route. */
    private fun fits(t: List<GeoPoint>, along: DoubleArray, i: Int, j: Int, l: List<GeoPoint>?, corridor: Double): Boolean {
        if (l == null) return false
        // a route much longer than the track here leaves it for good (a detour round a lake), wherever it runs
        if (Geo.length(l) > (along[j] - along[i]) * 1.5 + corridor) return false
        val route = Grid(l, corridor)
        for (s in i..j) if (!route.near(t[s])) return false
        val track = Grid(t.subList(i, j + 1), corridor)
        for (p in l) if (!track.near(p)) return false
        return true
    }

    /** A polyline in a grid of [r]-sized cells: is a point within [r] of it. */
    private class Grid(private val line: List<GeoPoint>, private val r: Double) {
        private val lat0 = line.first().lat
        private val kx = 111_320.0 * cos(lat0 * kotlin.math.PI / 180.0); private val ky = 110_540.0
        private val xs = DoubleArray(line.size) { (line[it].lon - line[0].lon) * kx }
        private val ys = DoubleArray(line.size) { (line[it].lat - lat0) * ky }
        private val cells = HashMap<Long, MutableList<Int>>()
        init {
            for (s in 0 until line.size - 1) {
                val x0 = minOf(xs[s], xs[s + 1]); val x1 = maxOf(xs[s], xs[s + 1])
                val y0 = minOf(ys[s], ys[s + 1]); val y1 = maxOf(ys[s], ys[s + 1])
                for (cx in cell(x0)..cell(x1)) for (cy in cell(y0)..cell(y1)) cells.getOrPut(key(cx, cy)) { ArrayList() } += s
            }
            if (line.size == 1) cells.getOrPut(key(cell(0.0), cell(0.0))) { ArrayList() } += 0
        }
        private fun cell(v: Double) = floor(v / r).toLong()
        private fun key(cx: Long, cy: Long) = (cx shl 32) xor (cy and 0xffffffffL)
        fun near(p: GeoPoint): Boolean {
            val x = (p.lon - line[0].lon) * kx; val y = (p.lat - lat0) * ky
            val cx = cell(x); val cy = cell(y)
            for (dx in -1L..1L) for (dy in -1L..1L) for (s in cells[key(cx + dx, cy + dy)] ?: continue) {
                if (dist(x, y, s) <= r) return true
            }
            return false
        }
        private fun dist(x: Double, y: Double, s: Int): Double {
            if (s + 1 >= xs.size) return sqrt((x - xs[s]) * (x - xs[s]) + (y - ys[s]) * (y - ys[s]))
            val ax = xs[s]; val ay = ys[s]; val bx = xs[s + 1]; val by = ys[s + 1]
            val dx = bx - ax; val dy = by - ay; val len = dx * dx + dy * dy
            val f = if (len == 0.0) 0.0 else (((x - ax) * dx + (y - ay) * dy) / len).coerceIn(0.0, 1.0)
            val px = ax + f * dx - x; val py = ay + f * dy - y
            return sqrt(px * px + py * py)
        }
    }
}
