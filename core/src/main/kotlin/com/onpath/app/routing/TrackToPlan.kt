package com.onpath.app.routing

import com.onpath.app.data.Geo

/**
 * A GPX track (ridden, or from elsewhere) as a plannable route with as few route points as possible (owner:
 * "not 1000 points – the minimum, so I can plan with it afterwards"). Pure apart from the [RoutingEngine] calls;
 * blocking – call off the main thread.
 *
 * Start with start + goal (a round trip: + the point farthest from the start), route every leg with OUR router and
 * the plan's activity, and where the route leaves the track by more than [DEVIATION_M] (either way: the track not
 * covered, or the route wandering off) put one route point there – on the track, at the worst spot – and route the
 * two halves again. Repeat until every leg follows the track or [MAX_CALLS] routing calls are used. The track's points
 * are real positions on ways, so a route point taken from it lies on a way.
 */
object TrackToPlan {
    /** The route counts as following the track within this. */
    const val DEVIATION_M = 40.0
    /** One leg request when a [RouteCancel] is given (the cancel is what matters; this only bounds a stuck search). */
    const val LEG_TIMEOUT_MS = 120_000L
    /** The track is looked at in steps of this. */
    const val STEP_M = 25.0
    /** Start and goal this close = a round trip. */
    const val ROUND_TRIP_M = 80.0
    /** Routing calls at least; a long track gets one per [CALL_PER_M] ([maxCalls]). */
    const val MAX_CALLS = 60
    /**
     * A long track's call budget: one per this many metres (stage 0: München–Venedig, 564 km, needed 351
     * calls for 99.8 % – with 60 it followed the track 9 %).
     */
    const val CALL_PER_M = 1_500.0
    /**
     * A long track is first split every this many metres on the track (stage 0: the first calls of 564 km and its halves
     * took 44 of 62 s) – no call routes hundreds of km.
     */
    const val SEED_M = 25_000.0
    /** Route points never closer than this along the track (no point clusters on a messy GPS bit). */
    const val MIN_GAP_M = 75.0

    /** [fit]'s share before anything is known of the track: so many metres routed for so many metres of track. */
    private const val USUAL_ROUTED_M = 120_000.0
    private const val USUAL_M = 60_000.0
    /** What a routing call costs besides its length, as metres. */
    private const val CALL_M = 500.0

    data class Result(
        val points: List<GeoPoint>,
        /** Share (0..1) of the track within [DEVIATION_M] of the planned legs. */
        val follows: Double,
        val calls: Int,
        /** Legs that could not be routed (kept as they are; the plan shows them as straight legs). */
        val failedLegs: Int,
    )

    /** The routing calls a track of [lengthM] may use: [MAX_CALLS], more for a long one ([CALL_PER_M]). */
    fun maxCalls(lengthM: Double): Int = maxOf(MAX_CALLS, kotlin.math.ceil(lengthM / CALL_PER_M).toInt())

    /**
     * [progress] (calls made, the most calls this track may use) after each routing call – the browser's wait bar.
     */
    fun fit(track: List<GeoPoint>, engine: RoutingEngine, activity: Activity, sacLimit: Int = 3,
            cancelled: () -> Boolean = { false }, cancel: RouteCancel? = null,
            progress: (Int, Int) -> Unit = { _, _ -> },
            /** Routing calls at most; null = [maxCalls] by the track's length. */
            callLimit: Int? = null,
            /** 0..1 after each leg: the metres routed, of those the track still open is likely to need. */
            share: (Double) -> Unit = {}): Result {
        val t = resample(track, STEP_M)
        if (t.size < 2) return Result(t, 1.0, 0, 0)
        val along = Geo.cumulative(t)
        val idx = sortedSetOf(0, t.lastIndex)
        val maxCalls = callLimit ?: maxCalls(along.last())
        // a long track: a point on it every SEED_M first (they lie on ways, as every track point)
        var next = SEED_M
        for (k in 1 until t.lastIndex) if (along[k] >= next && along.last() - along[k] >= SEED_M / 2) { idx += k; next = along[k] + SEED_M }
        if (Geo.distance(t.first(), t.last()) < ROUND_TRIP_M && t.size > 4) {
            idx += t.indices.maxBy { Geo.distance(t.first(), t[it]) } // a round trip: start = goal + the far point
        }
        val legLines = HashMap<Pair<Int, Int>, List<GeoPoint>?>()
        var calls = 0
        var failed = 0
        fun line(i: Int, j: Int): List<GeoPoint>? = legLines.getOrPut(i to j) {
            calls++
            try {
                // [cancel] (the app's Cancel button) also stops the request that runs
                val r = if (cancel == null) engine.route(listOf(t[i], t[j]), activity, sacLimit)
                    else engine.route(listOf(t[i], t[j]), activity, sacLimit, RouteLimits(LEG_TIMEOUT_MS, cancel))
                r.points.takeIf { it.size >= 2 }
            }
            catch (e: RoutingException) { null } // expected: no route for this leg – split half-way or count it failed
            finally { progress(calls, maxCalls) }
        }
        // legs to check, in track order; a split adds its two halves
        val todo = ArrayDeque<Pair<Int, Int>>()
        idx.zipWithNext().forEach { todo += it }
        // [share]: the metres routed for a metre of track so far (at first [USUAL_ROUTED_M] for [USUAL_M]) tell what the open
        // ones still need; a long leg takes the router longer, so it moves the bar further
        var closedM = 0.0; var routedM = 0.0; var told = 0.0
        fun tell(legM: Double) {
            val now = legM + CALL_M
            routedM += now
            val left = (USUAL_ROUTED_M + routedM) / (USUAL_M + closedM) * (along.last() - closedM).coerceAtLeast(0.0)
            told += (1 - told) * now / (now + left)
            share(told)
        }
        // the halves of a leg without a route: tried once, never halved again (field: with the routing data
        // refused, every leg failed and was halved down to MIN_GAP_M – 1 171 points)
        val halves = HashSet<Pair<Int, Int>>()
        while (todo.isNotEmpty() && calls < maxCalls && !cancelled() && cancel?.isCancelled != true) {
            val (i, j) = todo.removeFirst()
            if (j - i < 2) { closedM += along[j] - along[i]; continue }
            val l = line(i, j)
            val split = if (l == null) {
                // no route between them: try a point half-way once (a gap in the ways, a ferry …)
                if ((i to j) in halves) null else (i + j) / 2
            } else worst(t, along, i, j, l)
            if (split == null || split - i < 1 || j - split < 1 ||
                (l == null && (along[split] - along[i] < MIN_GAP_M || along[j] - along[split] < MIN_GAP_M))) {
                if (l == null) failed++
                closedM += along[j] - along[i]
                tell(along[j] - along[i])
                continue
            }
            idx += split
            if (l == null) { halves += i to split; halves += split to j }
            todo.addFirst(split to j); todo.addFirst(i to split)
            tell(along[j] - along[i])
        }
        share(1.0)
        val pts = idx.map { t[it] }
        // how well the plan follows the track (legs already routed; unrouted ones count as not followed)
        var near = 0
        val ids = idx.toList()
        for (k in 0 until ids.size - 1) {
            val l = legLines[ids[k] to ids[k + 1]] ?: if (ids[k + 1] - ids[k] < 2) listOf(t[ids[k]], t[ids[k + 1]]) else null
            for (s in ids[k]..ids[k + 1]) if (l != null && Geo.distanceToLine(t[s].lat, t[s].lon, l) <= DEVIATION_M) near++
        }
        val total = t.size + ids.size - 2
        return Result(pts, if (total > 0) near.toDouble() / total else 1.0, calls, failed)
    }

    /**
     * The track sample in i..j to split at: where track and route [l] are farthest apart (either way), skipping spots
     * closer than [MIN_GAP_M] to the leg's ends (else a worst spot right at the start is skipped and a detour further
     * on is never looked at). Null when they agree.
     */
    private fun worst(t: List<GeoPoint>, along: DoubleArray, i: Int, j: Int, l: List<GeoPoint>): Int? {
        val cand = HashMap<Int, Double>()
        // the track not covered by the route
        for (k in i + 1 until j) {
            val d = Geo.distanceToLine(t[k].lat, t[k].lon, l)
            if (d > DEVIATION_M) cand[k] = maxOf(cand[k] ?: 0.0, d)
        }
        // the route wandering off the track: split at the track sample nearest to that spot
        val part = t.subList(i, j + 1)
        for (p in l) {
            val d = Geo.distanceToLine(p.lat, p.lon, part)
            if (d > DEVIATION_M) {
                val k = (i + 1 until j).minByOrNull { Geo.distance(t[it], p) } ?: continue
                cand[k] = maxOf(cand[k] ?: 0.0, d)
            }
        }
        return cand.entries.sortedByDescending { it.value }.map { it.key }
            .firstOrNull { along[it] - along[i] >= MIN_GAP_M && along[j] - along[it] >= MIN_GAP_M }
    }

    /**
     * The part of [track] from [fromM] to [toM] along it (the trim handles, multi-day tours stage 3, owner:
     * „Anfang und Ende zuschneiden“): its own points between, the two ends put on the track where they fall. The ends
     * are clamped to the track and swapped when given the other way round; fewer than two points → the track as it is.
     */
    fun cut(track: List<GeoPoint>, fromM: Double, toM: Double): List<GeoPoint> {
        if (track.size < 2) return track
        val along = Geo.cumulative(track)
        val a = minOf(fromM, toM).coerceIn(0.0, along.last()); val b = maxOf(fromM, toM).coerceIn(0.0, along.last())
        fun at(m: Double): GeoPoint {
            val hi = along.indexOfFirst { it >= m }.let { if (it < 0) track.lastIndex else it }
            if (hi == 0) return track[0]
            val lo = hi - 1; val span = along[hi] - along[lo]
            val f = if (span > 0) (m - along[lo]) / span else 0.0
            val p = track[lo]; val q = track[hi]
            val pe = p.ele; val qe = q.ele
            val ele = if (pe != null && qe != null) pe + (qe - pe) * f else pe ?: qe
            return GeoPoint(p.lat + (q.lat - p.lat) * f, p.lon + (q.lon - p.lon) * f, ele)
        }
        val out = ArrayList<GeoPoint>()
        out += at(a)
        for (k in track.indices) if (along[k] > a && along[k] < b) out += track[k]
        out += at(b)
        return if (out.size >= 2 && b > a) out else track
    }

    /**
     * "An die Route anhängen" (multi-day tours §3.3): the route points [add] of another track after the plan's [points].
     * The joint is a normal point. When [add]'s end lies nearer the plan's last point than its start, it is turned round
     * (the track runs the other way); its first point is left out when it lies within [MIN_GAP_M] of the plan's last
     * point (the same place twice). An empty plan takes [add] as it is.
     */
    fun append(points: List<GeoPoint>, add: List<GeoPoint>): List<GeoPoint> {
        if (points.isEmpty() || add.isEmpty()) return points + add
        val end = points.last()
        val a = if (add.size > 1 && Geo.distance(end, add.last()) < Geo.distance(end, add.first())) add.reversed() else add
        val rest = if (Geo.distance(end, a.first()) <= MIN_GAP_M) a.drop(1) else a
        return points + rest
    }

    /** The track every [stepM] (its own points kept where they are closer – no smoothing of corners). */
    fun resample(track: List<GeoPoint>, stepM: Double): List<GeoPoint> {
        if (track.size < 2) return track
        val out = arrayListOf(track.first())
        var acc = 0.0
        for (k in 1 until track.size) {
            acc += Geo.distance(track[k - 1], track[k])
            if (acc >= stepM) { out += track[k]; acc = 0.0 }
        }
        if (out.last() != track.last()) out += track.last()
        return out
    }
}
