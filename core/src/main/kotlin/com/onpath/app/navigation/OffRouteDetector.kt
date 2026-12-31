package com.onpath.app.navigation

import com.onpath.app.data.Geo
import com.onpath.app.routing.GeoPoint
import com.onpath.app.routing.TurnDetector
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * "Are we really off the route?" and "how far along are we?" – a pure state machine (docs/design/reroute.md R1–7),
 * fed with good GPS fixes by the recording service. Unit-tested with simulated traces and replayed owner tours.
 *
 * - **Progress** = the part of the line near the position that continues the progress so far ([BACK_M] behind to
 *   [AHEAD_M] ahead). Where the line uses a path twice (out-and-back, round trip on the same path) the **walking
 *   direction** decides: when the part you are on runs against the way you walk and another part runs with it, progress
 *   moves there – also far ahead (you turned around before the turnaround point: the way back counts down).
 * - **A round trip ridden again**: back at its start and riding out once more (the same street out and back, or a
 *   plain loop), the second lap counts from the start ([nextLap]) – not the first lap's way back walked backwards.
 * - **Walking backwards** along the route (no part runs your way): progress goes back with you, so the time to go
 *   grows. After [BACKWARD_M] backwards this counts as leaving the route (the normal off-route question follows).
 * - **Start anywhere** (mid-route start, new line during a tour): the first fixes search the whole line; with a known
 *   walking direction the part running that way, else the earliest one (corrected as soon as the direction is known).
 * - **Never on the route yet** ([reached] false, owner): away from it the progress stays at the start and it is
 *   never "off route" (no LEAVING / OFF_ROUTE); the first time within the off distance counts as reaching it. Near the
 *   start of a round trip its second half does not count (begun beside the end = the start).
 * - Off-route distance = setting + accuracy margin (min(accuracy, [MAX_MARGIN_M])).
 * - Confirmed only after [CONFIRM_MS] off **and** having moved [MOVE_M] (+ margin) since leaving: a break with GPS
 *   drift or a single jump never triggers.
 * - Back on route (hysteresis): within half the off distance for [REJOIN_FIXES] fixes in a row – after a leaving told by
 *   direction ([headingRule]) within [EARLY_REJOIN_M] (never back at the distance it was told at).
 * - **Bike: direction and speed** ([headingRule], owner, replay of the Rosellen ride: "von der Fahrtrichtung
 *   her ist doch klar, dass ich mich von der Route wegbewege"): riding at least [EARLY_MIN_MPS], at least [EARLY_M] from
 *   the line and getting away from it (over the last [HEADING_M] the distance grew by [EARLY_AWAY] of the way ridden,
 *   ~30° and more) = leaving at once, long before the off distance: no turns of the old route are said any more
 *   ([shownAlongM] null) and it is confirmed after [EARLY_CONFIRM_MS] and [MOVE_M] instead of [CONFIRM_MS]. It stays
 *   leaving until back within [EARLY_M]. A fix worse than [EARLY_MAX_ACCURACY_M] never starts it.
 * - GPS lost ([gpsLost]): timers stop, nothing is confirmed; a confirmed off-route state is kept (the question stays
 *   until the situation is really gone).
 */
class OffRouteDetector(
    /** Off-route distance from Settings (25 / 40 / 75 m). */
    var offRouteM: Double = 40.0,
) {
    enum class State { NO_GPS, ON_ROUTE, LEAVING, OFF_ROUTE }

    /** One good fix (accuracy already filtered by the service); [timeMs] = monotonic clock. */
    data class Fix(val lat: Double, val lon: Double, val accuracyM: Double, val timeMs: Long) {
        val point: GeoPoint get() = GeoPoint(lat, lon)
    }

    data class Status(
        val state: State,
        /** Distance to the line in the search window; null before the first match. */
        val distanceM: Double?,
        /** Metres along the line where the user is (frozen while off the route). */
        val progressM: Double,
        /** This fix confirmed "off route" (LEAVING → OFF_ROUTE, or walked [BACKWARD_M] backwards). */
        val confirmedNow: Boolean = false,
        /** This fix ended a confirmed off-route state (back on the line). */
        val rejoinedNow: Boolean = false,
    )

    var line: NavLine? = null
        private set
    var state = State.NO_GPS
        private set
    var progressM = 0.0
        private set
    var lastDistanceM: Double? = null
        private set
    /** The off-route state was caused by walking backwards along the line (the position is still on it). */
    var backward = false
        private set

    /**
     * The user has been on this line (within the off distance), or it is known where they are on it. Until then a
     * position away from the line says nothing about the progress (it stays at the start) and is never "off route":
     * field – a tour started 30 km away matched the nearest point, the END of a 2.7 km plan, and the way
     * back skipped every point. The navigator asks "Route starts 31 km away" instead ([NavPrompt.FarStart]).
     */
    var reached = false
        private set
    /** Bike: leaving is told by direction and speed too (see the class comment). */
    var headingRule = false
    /** The leaving was started by [headingRule]. */
    private var leaveEarly = false
    /** The confirmed off-route state was told by [headingRule]: back on the route only within [EARLY_REJOIN_M]. */
    private var offEarly = false

    /** Off distance of the last fix (its accuracy margin included). */
    private var lastOffM = offRouteM

    private var started = false          // a first match was made on this line
    private var provisional = false       // matched before the walking direction was known (may be corrected)
    private var gap = false               // GPS was lost: allow a wider window ahead once
    private var lastFixMs: Long? = null   // the previous fix's time: how far the progress may move on in between
    private var noGpsGood = 0             // good fixes in a row while NO_GPS
    private var leaveStartMs = 0L
    private var leaveStart: GeoPoint? = null
    private var leaveMoved = 0.0
    private var rejoinCount = 0
    /** [holdStretch] holds the progress back, or lets it catch up after that. */
    private var held = false
    /** Furthest progress of the current forward run (walking backwards is measured from here). */
    private var highM = 0.0
    /** Lowest progress while off route walking backwards (turning round is measured from here). */
    private var lowM = 0.0
    /** Where the walking direction first spoke for another part of the line (a switch needs [JUMP_WALK_M]). */
    private var jumpFrom: GeoPoint? = null
    /** The last fix was within the off distance of the line. */
    private var onLine = false
    /** Recent fixes for the walking direction (kept across lines: the direction is about walking, not the line). */
    private val recent = ArrayDeque<Fix>()

    /**
     * New line to follow. [progressM] = where the user is known to be on it (e.g. a new route starts at the position);
     * null = unknown: the first fixes search the whole line from [minProgressM] (see the class comment).
     * [assumeOnRoute] starts in ON_ROUTE (a route just taken) instead of waiting for 3 fixes. [reached]: the user has
     * been on the route before (a restart mid-tour, `NavSession.reached`) – then a first match anywhere gives the
     * progress, as for a known line.
     */
    fun setLine(newLine: NavLine?, progressM: Double? = null, minProgressM: Double = 0.0, assumeOnRoute: Boolean = false,
                reached: Boolean = false) {
        line = newLine
        started = progressM != null
        this.reached = reached || progressM != null
        this.progressM = progressM ?: minProgressM
        highM = this.progressM
        state = if (assumeOnRoute && newLine != null) State.ON_ROUTE else State.NO_GPS
        noGpsGood = 0; rejoinCount = 0; gap = false; jumpFrom = null; provisional = false; backward = false; leaveEarly = false
        offEarly = false; lastFixMs = null; held = false
        onLine = assumeOnRoute && newLine != null
        leaveStart = null; leaveMoved = 0.0; lastDistanceM = null
    }

    /** Keeps the walking direction of [other] (the navigated line was replaced during the tour). */
    fun adoptHeading(other: OffRouteDetector) { recent.clear(); recent.addAll(other.recent) }

    /** Off distance for a fix with this accuracy. */
    fun offDistance(accuracyM: Double) = offDistance(offRouteM, accuracyM)

    /** Where the user left the line for re-routing: the progress, or where walking backwards started. */
    val leftAtM: Double get() = if (started) max(progressM, highM) else progressM

    /**
     * Progress to compute "to go" from: known while on the line (also walking backwards and during the first seconds of
     * leaving), null when not on the route (confirmed off route, or not matched yet).
     */
    val shownAlongM: Double?
        get() = when (state) {
            State.ON_ROUTE -> progressM
            // Bug 02: leaving counts as on the route only near the line – a plan edited 60 km away goes NO_GPS → LEAVING,
            // and standing still never confirms "off route": no progress there, so no junction cues, no "to go"
            State.LEAVING -> progressM.takeIf { !leaveEarly && (lastDistanceM ?: 0.0) <= LEAVING_SHOWN_FACTOR * lastOffM }
            State.OFF_ROUTE -> progressM.takeIf { backward && onLine }
            State.NO_GPS -> progressM.takeIf { started && onLine }
        }

    /** Progress may be used to learn the pace (on the line, walking it forwards). */
    val learnable: Boolean get() = state == State.ON_ROUTE && highM - progressM < LEARN_BACK_M

    /** No good fix for a while (R-04): no timers, no alarms; a confirmed state stays until the user is back. */
    fun gpsLost() {
        if (state == State.NO_GPS) return
        if (state != State.OFF_ROUTE) state = State.NO_GPS
        noGpsGood = 0; rejoinCount = 0; gap = true; jumpFrom = null
        leaveStart = null
    }

    fun onFix(f: Fix): Status {
        remember(f)
        // seconds since the previous fix (0 after a clock restart): a fast ride covers more than SKIP_AHEAD_M before
        // GPS counts as lost (8 s at 1 Hz, longer after the resting GPS) – that is a continuation, not another leg
        val sinceS = lastFixMs?.let { (f.timeMs - it).coerceAtLeast(0L) / 1000.0 } ?: 0.0
        lastFixMs = f.timeMs
        val l = line
        if (l == null || !l.isUsable) return Status(state, null, progressM)
        val p = f.point
        val dOff = offDistance(f.accuracyM)
        lastOffM = dOff
        val dOn = dOff / 2
        val h = move()
        val pick = pick(l, p, dOff, h) ?: return Status(state, null, progressM)
        val m = if (pick.jumped) pick.match else holdStretch(l, p, pick.match)
        lastDistanceM = m.distanceM
        val early = started && reached && (state == State.ON_ROUTE || state == State.LEAVING) && !backward &&
            leavingByHeading(l, f, m.distanceM, h)
        // a later leg of a loop passing close by (legs ~100 m apart) is no continuation: the progress never leaps ahead
        // between two fixes without GPS gap or a walking-direction jump – it would skip the part (and stops) between
        val skipsAhead = started && !gap && !pick.jumped && (state == State.ON_ROUTE || state == State.LEAVING) &&
            m.alongM - progressM > SKIP_AHEAD_M + MAX_SPEED_MPS * sinceS
        val within = m.distanceM <= dOff && !early && !skipsAhead &&
            !(state == State.LEAVING && leaveEarly && m.distanceM >= EARLY_M)
        onLine = within
        if (!started) {
            // never on the route: a match away from it says nothing about where one is along it (progress = start)
            if (within || reached) { progressM = m.alongM; highM = progressM }
            if (within) { started = true; reached = true; provisional = h == null }
        }
        if (pick.jumped) { progressM = m.alongM; highM = progressM }
        when (state) {
            State.NO_GPS -> {
                noGpsGood++
                if (within) progressM = m.alongM
                if (noGpsGood >= REJOIN_FIXES) {
                    gap = false
                    if (within) state = State.ON_ROUTE
                    else if (reached) startLeaving(f)
                    // else: not on the route yet – wait for it (never "off route"; the navigator asks about the start)
                }
            }
            State.ON_ROUTE -> {
                if (within) {
                    progressM = m.alongM
                    if (walkedBackwards(l, h)) {
                        state = State.OFF_ROUTE; backward = true; rejoinCount = 0; lowM = progressM; offEarly = false
                        return Status(state, m.distanceM, progressM, confirmedNow = true)
                    }
                } else startLeaving(f, early)
            }
            State.LEAVING -> {
                if (within) {
                    progressM = m.alongM; state = State.ON_ROUTE; leaveStart = null
                } else {
                    leaveStart?.let { leaveMoved = max(leaveMoved, Geo.distance(it, p)) }
                    val needMove = MOVE_M + min(f.accuracyM, MAX_MARGIN_M)
                    if (f.timeMs - leaveStartMs >= (if (leaveEarly) EARLY_CONFIRM_MS else CONFIRM_MS) && leaveMoved >= needMove) {
                        state = State.OFF_ROUTE; rejoinCount = 0; backward = false; offEarly = leaveEarly
                        return Status(state, m.distanceM, progressM, confirmedNow = true)
                    }
                }
            }
            State.OFF_ROUTE -> {
                if (backward) {
                    if (!within) { backward = false; rejoinCount = 0 } // now really away from the line: progress stays
                    else {
                        progressM = m.alongM
                        lowM = min(lowM, progressM)
                        // back on the route = walking it forwards again (really gaining ground, not a bend)
                        if (progressM >= lowM + REJOIN_FORWARD_M && h != null && dir(l, m.alongM, h) > DIR_MIN) {
                            if (++rejoinCount >= REJOIN_FIXES) {
                                state = State.ON_ROUTE; rejoinCount = 0; backward = false; highM = progressM
                                return Status(state, m.distanceM, progressM, rejoinedNow = true)
                            }
                        } else rejoinCount = 0
                    }
                } else if (m.distanceM <= if (offEarly) min(dOn, EARLY_REJOIN_M) else dOn) {
                    rejoinCount++
                    if (rejoinCount >= REJOIN_FIXES) {
                        progressM = m.alongM; state = State.ON_ROUTE; rejoinCount = 0; gap = false; highM = progressM
                        return Status(state, m.distanceM, progressM, rejoinedNow = true)
                    }
                } else rejoinCount = 0
            }
        }
        return Status(state, m.distanceM, progressM)
    }

    /**
     * Confirms "off route" at once (user asked for navigation while away from the line, e.g. "Continue navigation"):
     * true when the fix is beyond the off distance.
     */
    fun forceCheck(f: Fix): Boolean {
        remember(f)
        val l = line ?: return false
        val m = pick(l, f.point, offDistance(f.accuracyM), move())?.match ?: return false
        lastDistanceM = m.distanceM
        val within = m.distanceM <= offDistance(f.accuracyM)
        if (!started && (within || reached)) { progressM = m.alongM; highM = progressM }
        if (within) {
            if (!started) { started = true; reached = true; provisional = move() == null }
            progressM = m.alongM; state = State.ON_ROUTE; noGpsGood = 0; onLine = true
            return false
        }
        onLine = false
        if (!reached) return false // never on the route: not "off" it (the navigator asks about the start)
        state = State.OFF_ROUTE; rejoinCount = 0; noGpsGood = 0; backward = false; offEarly = false
        return true
    }

    private fun startLeaving(f: Fix, early: Boolean = false) {
        state = State.LEAVING; leaveStartMs = f.timeMs; leaveStart = f.point; leaveMoved = 0.0; leaveEarly = early
    }

    /**
     * The progress does not leap over a corner while the user still walks along the stretch before it: beside the route (a
     * position 15–20 m off, field 2026-12-30: route left, 30 m on right) the piece after the corner comes nearer than the
     * street walked on, the left was taken as done and never said. [m] = the nearest place; kept when it is no leap or runs
     * the user's way itself (a real short cut), else the place on the stretch walked on, until its corner; from there
     * the progress catches up in steps, so the next turn is still said. Not where turns follow in a chain or the route
     * comes back. On foot only: on the bike the voice speaks long before the corner, the leap loses nothing there.
     * No turn said before may get lost by this (replayed old / new).
     */
    private fun holdStretch(l: NavLine, p: GeoPoint, m: NavLine.Match): NavLine.Match {
        val catchUp = held; held = false
        if (headingRule /* bike */ || state != State.ON_ROUTE || !started || gap || recent.size < 2) return m
        heldPlace(l, p, m)?.let { held = true; return it }
        if (!catchUp || m.alongM - progressM <= HOLD_CATCH_UP_M) return m
        held = true
        val along = progressM + HOLD_CATCH_UP_M
        return NavLine.Match(along, m.distanceM, l.segmentAt(along), l.pointAt(along))
    }

    /** The place on the stretch walked on when the leap to [m] is not to be trusted ([holdStretch]), else null. */
    private fun heldPlace(l: NavLine, p: GeoPoint, m: NavLine.Match): NavLine.Match? {
        val step = Geo.distance(recent[recent.size - 2].point, p)
        if (m.alongM - progressM <= HOLD_LEAP_M + 2 * step) return null
        val way = move(HOLD_HEADING_M)?.let { Geo.bearing(it.from, p) } ?: return null
        fun offMyWay(seg: Int) = if (l.cum[seg + 1] - l.cum[seg] < 0.5) 0.0
            else abs(Geo.angleDiff(way, Geo.bearing(l.points[seg], l.points[seg + 1])))
        if (offMyWay(m.seg) <= HOLD_ANGLE) return null
        var seg = l.segmentAt(progressM - 0.5)
        if (offMyWay(seg) > HOLD_ANGLE) return null
        while (seg < m.seg && offMyWay(seg + 1) <= HOLD_ANGLE) seg++
        val corner = l.cum[seg + 1]
        // the route comes back (a stop beside the way, a hairpin), or turns follow in a chain: only the leap keeps up there
        if ((seg + 1..m.seg).any { offMyWay(it) > HOLD_BACK_ANGLE }) return null
        val behind = (seg + 2..l.points.lastIndex).asSequence().takeWhile { l.cum[it] <= corner + HOLD_CHAIN_M }
        if (behind.count { l.points[it].turn != null && l.cum[it] > corner + 0.5 } >= 2) return null
        return l.match(p, progressM - BACK_M, corner, preferAlongM = progressM)
            ?.takeIf { it.distanceM <= HOLD_OFF_M && it.alongM >= highM - HOLD_BACK_M && it.alongM < corner - 0.5 }
    }

    /** [headingRule]: riding away from the line at speed (see the class comment). */
    private fun leavingByHeading(l: NavLine, f: Fix, distM: Double, mv: Move?): Boolean {
        if (!headingRule || mv == null || f.accuracyM > EARLY_MAX_ACCURACY_M || distM < EARLY_M) return false
        val s = (f.timeMs - mv.timeMs) / 1000.0
        if (s <= 0 || mv.distM / s < EARLY_MIN_MPS) return false
        val before = l.match(mv.from, progressM - BACK_M, progressM + AHEAD_M)?.distanceM ?: return false
        return distM - before >= EARLY_AWAY * mv.distM
    }

    /** Updates the forward high-water mark; true when the user has now walked [BACKWARD_M] backwards along the line. */
    private fun walkedBackwards(l: NavLine, h: Move?): Boolean {
        if (provisional) {
            // matched before the direction was known: the first direction-checked fix sets the start of the run
            highM = progressM
            if (h != null) provisional = false
            return false
        }
        if (progressM > highM) highM = progressM
        return highM - progressM >= BACKWARD_M && h != null && dir(l, progressM, h) < -DIR_MIN
    }

    private class Pick(val match: NavLine.Match, val jumped: Boolean = false)

    private fun pick(l: NavLine, p: GeoPoint, dOff: Double, h: Move?): Pick? {
        if (!started) {
            // never on the route, near the start of a round trip: its end part next to the start does not count as
            // reaching the route (begun 80 m beside the end – the tour starts at the start, not at its end)
            val toM = if (!reached && nearRoundTripStart(l, p)) l.lengthM / 2 else l.lengthM
            val parts = l.parts(p, dOff, 0.0, toM)
            if (parts.isEmpty()) return l.match(p, 0.0, toM)?.let { Pick(it) } // nowhere near yet: distance only
            if (h != null) parts.firstOrNull { dir(l, it.alongM, h) > DIR_MIN }?.let { return Pick(it) }
            return Pick(parts.first())
        }
        val off = (state == State.OFF_ROUTE && !backward) || state == State.LEAVING
        val lo = progressM - BACK_M
        val hi = progressM + if (off || gap) AHEAD_OFF_M else AHEAD_M
        val near = l.parts(p, dOff, lo, hi)
        if (near.isEmpty()) {
            // off the line in the window: distance for the state machine – unless a round trip is ridden again (past its
            // plain end, no shared street: the end is out of reach after a few metres)
            val away = l.match(p, lo, hi, preferAlongM = progressM) ?: return null
            val lap = h?.let { nextLap(l, p, dOff, it, progressM, lo) }
            return switchAfterWalk(p, away, lap)
        }
        val cont = near.minBy { abs(it.alongM - progressM) }
        val contDir = if (h == null) 0.0 else dir(l, cont.alongM, h)
        // the part you are on runs against your walking direction: a part that runs clearly with it (way back of an
        // out-and-back, rest of a round trip) wins – also far ahead; none = walking backwards along the route.
        // A round trip ridden again from its start ([nextLap]) counts from the start, also when the part you are on
        // has no clear direction – or is the line's very end (walking on past it reads as "with the line" there).
        val fwd = when {
            h == null -> null
            contDir > -DIR_MIN ->
                if (contDir <= JUMP_DIR || cont.alongM >= l.lengthM - 1.0) nextLap(l, p, dOff, h, cont.alongM, lo) else null
            else -> l.parts(p, dOff, lo, l.lengthM).filter { dir(l, it.alongM, h) > JUMP_DIR }.minByOrNull { abs(it.alongM - progressM) }
                ?: nextLap(l, p, dOff, h, cont.alongM, lo)
        }
        return switchAfterWalk(p, cont, fwd)
    }

    /**
     * [cont] until [other] (another part of the line running your way) was spoken for over [JUMP_WALK_M] of walking –
     * clear evidence (a short spur walked out and back is no reason); null [other] = [cont].
     */
    private fun switchAfterWalk(p: GeoPoint, cont: NavLine.Match, other: NavLine.Match?): Pick {
        if (other == null) { jumpFrom = null; return Pick(cont) }
        val from = jumpFrom ?: p.also { jumpFrom = it }
        if (Geo.distance(from, p) < JUMP_WALK_M) return Pick(cont)
        jumpFrom = null
        provisional = false
        return Pick(other, jumped = true)
    }

    /**
     * A round trip ridden a second time (field bug (owner): the first and
     * last 100 m on the same street – riding out again counted as the first lap's way back walked backwards, the start
     * lay far behind the window: "80 m Geradeaus", silence, then "off route"). On the second half of a round trip, near
     * its start: the first half's part running clearly your way, behind the window – null when there is none.
     */
    private fun nextLap(l: NavLine, p: GeoPoint, dOff: Double, h: Move, atM: Double, lo: Double): NavLine.Match? {
        if (atM < l.lengthM / 2 || !nearRoundTripStart(l, p)) return null
        val hi = min(lo, l.lengthM / 2)
        if (hi <= 0.0) return null
        return l.parts(p, dOff, 0.0, hi).filter { dir(l, it.alongM, h) > JUMP_DIR }.minByOrNull { it.alongM }
    }

    /** A round trip (end within [ROUND_TRIP_M] of the start) and [p] within [NEAR_START_M] of its start. */
    private fun nearRoundTripStart(l: NavLine, p: GeoPoint): Boolean {
        val first = l.points.firstOrNull() ?: return false
        return Geo.distance(first, l.points.last()) <= ROUND_TRIP_M && Geo.distance(p, first) <= NEAR_START_M
    }

    /** The last stretch walked: from the newest fix back to the last one at least [HEADING_M] away. */
    private class Move(val from: GeoPoint, val distM: Double, val timeMs: Long)

    /**
     * Does the line at [alongM] run the way the user walks? Where was the start of the last stretch walked: on the line
     * just before [alongM] (walking it forwards) or just after it (backwards)? +1 = with the line, −1 = against it,
     * near 0 = unknown (e.g. a spur whose two legs are the same path). Path-based, so a hairpin bend (the walking
     * direction is still the old one) does not fool it, and the other leg of an out-and-back is told apart.
     */
    private fun dir(l: NavLine, alongM: Double, mv: Move): Double {
        val w = 3 * mv.distM + 50
        val far = 2 * mv.distM + 50
        val before = l.match(mv.from, alongM - w, alongM - 1)?.distanceM ?: far
        val after = l.match(mv.from, alongM + 1, alongM + w)?.distanceM ?: far
        return (after - before) / (after + before + 1)
    }

    private fun remember(f: Fix) {
        val last = recent.lastOrNull()
        if (last != null && f.timeMs < last.timeMs) recent.clear() // clock restarted
        recent.addLast(f)
        while (recent.size > 2 && f.timeMs - recent.first().timeMs > HEADING_MAX_MS) recent.removeFirst()
    }

    private fun move(minM: Double = HEADING_M): Move? {
        val now = recent.lastOrNull() ?: return null
        for (k in recent.size - 2 downTo 0) {
            val o = recent[k]
            if (now.timeMs - o.timeMs > HEADING_MAX_MS) break
            val d = Geo.distance(o.point, now.point)
            if (d >= minM) return Move(o.point, d, o.timeMs)
        }
        return null
    }

    /** Walking direction (degrees from north) over the last [HEADING_M]; null = not moving. */
    fun heading(): Double? = move()?.let { m -> recent.lastOrNull()?.let { Geo.bearing(m.from, it.point) } }

    companion object {
        /**
         * On foot "off the route" from at most this far (+ accuracy): 40 m + accuracy took a park path 2–25 m beside the
         * street for the route (owner, tour 62); OsmAnd ~30 m + accuracy on foot. The bike keeps the setting.
         */
        const val HIKE_OFF_ROUTE_M = 25.0

        /** The off-route distance for the setting [settingM]: on foot at most [HIKE_OFF_ROUTE_M]. */
        fun offRouteFor(settingM: Double, hike: Boolean): Double = if (hike) minOf(settingM, HIKE_OFF_ROUTE_M) else settingM

        fun offDistance(offRouteM: Double, accuracyM: Double): Double = offRouteM + min(max(accuracyM, 0.0), MAX_MARGIN_M)

        const val CONFIRM_MS = 15_000L
        /** Bike, leaving told by direction and speed ([headingRule]): from this far off the line … */
        const val EARLY_M = 20.0
        /** … riding at least this fast (9 km/h) … */
        const val EARLY_MIN_MPS = 2.5
        /** … the distance grown by this share of the last [HEADING_M] ridden (sin 30°) … */
        const val EARLY_AWAY = 0.5
        /** … from a fix this good; confirmed after this long (and [MOVE_M]). */
        const val EARLY_MAX_ACCURACY_M = 15.0
        const val EARLY_CONFIRM_MS = 4_000L
        /**
         * Told off by direction and speed (from [EARLY_M]): back on the route only this near, not at half the off
         * distance – field bug owner (cycling): confirmed at 22 m on a fork, "back" three fixes later at the
         * same 22 m (half of 40 m + accuracy), the question box gone before the rider looked after the voice.
         */
        const val EARLY_REJOIN_M = 15.0
        const val MOVE_M = 25.0
        const val MAX_MARGIN_M = 20.0
        const val REJOIN_FIXES = 3
        /** While leaving, progress is shown only within this many off distances of the line ([shownAlongM]). */
        const val LEAVING_SHOWN_FACTOR = 2.0
        /** On the route, a match this far ahead of the progress is another leg of the line, not a continuation. */
        const val SKIP_AHEAD_M = 150.0
        /** The fastest ride the skip check allows for between two fixes (90 km/h, an e-bike downhill with margin). */
        const val MAX_SPEED_MPS = 25.0
        const val BACK_M = 300.0
        const val AHEAD_M = 2_000.0
        /** While off the route (or after a GPS gap) a rejoin further ahead also counts (shortcut). */
        const val AHEAD_OFF_M = 5_000.0
        /** Walking backwards along the line this far = off route (owner rule). */
        const val BACKWARD_M = 200.0
        /** Off route walking backwards: back on it after walking forwards this far again. */
        const val REJOIN_FORWARD_M = 30.0
        /** Walked backwards more than this: not learned (pace is learned walking forwards). */
        const val LEARN_BACK_M = 30.0
        /** Walking direction from fixes at least this far apart … */
        const val HEADING_M = 30.0
        /** A corner is not leapt over ([holdStretch]): progress further ahead than this (+ twice the step) is a leap … */
        const val HOLD_LEAP_M = 10.0
        /** … held while the last metres walked run along the stretch, within this angle … */
        const val HOLD_HEADING_M = 15.0
        const val HOLD_ANGLE = 45.0
        /** … not when the route ahead runs back against it by more than this … */
        const val HOLD_BACK_ANGLE = 135.0
        /** … nor when two more turns follow within this distance of the corner. */
        const val HOLD_CHAIN_M = 40.0
        /** After the corner the progress catches up by this much per fix. */
        const val HOLD_CATCH_UP_M = 8.0
        /** … not turned back on it already, at most GPS noise … */
        const val HOLD_BACK_M = 3.0
        /** … and this near to it (further off, the street beside is walked on purpose). */
        const val HOLD_OFF_M = 25.0
        /** … and at most this old. */
        const val HEADING_MAX_MS = 180_000L
        /** |cos| above this: the line runs with / against the walking direction (~72°). */
        const val DIR_MIN = 0.3
        /** A switch to another part of the line needs that part clearly running your way (score above this) … */
        const val JUMP_DIR = 0.6
        /** … over this much walking. */
        const val JUMP_WALK_M = 40.0
        /** A line whose end is this near its start is a round trip … */
        const val ROUND_TRIP_M = 200.0
        /** … and before the route was reached, its second half does not count within this distance of the start. */
        const val NEAR_START_M = 500.0
    }
}
