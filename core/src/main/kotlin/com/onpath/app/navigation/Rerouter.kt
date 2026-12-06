package com.onpath.app.navigation

import com.onpath.app.data.Geo
import com.onpath.app.debug.Problems
import com.onpath.app.debug.UserText
import com.onpath.app.routing.Activity
import com.onpath.app.routing.GeoPoint
import com.onpath.app.routing.RouteCancel
import com.onpath.app.routing.RouteCost
import com.onpath.app.routing.RouteLimits
import com.onpath.app.routing.RouteResult
import com.onpath.app.routing.RoutingEngine
import com.onpath.app.routing.withTrails
import com.onpath.app.routing.RoutingException
import com.onpath.app.routing.StraightLineEngine
import com.onpath.app.time.RouteTimes

/**
 * "Take new route" (owner: compute it completely new, like Google Maps): for a plan with stops, a fresh
 * route from the position via the stops not yet passed to the destination ([fresh]) – the old line no longer counts.
 * A followed track (no stops), or when the fresh route cannot be found, falls back to the way back below.
 *
 * Way back: finds a way back onto the original line ahead (docs/plan-auto-reroute.md §5, option C). Blocking – call it on a
 * background thread. At most [RerouteTargets.MAX_CANDIDATES] short engine requests ([PER_REQUEST_MS] each,
 * [TOTAL_MS] together); the candidate with the lowest "way back + rest of the original" time wins (ties → nearer).
 * Candidates whose way back would skip much of the route ahead (round trip end, out-and-back) are not taken.
 * The rest of the original line stays exactly as planned. Never throws.
 *
 * The next stop (owner 2026-10-30, §5.4): both ways – the fresh route and the way back – also try leaving out the
 * next stop when it is an ordinary route point; [StopSkip] decides via / skip / ask. A skip is in [Found.skipStop];
 * an open question carries the way via the stop in [Found.ask].
 */
class Rerouter(private val engine: RoutingEngine, private val clock: () -> Long = System::currentTimeMillis) {

    data class Request(
        val position: GeoPoint,
        val original: NavLine,
        /** Progress on the original line when the user left it. */
        val progressM: Double,
        val stops: List<NavStop>,
        val visited: Set<Int>,
        val activity: Activity,
        val sac: Int,
        val perRequestMs: Long = PER_REQUEST_MS,
        val totalMs: Long = TOTAL_MS,
        /**
         * "Guide me" before the route was ever reached ([NavPrompt.FarStart], owner 2026-10-31): here → the start → all
         * points → the destination ([leadThere]); nothing counts as passed.
         */
        val toStart: Boolean = false,
        /**
         * The user's latest positions, oldest first (the last half minute): a fresh route that leads back over the metres
         * just walked is tried on the way one is going too ([Onward], field tour 221). Empty = no direction known.
         */
        val recent: List<GeoPoint> = emptyList(),
        /** The followed plan's marked-trails level ([com.onpath.app.routing.MarkedTrails]); null = the engine's own. */
        val trails: Int? = null,
        /** Which part of [leadThere] is asked for ([toStart] only); [Lead.ALL] = the whole tour, else the short way. */
        val lead: Lead = Lead.ALL,
    )

    /**
     * Parts of "Guide me" (owner test 2026-12-06: 45 s for 780 m – the whole tour was routed before anything was shown):
     * [SHORT] = only the way to the start + the whole planned line (shown at once); [WHOLE] = only the fresh route through
     * all points (in the background, swapped in when found – no fallback, the short way is shown already); [ALL] = the
     * fresh route, else the short way.
     */
    enum class Lead { ALL, SHORT, WHOLE }

    enum class Reason { NO_DATA, NO_WAY, TIMEOUT, CANCELLED, UNAVAILABLE }

    sealed interface Outcome { val tookMs: Long }

    data class Found(
        /** The new navigation line: way back + rest of the original. */
        val line: List<GeoPoint>,
        /** Length of the way back (start of the original rest on [line]). */
        val legM: Double,
        /** Where the original rest starts on the original line. */
        val resumeAlongM: Double,
        /** New remaining length minus the original remaining length from where the user is along it (< 0 = shorter). */
        val extraM: Double,
        /** Metres along the new line until it is back on the original for good. */
        val rejoinInM: Double,
        /** Distance from the position to where the new line starts (snapped onto a way). */
        val startOffM: Double,
        val targetStop: Int?,
        val skippedStops: Set<Int>,
        val tried: Int,
        override val tookMs: Long,
        /** This route leaves out this stop (not yet reached) on purpose – [StopSkip]; null = none. */
        val skipStop: Int? = null,
        /** Non-null: "Off route – re-plan?" is asked with [skipStop] in question – this route skips it, [ask] is the way via it. */
        val ask: Found? = null,
    ) : Outcome

    data class Failed(val reason: Reason, val detail: String, override val tookMs: Long) : Outcome

    fun reroute(req: Request, cancel: RouteCancel? = null): Outcome {
        val t0 = clock()
        if (engine is StraightLineEngine) return Failed(Reason.UNAVAILABLE, "Offline router not available", 0)
        if (!req.original.isUsable) return Failed(Reason.NO_WAY, "Nothing to rejoin", 0)
        // the same limit as in Plan ([RouteCost.beyond]; owner 2026-11-29: „Hinführen“ from 828 km away): a leg no phone holds
        // is never searched – the first leg here is the way to the start / to the stops still ahead
        if (tooFar(req)) {
            Problems.info("routing", "Re-route leg beyond the phone's capacity – not searched")
            return Failed(Reason.NO_WAY, "Too far to calculate on the phone", clock() - t0)
        }
        if (req.toStart) return leadThere(req, t0, cancel)
        // never past a stop not reached yet: abeam of the line beyond it is no reason to leave it out (bug G02)
        val base = RerouteTargets.base(req.original, req.position, req.progressM, req.stops, req.visited)
        val skipped = RerouteTargets.passed(req.stops, base, req.visited)
        val deadline = t0 + req.totalMs
        if (req.stops.size >= 2) fresh(req, base, skipped, t0, deadline, cancel)?.let { return it }
        if (cancel?.isCancelled == true) return Failed(Reason.CANCELLED, "Cancelled", clock() - t0)
        val targets = RerouteTargets.candidates(req.original, base, req.stops, req.visited)
        // same time model as the plan sheet and "to go" (time/RouteTimes)
        val restTimes = RouteTimes.of(req.original.points, req.activity)
        var best: Pair<RejoinTarget, RouteResult>? = null
        var bestScore = Double.MAX_VALUE
        // past the next stop (it would be left out): the best of those, decided against [best] with StopSkip
        var bestPast: Pair<RejoinTarget, RouteResult>? = null
        var bestPastScore = Double.MAX_VALUE
        var nearest: Pair<RejoinTarget, RouteResult>? = null
        var firstError: String? = null
        var firstReason: Reason? = null
        var tried = 0
        for (t in targets) {
            if (cancel?.isCancelled == true) return Failed(Reason.CANCELLED, "Cancelled", clock() - t0)
            val left = deadline - clock()
            if (left < MIN_LEFT_MS) break
            tried++
            val r = try {
                engine.route(listOf(req.position, t.point), req.activity, req.sac,
                    RouteLimits(minOf(req.perRequestMs, left), cancel))
            } catch (e: Exception) {
                // expected: RoutingException = no way to this candidate; anything else is an engine bug
                if (e !is RoutingException) Problems.error("routing", "Re-route candidate request threw unexpectedly", e)
                val msg = UserText.of(e, "No route found")
                val kind = (e as? RoutingException)?.kind ?: RoutingException.Kind.OTHER
                if (firstError == null) { firstError = msg; firstReason = reasonOf(kind) }
                if (cancel?.isCancelled == true) return Failed(Reason.CANCELLED, msg, clock() - t0)
                // the position itself has no data / no way nearby: the other candidates fail the same way
                if (kind == RoutingException.Kind.NO_DATA || kind == RoutingException.Kind.START_POINT) break
                continue
            }
            if (r.points.size < 2) continue
            val legS = RouteTimes.of(r.points, req.activity).total()
            val score = legS + restTimes.remainingFrom(t.alongM)
            if (t.skips != null) {
                // leaving out an ordinary route point: fine, as long as the tour is not cut short (round trip end)
                if (!StopSkip.keepsTheTour(r.distanceM, base, t.alongM)) continue
                if (score < bestPastScore - TIE_S) { bestPastScore = score; bestPast = t to r }
                continue
            }
            if (nearest == null) nearest = t to r
            // A way back much shorter than the part of the route it replaces skips the plan (the end of a round trip
            // next to you, the way back of an out-and-back): not a rejoin.
            if (skipsRoute(r.distanceM, t.alongM - base)) continue
            if (score < bestScore - TIE_S) { bestScore = score; best = t to r }
        }
        val took = clock() - t0
        fun build(pick: Pair<RejoinTarget, RouteResult>, skip: Int?, ask: Found? = null): Found {
            val (target, leg) = pick
            val line = RerouteTargets.splice(leg.points, req.original, target.alongM)
            val legLen = Geo.length(leg.points)
            val newRemaining = legLen + (req.original.lengthM - target.alongM)
            val oldRemaining = req.original.lengthM - base
            return Found(
                line = line,
                legM = legLen,
                resumeAlongM = target.alongM,
                extraM = newRemaining - oldRemaining,
                rejoinInM = RerouteTargets.rejoinInM(leg.points, req.original, req.progressM - 300.0, target.alongM + 10.0),
                startOffM = Geo.distance(req.position, leg.points.first()),
                targetStop = target.stopIndex,
                skippedStops = if (skip != null) skipped + skip else skipped,
                tried = tried,
                tookMs = took,
                skipStop = skip,
                ask = ask,
            )
        }
        val via = best ?: nearest
        val past = bestPast
        if (past != null) {
            val n = past.first.skips!!
            val after = req.stops[n + 1].alongM
            val restAfter = restTimes.remainingFrom(after)
            // seconds to the stop after the next one: via the next stop (best rejoin before it), straight past it, the plan
            val planS = restTimes.remainingFrom(base) - restAfter
            val decision = if (best == null) StopSkip.Decision.SKIP
                else StopSkip.decide(bestScore - restAfter, bestPastScore - restAfter, planS, deliberate = false)
            Problems.trace("routing", "Way back: next stop $n via ${(bestScore - restAfter).toInt()} s, " +
                "past it ${(bestPastScore - restAfter).toInt()} s, plan ${planS.toInt()} s → $decision")
            when (decision) {
                // a stop is never left out by "Yes" alone (owner 2026-11-03): SKIP asks like ASK – "Über ③" / "③ auslassen"
                StopSkip.Decision.SKIP, StopSkip.Decision.ASK -> return build(past, n, ask = via?.let { build(it, null) })
                StopSkip.Decision.VIA -> Unit
            }
        }
        return via?.let { build(it, null) } ?: Failed(firstReason ?: Reason.TIMEOUT, firstError ?: "No time left", took)
    }

    /**
     * Fresh route position → stops not yet passed → destination; null = not possible (then: way back). When the next
     * stop is an ordinary route point, the route straight to the stop after it is computed too and [StopSkip] decides.
     */
    private fun fresh(req: Request, base: Double, skipped: Set<Int>, t0: Long, deadline: Long, cancel: RouteCancel?): Found? {
        val ahead = req.stops.indices.filter { it !in skipped && it > 0 }
        if (ahead.isEmpty()) return null
        val r = freshRoute(req, ahead, deadline, cancel, onward = true) ?: return null
        var tried = 1
        fun found(route: RouteResult, skip: Int?, ask: Found? = null): Found {
            val len = Geo.length(route.points)
            return Found(
                line = route.points,
                legM = len,                          // the whole new line is "new": nothing of the original is spliced in
                resumeAlongM = req.original.lengthM,
                extraM = len - (req.original.lengthM - base),
                rejoinInM = Double.NaN,              // NaN = fresh route (NavText says "new route", not "rejoins in")
                startOffM = Geo.distance(req.position, route.points.first()),
                targetStop = if (skip != null) ahead[1] else ahead.first(),
                skippedStops = if (skip != null) skipped + skip else skipped,
                tried = tried,
                tookMs = clock() - t0,
                skipStop = skip,
                ask = ask,
            )
        }
        val n = ahead.first()
        // the destination is never left out; a deliberate stop only after asking
        if (ahead.size < 2) return found(r, null)
        val m = ahead[1]
        val past = freshRoute(req, ahead.drop(1), deadline, cancel, onward = true) ?: return found(r, null)
        tried++
        val pos = req.position
        val viaS = secondsTo(r.points, listOf(pos, req.stops[n].point, req.stops[m].point), req.activity)
        val skipLine = NavLine(past.points)
        val skipAt = skipLine.alongsInOrder(listOf(pos, req.stops[m].point))[1]
        val skipS = secondsTo(past.points, listOf(pos, req.stops[m].point), req.activity)
        if (!StopSkip.keepsTheTour(skipAt, base, req.stops[m].alongM)) return found(r, null)
        val plan = RouteTimes.of(req.original.points, req.activity)
        val planS = plan.remainingFrom(base) - plan.remainingFrom(req.stops[m].alongM)
        val decision = StopSkip.decide(viaS, skipS, planS, StopSkip.deliberate(req.stops[n], req.original))
        Problems.trace("routing", "Fresh route: next stop $n via ${viaS.toInt()} s, straight to stop $m ${skipS.toInt()} s, " +
            "plan ${planS.toInt()} s → $decision")
        return when (decision) {
            StopSkip.Decision.VIA -> found(r, null)
            // never left out unasked (owner 2026-11-03): the way via the stop goes with it – "Über ③" / "③ auslassen"
            StopSkip.Decision.SKIP, StopSkip.Decision.ASK -> found(past, n, ask = found(r, null))
        }
    }

    /**
     * Every way this request could start with is beyond the phone's memory ([RouteCost.beyond], straight km): to the start
     * for [Request.toStart], else to the nearest point of the line. Off the route a nearer way back may still be there.
     */
    private fun tooFar(req: Request): Boolean {
        val start = req.original.points.first()
        val m = if (req.toStart) Geo.distance(req.position, start)
            else req.original.match(req.position, 0.0, req.original.lengthM)?.distanceM ?: Geo.distance(req.position, start)
        return RouteCost.beyond(m / 1000.0)
    }

    /**
     * "Guide me" (never on the route yet): a plan → a fresh route here → the start → ALL points → the destination; a
     * track, or when that is not found → the way to the start and then the whole line as planned. Nothing is skipped.
     * Owner 2026-11-03 (field, a round trip from home: "die Rundtour ist aufgelöst"): every tour starts at point ①. A
     * router meets an off-street point 1 at the nearest way – coming from the other side that is the corner towards
     * point 2, and the fresh line entered the loop between 1 and 2 (point 1 only at the end). So the fresh line is taken
     * only when it reaches point 1 ([entersAtFirst]) before point 2; else the way to the start + the whole planned line.
     * [Request.lead] asks for one of the two only (the navigator shows the short way first, [Navigator.leadThere]).
     */
    private fun leadThere(req: Request, t0: Long, cancel: RouteCancel?): Outcome {
        val deadline = t0 + req.totalMs
        val total = req.original.lengthM
        if (req.lead == Lead.WHOLE && req.stops.size < 2) return Failed(Reason.NO_WAY, "No points to route through", 0)
        if (req.stops.size >= 2 && req.lead != Lead.SHORT) {
            freshRoute(req, req.stops.indices.toList(), deadline, cancel)?.let { r ->
                if (entersAtFirst(r.points, req.stops, req.activity)) {
                    val len = Geo.length(r.points)
                    return Found(r.points, len, total, len - total, Double.NaN, Geo.distance(req.position, r.points.first()),
                        targetStop = 0, skippedStops = emptySet(), tried = 1, tookMs = clock() - t0)
                }
                Problems.info("routing", "Guide me: the fresh line reaches point 1 only after point 2 – leading to point 1 " +
                    "first, then the whole planned line")
            }
            if (cancel?.isCancelled == true) return Failed(Reason.CANCELLED, "Cancelled", clock() - t0)
            if (req.lead == Lead.WHOLE) return Failed(Reason.NO_WAY, "No fresh route through all points", clock() - t0)
        }
        val left = deadline - clock()
        if (left < MIN_LEFT_MS) return Failed(Reason.TIMEOUT, "No time left", clock() - t0)
        val start = req.original.points.first()
        val leg = try {
            engine.route(listOf(req.position, start), req.activity, req.sac, RouteLimits(minOf(req.perRequestMs, left), cancel))
        } catch (e: Exception) {
            // expected: RoutingException = no way to the start (no data here, nothing found); anything else is an engine bug
            if (e !is RoutingException) Problems.error("routing", "Way to the start request threw unexpectedly", e)
            val kind = (e as? RoutingException)?.kind ?: RoutingException.Kind.OTHER
            return Failed(reasonOf(kind), UserText.of(e, "No route found"), clock() - t0)
        }
        if (leg.points.size < 2) return Failed(Reason.NO_WAY, "No route found", clock() - t0)
        val legM = Geo.length(leg.points)
        return Found(RerouteTargets.splice(leg.points, req.original, 0.0), legM, 0.0, legM, legM,
            Geo.distance(req.position, leg.points.first()), targetStop = null, skippedStops = emptySet(),
            tried = if (req.stops.size >= 2 && req.lead != Lead.SHORT) 2 else 1,
            tookMs = clock() - t0)
    }

    /**
     * The line reaches the first stop (within the "reached" radius, [VisitRadius]) before the second one – the
     * tour is entered at point ① (owner 2026-11-03). A plan of fewer than two stops always counts as entered at its start.
     */
    fun entersAtFirst(line: List<GeoPoint>, stops: List<NavStop>, activity: Activity): Boolean {
        if (stops.size < 2) return true
        val r = VisitRadius.of(activity)
        val at1 = line.indexOfFirst { Geo.distance(it, stops[0].point) <= r }
        if (at1 < 0) return false
        val at2 = line.indexOfFirst { Geo.distance(it, stops[1].point) <= r }
        return at2 < 0 || at1 <= at2
    }

    /**
     * One fresh route request position → [stops]; null = none (logged; the caller falls back). [onward]: when it leads
     * back over the metres just walked, the way on ([Onward]) is taken instead when it is not much longer.
     */
    private fun freshRoute(req: Request, stops: List<Int>, deadline: Long, cancel: RouteCancel?, onward: Boolean = false): RouteResult? {
        val left = deadline - clock()
        if (left < MIN_LEFT_MS) return null
        val r = try {
            engine.route(listOf(req.position) + stops.map { req.stops[it].point }, req.activity, req.sac,
                RouteLimits(minOf(req.perRequestMs, left), cancel))
        } catch (e: Exception) {
            // expected: RoutingException = no fresh route (e.g. a stop unreachable now) – the way back is tried instead
            if (e !is RoutingException) Problems.error("routing", "Fresh re-route request threw unexpectedly", e)
            else Problems.info("routing", "No fresh route to the remaining stops (${e.message}); trying the way back to the route")
            return null
        }
        if (r.points.size < 2) return null
        return if (onward) onwardOf(req, stops, r, deadline, cancel) ?: r else r
    }

    /**
     * [shortest] leads back over where the user just walked ([Onward.goesBack]): a route on through a point ahead in the
     * walking direction, when it really goes on and costs at most [Onward.worthIt] more; null = keep [shortest].
     */
    private fun onwardOf(req: Request, stops: List<Int>, shortest: RouteResult, deadline: Long, cancel: RouteCancel?): RouteResult? {
        if (!Onward.goesBack(req.recent, shortest.points)) return null
        val heading = TurnRound.heading(req.recent) ?: return null
        val shortestS = RouteTimes.of(shortest.points, req.activity).total()
        for (m in Onward.aheadM(req.activity)) {
            if (cancel?.isCancelled == true) return null
            val left = deadline - clock()
            if (left < MIN_LEFT_MS) return null
            val via = Onward.viaAhead(req.position, heading, m)
            val r = try {
                engine.route(listOf(req.position, via) + stops.map { req.stops[it].point }, req.activity, req.sac,
                    RouteLimits(minOf(req.perRequestMs, left), cancel))
            } catch (e: Exception) {
                // expected: RoutingException = no way through the point ahead (no way there) – the shortest route stays
                if (e !is RoutingException) Problems.error("routing", "Onward re-route request threw unexpectedly", e)
                continue
            }
            if (r.points.size < 2 || Onward.goesBack(req.recent, r.points) ||
                Onward.thereAndBack(r.points, m + Onward.CHECK_M)) continue
            val onS = RouteTimes.of(r.points, req.activity).total()
            if (!Onward.worthIt(shortestS, onS)) continue
            Problems.trace("routing", "Fresh route: the shortest leads back the way just walked – going on instead " +
                "(${onS.toInt()} s vs ${shortestS.toInt()} s, through a point ${m.toInt()} m ahead)")
            return r
        }
        return null
    }

    /** Seconds along [line] from its start to the last of [stops] (matched in order), same time model as the plan sheet. */
    private fun secondsTo(line: List<GeoPoint>, stops: List<GeoPoint>, activity: Activity): Double {
        val at = NavLine(line).alongsInOrder(stops).last()
        val times = RouteTimes.of(line, activity)
        return times.total() - times.remainingFrom(at)
    }

    private fun skipsRoute(legM: Double, sectionM: Double) = legM + SKIP_SLACK_M < SKIP_RATIO * sectionM

    companion object {
        /** The re-router for [request]: [engine] routing with the followed plan's own marked-trails level. */
        fun of(engine: RoutingEngine, request: Request): Rerouter = Rerouter(engine.withTrails(request.trails))

        const val PER_REQUEST_MS = 8_000L
        const val TOTAL_MS = 12_000L
        private const val MIN_LEFT_MS = 300L
        /** Scores closer than this (seconds) are a tie: the nearer candidate (tried first) stays. */
        private const val TIE_S = 5.0
        /** A way back shorter than this share of the skipped route part (+ slack) is a skip, not a rejoin. */
        const val SKIP_RATIO = 0.8
        const val SKIP_SLACK_M = 100.0

        /** The engine's error kind (never its message: that is in the user's language). */
        fun reasonOf(kind: RoutingException.Kind): Reason = when (kind) {
            RoutingException.Kind.NO_DATA -> Reason.NO_DATA
            RoutingException.Kind.CANCELLED -> Reason.CANCELLED
            RoutingException.Kind.BUSY, RoutingException.Kind.TIMEOUT -> Reason.TIMEOUT
            RoutingException.Kind.UNAVAILABLE -> Reason.UNAVAILABLE
            else -> Reason.NO_WAY
        }
    }
}
