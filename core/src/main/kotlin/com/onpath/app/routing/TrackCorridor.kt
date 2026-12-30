package com.onpath.app.routing

import com.onpath.app.data.Geo
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.sqrt

/**
 * A GPX track as a plan with the fewest route points (owner: „optimised for the fewest plan points – the plan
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
    /** The first pass's call limit for a day tour: a cap against a run-away, far above what a day tour needs. */
    const val DAY_FIRST_CALLS = 5_000
    /** [thinned]'s progress runs to this. */
    private const val STEPS = 1_000
    /** How many points on a leg without a usable route may go (an island the track visited by boat has a few). */
    const val BAD_WINDOW = 6
    /** A leg's extra length beyond which it is no way but an absurd detour (also beyond half the track there). */
    const val ABSURD_M = 1_000.0
    /** The steps tried from a point where nothing keeps to the corridor ([noDetourStep]), nearest first (the least of the track skipped). */
    private val DETOUR_STEPS_M = doubleArrayOf(TrackToPlan.MIN_GAP_M, 150.0, 250.0, 500.0, 1_000.0, 2_000.0, 4_000.0, 8_000.0)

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
            /** Last pass: go round gaps closely and back to the track ([TrackMend]; the import). */
            mend: Boolean = false,
            /** The import's bar, told how much work each pass has and how far it is (with [startFrom]). */
            bar: ImportBar? = null,
            /** Fixed steps along the track instead of the galloping reach (halving only where a step does not fit; the clean-up joins them). */
            stepM: Double? = null,
            /** Halving stops when the reach is known this exactly. */
            exactM: Double = EXACT_M): TrackToPlan.Result {
        val t = TrackToPlan.resample(track, TrackToPlan.STEP_M)
        if (t.size < 2) return TrackToPlan.Result(t, 1.0, 0, 0)
        val along = Geo.cumulative(t)
        val total = along.last()
        // calls per pass: one a km; a day tour (short legs, quick calls) up to [DAY_CALLS_PER_KM] – it follows its track
        // to the end (≥ 99 %, captain), never stopped by the budget half-way
        val perKm = if (total <= THIN_EXACT_UP_TO_M) DAY_CALLS_PER_KM else 1
        // a day tour has no call budget that could run out before the tour does (owner: „lieber länger
        // rechnen … man muss sich auf die GPX-Anpassung verlassen können“); a long tour one a km per pass
        val budget = if (total <= THIN_EXACT_UP_TO_M) Int.MAX_VALUE / 8
            else maxOf(TrackToPlan.MAX_CALLS, kotlin.math.ceil(total / 1_000.0 * perKm).toInt())
        var calls = 0
        var lines = HashMap<Pair<Int, Int>, List<GeoPoint>?>()
        var pts = t; var m = along // the track the plan's points are numbers of (the last pass has more places on it)
        fun stopped() = cancelled() || cancel?.isCancelled == true
        fun route(i: Int, j: Int): List<GeoPoint>? = lines.getOrPut(i to j) {
            calls++
            try {
                val r = if (cancel == null) engine.route(listOf(pts[i], pts[j]), activity, sacLimit)
                    else engine.route(listOf(pts[i], pts[j]), activity, sacLimit, RouteLimits(TrackToPlan.LEG_TIMEOUT_MS, cancel))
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
            // a leg of the start points that leaves the corridor (the first pass ran out of calls before it – field:
            // a day tour's last 15 km beside the track) gets its points here, by the farthest reach
            val start = calls
            val out = { calls - start >= budget * 2 || stopped() }
            val fixedUp = ArrayList<Int>().apply { add(from.first()) }
            for ((a, b) in from.zipWithNext()) {
                if (total > 0) bar?.at(ImportBar.Pass.CLOSE, along[a] / total)
                if (out() || fits(t, along, a, b, route(a, b), corridor)) fixedUp += b
                else fixedUp += greedy(t, along, listOf(a, b), corridor, ::route, out) { if (total > 0) bar?.at(ImportBar.Pass.CLOSE, along[it] / total) }.drop(1)
            }
            idx = fixedUp.distinct()
            if (bar != null && !stopped()) {
                bar.at(ImportBar.Pass.CLOSE, 1.0)
                // the gaps are known from here on: the last pass counts by their length (no routing call for it)
                if (mend) bar.work(ImportBar.Pass.MEND, TrackMend(t, along, fixed, { a, b -> lines[a to b] }, ::stopped, { _, _ -> emptyList() }).gapM(idx))
            }
        } else while (true) {
            val start = calls
            idx = greedy(t, along, fixed.sorted(), corridor, ::route, { calls - start >= budget * 2 || stopped() }, stepM, exactM)
            if (idx.size <= CAP || corridor >= MAX_CORRIDOR_M || stopped()) break
            corridor = minOf(MAX_CORRIDOR_M, corridor * 2)
        }
        // clean-up: a point the route does without goes (not the fixed ones) – passes until none goes any more
        val kept = idx.toMutableList()
        val cleanStart = calls
        var pass = ImportBar.Pass.CLEAN
        do {
            val before = kept.size
            var k = 1
            while (k < kept.size - 1 && !stopped() && calls - cleanStart < budget) {
                val a = kept[k - 1]; val b = kept[k + 1]
                if (total > 0) bar?.at(pass, along[kept[k]] / total)
                if (kept[k] !in fixed && fits(t, along, a, b, route(a, b), corridor)) kept.removeAt(k) else k++
            }
            bar?.at(pass, 1.0)
            // the next pass only routes the legs that are new
            pass = ImportBar.Pass.AGAIN
            bar?.work(pass, if (kept.size == before) 0.0 else (1 until kept.size - 1).sumOf { n ->
                if (kept[n] in fixed || (kept[n - 1] to kept[n + 1]) in lines) 0.0 else along[kept[n + 1]] - along[kept[n - 1]] })
        } while (kept.size < before && !stopped() && calls - cleanStart < budget) // again until nothing more goes (owner)
        // every leg once more against the track (captain): one that leaves the corridor gets its points back
        if (!stopped()) {
            val checkStart = calls
            val out = { calls - checkStart >= budget || stopped() } // a long tour: its budget; a day tour: none
            val checked = ArrayList<Int>().apply { add(kept.first()) }
            for ((a, b) in kept.zipWithNext()) {
                if (b - a < 2 || fits(t, along, a, b, route(a, b), corridor) || route(a, b) == null) checked += b
                else checked += greedy(t, along, listOf(a, b), corridor, ::route, out).drop(1)
            }
            kept.clear(); kept += checked.distinct()
        }
        // a leg without a route (its two points snap to one spot, or the router finds nothing between them) loses one of
        // its points when the leg round it then has a route – never a straight leg where a way exists (captain)
        // … and a leg that only exists as an absurd detour (a point on an island the track reached by boat, the far side
        // of a river: 79 m of track routed as 17 km on a sample hike) counts as none: its point goes
        fun usable(i: Int, j: Int): Boolean = route(i, j)?.let { Geo.length(it) - (along[j] - along[i]) <= maxOf(ABSURD_M, 0.5 * (along[j] - along[i])) } == true
        run {
            var k = 1
            while (k < kept.size && !stopped()) {
                val a = kept[k - 1]
                if (usable(a, kept[k])) { k++; continue }
                // the nearest later point (a few on) the route reaches from [a]: the points between go (none fixed)
                val m = (k + 1 until minOf(kept.size, k + BAD_WINDOW)).firstOrNull { m ->
                    (k until m).none { kept[it] in fixed } && usable(a, kept[m]) }
                if (m != null) { repeat(m - k) { kept.removeAt(k) }; continue }
                // or an earlier one that reaches [kept[k]]: [a] (and those between) go
                val e = (k - 2 downTo maxOf(0, k - BAD_WINDOW)).firstOrNull { e ->
                    (e + 1 until k).none { kept[it] in fixed } && usable(kept[e], kept[k]) }
                if (e != null) { repeat(k - 1 - e) { kept.removeAt(e + 1) }; k = e + 1; continue }
                k++ // the map has no way here at all: the planner shows the leg straight, honestly
            }
        }
        if (mend && !stopped()) {
            bar?.work(ImportBar.Pass.AGAIN, 0.0)
            // a long straight step of the file gets places on it: the way there may only be taken when a point says so
            val place = IntArray(t.size)
            val dense = ArrayList<GeoPoint>(t.size)
            for (k in t.indices) {
                if (k > 0) {
                    val n = (Geo.distance(t[k - 1], t[k]) / TrackMend.PLACE_M).toInt()
                    if (n >= 2) for (s in 1 until n) dense += GeoPoint(t[k - 1].lat + (t[k].lat - t[k - 1].lat) * s / n, t[k - 1].lon + (t[k].lon - t[k - 1].lon) * s / n)
                }
                place[k] = dense.size; dense += t[k]
            }
            val inDense = HashMap<Pair<Int, Int>, List<GeoPoint>?>()
            lines.forEach { (leg, l) -> inDense[place[leg.first] to place[leg.second]] = l }
            lines = inDense; pts = dense; m = Geo.cumulative(dense)
            val none = { stopped() }
            val mended = TrackMend(pts, m, fixed.map { place[it] }.toSet(), ::route, ::stopped,
                { a, b -> greedy(pts, m, listOf(a, b), TrackToPlan.DEVIATION_M, ::route, none) }, bar).mend(kept.map { place[it] })
            kept.clear(); kept += mended
            val ends = fixed.map { place[it] }; fixed.clear(); fixed += ends
        }
        // never over the cap (legs without a route are never dropped by the clean-up): evenly fewer, start, goal and the
        // fixed points kept (field: 1 171 points from a refused download could not be saved)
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
            for (s in a..b) if (g.near(pts[s])) near++
        }
        val n = pts.size + kept.size - 2
        return TrackToPlan.Result(kept.map { pts[it] }, if (n > 0) near.toDouble() / n else 1.0, calls, failed)
    }

    /** The clean-up corridor of the import ([thinned]): a day tour stays exact, a longer one takes a parallel way up to here. */
    const val THIN_LONG_M = 150.0
    /** Up to this length the import thins in [TrackToPlan.DEVIATION_M]: a day tour, also a long bike day (captain: 100 km; a 101.6 km sample tour followed only 98.3 % with 150 m) */
    const val THIN_EXACT_UP_TO_M = 150_000.0

    /** Routing calls a km a day tour's pass may use (a cap, not a target: most tours need far fewer). */
    const val DAY_CALLS_PER_KM = 5

    /** The import's clean-up corridor for a track of [lengthM]. */
    fun thinCorridor(lengthM: Double): Double = if (lengthM <= THIN_EXACT_UP_TO_M) TrackToPlan.DEVIATION_M else THIN_LONG_M

    /**
     * A GPX track as a plan – the import of app and planner (captain, measured „F150“: Chriss' 2 691 km tour
     * 470 → 210 points, follows 98.9 %, ~1.9× the time): [TrackToPlan.fit]'s short legs first, then only the clean-up
     * pass in [corridorM] (default [thinCorridor]) – each point the route between its neighbours does without goes.
     * At last [TrackMend]: gaps gone round closely, no way beside the track
     * where the track itself may be taken (Chriss 2026-12-27). [progress] (done, of how many) runs once over the passes,
     * by the length of what is routed ([ImportBar]), never back.
     */
    fun thinned(track: List<GeoPoint>, engine: RoutingEngine, activity: Activity, sacLimit: Int = 3, corridorM: Double? = null,
                cancelled: () -> Boolean = { false }, cancel: RouteCancel? = null,
                /** The bar that ran while the routing data loaded ([ImportBar.load]) goes on, telling its own [ImportBar.say]; null = one from 0, told to [progress]. */
                loadBar: ImportBar? = null,
                progress: (Int, Int) -> Unit = { _, _ -> }): TrackToPlan.Result {
        var said = 0
        val bar = loadBar ?: ImportBar(Geo.length(track)) { share ->
            val now = (share * STEPS).toInt().coerceIn(0, STEPS)
            // a cancelled run ends its passes early: no progress to tell
            if (now > said && !cancelled() && cancel?.isCancelled != true) { said = now; progress(now, STEPS) }
        }
        // a day tour: the first pass splits until the plan follows its track, no call limit that could run out before the
        // tour does; a long tour: its usual limit, then the corridor pass repairs what it left
        val day = Geo.length(track) <= THIN_EXACT_UP_TO_M
        val first = TrackToPlan.fit(track, engine, activity, sacLimit, cancelled, cancel,
            callLimit = if (day) DAY_FIRST_CALLS else null, share = { bar.at(ImportBar.Pass.FIRST, it) })
        if (cancelled() || cancel?.isCancelled == true || first.points.size <= 2) return first
        bar.gaps(Geo.length(track) * (1 - first.follows) * ImportBar.GAP_PER_MISSED)
        val corridor = corridorM ?: thinCorridor(Geo.length(track))
        val r = fit(track, engine, activity, sacLimit, cancelled, cancel, corridorM = corridor, startFrom = first.points,
            mend = true, bar = bar)
        return r.copy(calls = first.calls + r.calls)
    }

    /** From each point the farthest track sample the route reaches inside [corridor]; [fixed] points are always taken. */
    internal fun greedy(t: List<GeoPoint>, along: DoubleArray, fixed: List<Int>, corridor: Double,
                       route: (Int, Int) -> List<GeoPoint>?, out: () -> Boolean, step: Double? = null, exact: Double = EXACT_M,
                       /** The sample reached. */
                       reached: (Int) -> Unit = {}): List<Int> {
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
                // nothing fits beyond a few metres (the track runs where the router may not: a one-way street, the
                // other carriageway, a missing path): never a leg between two neighbouring samples – its route loops
                // round the block (field: legs of 30 m routed as 0.3–7.7 km, the plan 20 % longer). A leg
                // without a detour is taken instead, beside the track there (the planner shows that part in colour).
                if (ok != to && along[ok] - along[i] < TrackToPlan.MIN_GAP_M) ok = noDetourStep(t, along, i, to, route)
                idx += ok
                reach = step ?: maxOf(FIRST_REACH_M, along[ok] - along[i])
                i = ok
                reached(i)
            }
        }
        return idx.distinct()
    }

    /** The route [l] between samples [i] and [j] stays inside [corridor] of the track, and the track inside it of the route. */
    /**
     * From [i], where no leg keeps to the corridor: the nearest of a few steps along the track whose route is no detour
     * (not much longer than the track there) – a stretch the router may not take (a one-way street, a path closed to
     * bikes) is crossed by one leg, never cut into legs that loop round it; none such → the one with the smallest detour.
     * Never shorter than [TrackToPlan.MIN_GAP_M] (unless [to] is nearer).
     */
    private fun noDetourStep(t: List<GeoPoint>, along: DoubleArray, i: Int, to: Int, route: (Int, Int) -> List<GeoPoint>?): Int {
        fun at(m: Double) = (i + 1..to).firstOrNull { along[it] - along[i] >= m } ?: to
        var best = -1; var bestExtra = Double.MAX_VALUE
        for (m in DETOUR_STEPS_M) {
            val j = at(m)
            val l = route(i, j) ?: continue // no route at all: never a point there
            val extra = Geo.length(l) - (along[j] - along[i])
            if (extra > maxOf(ABSURD_M, 0.5 * (along[j] - along[i]))) continue // an absurd detour: no point there either
            if (noDetour(t, along, i, j, l)) return j
            if (extra < bestExtra) { bestExtra = extra; best = j }
        }
        return if (best >= 0) best else at(TrackToPlan.MIN_GAP_M)
    }

    /** A route [l] between samples [i] and [j] that is not much longer than the track there. */
    private fun noDetour(t: List<GeoPoint>, along: DoubleArray, i: Int, j: Int, l: List<GeoPoint>?): Boolean =
        l != null && Geo.length(l) - (along[j] - along[i]) <= (along[j] - along[i]) * 0.25 + 50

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

    private const val EDGE_M = 0.001

    /** A polyline in a grid of [r]-sized cells: is a point within [r] of it. */
    internal class Grid(private val line: List<GeoPoint>, private val r: Double) {
        private val lat0 = line.first().lat
        private val kx = 111_320.0 * cos(lat0 * kotlin.math.PI / 180.0); private val ky = 110_540.0
        private val xs = DoubleArray(line.size) { (line[it].lon - line[0].lon) * kx }
        private val ys = DoubleArray(line.size) { (line[it].lat - lat0) * ky }
        private val cells = HashMap<Long, MutableList<Int>>()
        init {
            for (s in 0 until line.size - 1) {
                // column by column only the cells the piece runs through: the whole box of a long straight step (a train ride in
                // the recording's pause, a ferry) is millions of cells – out of memory on a phone
                val a = if (xs[s] <= xs[s + 1]) s else s + 1; val b = if (a == s) s + 1 else s
                val low = cell(minOf(ys[a], ys[b])); val high = cell(maxOf(ys[a], ys[b]))
                val from = cell(xs[a]); val to = cell(xs[b]); val rise = if (to > from) (ys[b] - ys[a]) / (xs[b] - xs[a]) else 0.0
                for (cx in from..to) {
                    val ya = if (cx == from) ys[a] else ys[a] + (cx * r - xs[a]) * rise
                    val yb = if (cx == to) ys[b] else ys[a] + ((cx + 1) * r - xs[a]) * rise
                    // a hair more on both sides (rounding), never past the piece's ends
                    for (cy in maxOf(low, cell(minOf(ya, yb) - EDGE_M))..minOf(high, cell(maxOf(ya, yb) + EDGE_M))) cells.getOrPut(key(cx, cy)) { ArrayList() } += s
                }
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
