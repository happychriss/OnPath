package com.onpath.app.routing

import com.onpath.app.data.Geo
import com.onpath.app.time.PaceModel
import com.onpath.app.time.TimeEstimate

/**
 * A loaded route's line at once (owner, "saved routes load without routing again";
 * docs/design/long-bike-routes.md "Saved routes"). Loading a saved route, a Zuletzt draft, a done tour's plan copy or a
 * browser plan:
 * - every leg fresh in the [LegCache] (memory or the phone's leg store, data/LegFiles) → no stand-in: the plan run
 *   takes the legs from there, no router run, the same line ([preview] = null);
 * - else a stand-in line for the time the run routes the other legs: per leg the stored leg even if stale (routed on
 *   older routing data / an older app), else the stored line's piece between the two points ([split]) – a save from
 *   before the leg store, or legs the store let go. Only when every leg has one and the line belongs to these points
 *   (each point within [TOLERANCE_M] of it, in order); else none – the run routes as before.
 *
 * The stand-in is never taken as the route: it carries no way attributes where it comes from the stored line, so the
 * plan run always follows and replaces it (the app says so when the new line differs). Pure.
 */
object StoredLine {
    /** A plan point this far from the stored line (m): the line is not this plan's (a via correction cuts ≤ 400 m). */
    const val TOLERANCE_M = 500.0

    /** Points × line points beyond this: no stand-in ([split]'s table stays a few MB). */
    private const val MAX_CELLS = 4_000_000L

    /**
     * [route] = the stand-in, [stale] = legs from the store routed on other data, [fromLine] = legs cut from the stored line.
     * [day] = the stand-in is one day of a multi-day trip (My routes' day sheet): the numbers the plan sheet shows until the
     * run's route replaces it ([dayShown]); null = any other route – its line's model time as before.
     */
    class Preview(val route: PlannedRoute, val stale: Int, val fromLine: Int, val day: Day? = null) {
        /** The same stand-in as day [d] of a trip. */
        fun forDay(d: Day) = Preview(route, stale, fromLine, d)
    }

    /**
     * One day of a trip opened as the plan (field S10, rule 2: only computed things show numbers): [numbers] = that
     * day's numbers as its day sheet shows them – the planner's (or the phone's own of a day changed here) on a line that is no
     * route of this phone, the phone's own along a line it routed; null = the day knows none.
     */
    class Day(val numbers: DayNumbers?)

    /** A day's km, ↑ / ↓ m and moving time (s, not rounded). */
    data class DayNumbers(val distanceM: Double, val ascentM: Double, val descentM: Double, val timeS: Double) {
        constructor(f: DayFacts) : this(f.distanceM.toDouble(), f.ascentM.toDouble(), f.descentM.toDouble(), f.timeS.toDouble())
    }

    /**
     * What a trip day's stand-in [route] shows until it is routed: exactly the day's numbers (the time rounded as every planned
     * time, [com.onpath.app.time.TimeEstimate.round] – the day sheet's „4 h 10“), never a time worked out along the stored line,
     * which has no way attributes where it is the planner's overview line; a day without numbers shows none
     * ([PlannedRoute.numbersKnown]). The line stays the stand-in's. Pure.
     */
    fun dayShown(route: PlannedRoute, day: Day): PlannedRoute = day.numbers?.let { n ->
        route.copy(distanceM = n.distanceM, ascentM = n.ascentM, descentM = n.descentM,
            durationS = TimeEstimate.round(n.timeS), numbersKnown = true, dayStandIn = true)
    } ?: route.copy(numbersKnown = false, dayStandIn = true)

    /**
     * The stand-in for [via] with [activity] / [sac] (see the object); [line] = the stored line (the activity and T level
     * it was routed with are the plan's – the caller checks), empty = none. null = no stand-in needed or none possible.
     */
    fun preview(via: List<GeoPoint>, activity: Activity, sac: Int, pinned: Set<Int>, legs: LegCache,
                line: List<GeoPoint>): Preview? {
        if (via.size < 2) return null
        if ((0 until via.size - 1).all { legs.has(via[it], via[it + 1], activity, sac) }) return null
        val s = standInLegs(via, activity, sac, line, known = { legs.stale(via[it], via[it + 1], activity, sac) },
            fresh = { legs.has(via[it], via[it + 1], activity, sac) }) ?: return null
        val route = Planner(NoRouter, legs = s.legs).plan(via, activity, sac, pinned)
        return Preview(route, s.stale, s.fromLine)
    }

    /** Every leg of the expanded [plan] fresh in [legs] (a leg that touches an anchor: its cut leg or the plain one, §8.9). */
    fun allFresh(plan: ExpandedPlan, activity: Activity, sac: Int, legs: LegCache): Boolean =
        (0 until plan.points.size - 1).all { legs.lookupLeg(plan, it, activity, sac) != null }

    /**
     * [preview] over an [ExpandedPlan] (§8.1): one leg per leg of the expanded list, the stored leg even if stale
     * ([LegCache.staleLeg]) else the piece of [line] between its two points. The stand-in is planned from the same
     * [ExpandedPlan]; its legs sit under plain keys in a cache sized for all of them, which a leg that touches an anchor
     * also reads. Counts and fall-backs as the plain [preview].
     */
    fun preview(plan: ExpandedPlan, activity: Activity, sac: Int, legs: LegCache, line: List<GeoPoint>): Preview? {
        val via = plan.points
        if (via.size < 2 || plan.visibleCount < 2) return null
        if (allFresh(plan, activity, sac, legs)) return null
        val s = standInLegs(via, activity, sac, line, known = { legs.staleLeg(plan, it, activity, sac) },
            fresh = { legs.lookupLeg(plan, it, activity, sac) != null }) ?: return null
        return Preview(Planner(NoRouter, legs = s.legs).plan(plan, activity, sac), s.stale, s.fromLine)
    }

    private class StandInLegs(val legs: LegCache, val stale: Int, val fromLine: Int)

    /**
     * The stand-in's legs for both [preview]s: leg i is the stored leg [known] (counted stale unless [fresh]), else the
     * piece of [line] between its two points ([split]). null = [line] has no piece for a leg.
     */
    private inline fun standInLegs(via: List<GeoPoint>, activity: Activity, sac: Int, line: List<GeoPoint>,
                                   known: (Int) -> RouteResult?, fresh: (Int) -> Boolean): StandInLegs? {
        val n = via.size - 1
        var pieces: List<List<GeoPoint>>? = null
        var piecesTried = false
        val temp = LegCache(capacity = n + 1)
        var stale = 0; var fromLine = 0
        for (i in 0 until n) {
            val stored = known(i)
            val leg = if (stored != null) { if (!fresh(i)) stale++; stored } else {
                if (!piecesTried) { pieces = split(via, line); piecesTried = true }
                val p = pieces?.get(i) ?: return null
                fromLine++
                val (up, down) = Planner.climb(p)
                val d = Geo.length(p)
                RouteResult(p, d, up, down, PaceModel.seconds(d, up, activity), matched = listOf(p.first(), p.last()))
            }
            temp.put(via[i], via[i + 1], activity, sac, leg)
        }
        return StandInLegs(temp, stale, fromLine)
    }

    /**
     * [line] cut into one piece per leg between [via]: each point at the line point nearest to it, in order (the
     * smallest sum of distances; the first point at the line's start, the last at its end). null when a point is
     * farther than [toleranceM] from its spot – the line is not this plan's.
     */
    fun split(via: List<GeoPoint>, line: List<GeoPoint>, toleranceM: Double = TOLERANCE_M): List<List<GeoPoint>>? {
        val m = line.size; val k = via.size
        // no more line points than plan points: the points themselves (a browser plan not routed yet, a copy without
        // its line, a straight plan) – no routed line to show
        if (k < 2 || m <= k || k.toLong() * m > MAX_CELLS) return null
        if (Geo.distance(via.first(), line.first()) > toleranceM || Geo.distance(via.last(), line.last()) > toleranceM) return null
        // cost[j] for the current point = its distance to line[j] + the best of the points before at an index ≤ j
        val from = Array(k) { IntArray(m) }
        var cost = DoubleArray(m) { if (it == 0) 0.0 else Double.POSITIVE_INFINITY }
        for (p in 1 until k) {
            val next = DoubleArray(m)
            var best = Double.POSITIVE_INFINITY; var bestJ = 0
            for (j in 0 until m) {
                if (cost[j] < best) { best = cost[j]; bestJ = j }
                next[j] = if (p == k - 1 && j != m - 1) Double.POSITIVE_INFINITY else best + Geo.fastDistance(via[p], line[j])
                from[p][j] = bestJ
            }
            cost = next
        }
        val cut = IntArray(k)
        cut[k - 1] = m - 1
        for (p in k - 1 downTo 1) cut[p - 1] = from[p][cut[p]]
        for (p in 1 until k - 1) if (Geo.distance(via[p], line[cut[p]]) > toleranceM) return null
        return (0 until k - 1).map { i ->
            val a = cut[i]; val b = cut[i + 1]
            if (b > a) line.subList(a, b + 1).toList() else listOf(line[a], line[a])
        }
    }

    /** Never asked: every leg of a stand-in is in its cache. */
    private object NoRouter : RoutingEngine {
        override fun route(waypoints: List<GeoPoint>, activity: Activity, sacLimit: Int): RouteResult =
            throw RoutingException("no router for a stand-in line")
    }
}
