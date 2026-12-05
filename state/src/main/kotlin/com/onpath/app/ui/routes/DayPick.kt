package com.onpath.app.ui.routes

import com.onpath.app.data.Tour
import com.onpath.app.data.TourKind
import com.onpath.app.routing.Activity
import com.onpath.app.routing.DayEndKind
import com.onpath.app.routing.DayLine
import com.onpath.app.routing.GeoPoint
import com.onpath.app.routing.PlanDays
import com.onpath.app.routing.TourDays
import com.onpath.app.routing.WaypointInsertion

/**
 * One day of a saved multi-day route in My routes' day sheet (owner 2026-11-27): day [n], the names at its ends as the plan has
 * them ([from] / [to]; null = not known – the row says "Tag n" only), km, ↑ m, time, its end ([end]: night not decided /
 * Übernachtung / Hotel; null = the finish), [riddenMs] = when the newest recorded tour that rode it to its goal was recorded
 * (✓; null = not done), and the day's stretch of the stored line ([fromLine]..[toLine]) for the day's own overview.
 */
data class DayPickRow(val n: Int, val from: String?, val to: String?, val distanceM: Double, val ascentM: Double, val timeS: Double,
                      val end: DayEndKind?, val riddenMs: Long?, val fromLine: Int, val toLine: Int,
                      /** The limits per day this day is above (the table's warn-yellow row, bold values). */
                      val over: Set<com.onpath.app.routing.DayLimitKind> = emptySet(),
                      /** Not done, but a recording of it stopped before the goal (MD-5, „angefangen am …“): when the newest was recorded. */
                      val startedMs: Long? = null,
                      /**
                       * [distanceM] / [ascentM] / [timeS] are known: a route's (this phone's) or the planner's day numbers. False = the
                       * row shows none (rule 2: a day the browser sent no numbers for, a trip not routed yet – never a stand-in's).
                       */
                      val known: Boolean = true)

/**
 * The day sheet of a saved multi-day route: the route, its stored line (display only), the rows and the next day not yet ridden
 * ([next], highlighted; null = every day ridden).
 */
data class DayPickUi(val tour: Tour, val line: List<GeoPoint>, val rows: List<DayPickRow>, val next: Int?,
                     /**
                      * Every day's km / ↑ m / time are known (a route's or the planner's, [DayPickRow.known]): the total and the facts
                      * line show. False = a trip not routed yet ([DayPick.unrouted]) or one with a day the planner sent no numbers for:
                      * no total (captain 2026-12-04, night decision).
                      */
                     val routed: Boolean = true,
                     /**
                      * The line's pieces as the sheet's picture draws them: the stored segments of an overview line (a gap = no route
                      * there, never drawn as a line – rule 2), else [line].
                      */
                     val segments: List<List<GeoPoint>> = listOf(line))

/**
 * The day sheet's rules (owner 2026-11-27, "ja"): the days of a stored multi-day route along its stored line (the same split the
 * plan sheet's overview makes – [PlanDays] over [DayLine] – so the day a row loads is the day it shows), the names at the day
 * ends as the plan has them, the days done (a recorded tour not in the bin that remembers the route's uuid and the day and
 * reached its goal), the days begun (it stopped before) and the next open day. Pure – DayPickTest.
 */
object DayPick {
    /** The days of [t] along its stored [line] with the pace [factors] and [activity]; null = no multi-day route / no line. */
    fun days(t: Tour, line: List<GeoPoint>, activity: Activity, factors: com.onpath.app.time.Factors): Pair<TourDays, IntArray>? {
        val d = t.days ?: return null
        val pts = t.waypoints.map { GeoPoint(it.lat, it.lon) }
        if (line.size < 2 || pts.size < 2) return null
        val at = WaypointInsertion.routeIndices(pts, line)
        return PlanDays.of(DayLine.of(line, activity, factors), at, d.days, d.limits, PlanDays.clean(pts, d.nights), d.openEnds) to at
    }

    /**
     * [t]'s stored [line] is no route this phone worked out: the planner's overview line ([overviewLine], marked by the sync's
     * store – night decision 2026-12-04), or only its stops (a trip from the browser the phone has not routed yet: the sync
     * stores its stops as the line). Numbers along such a line are no route's.
     */
    fun unrouted(t: Tour, line: List<GeoPoint>): Boolean =
        t.days != null && t.waypoints.size >= 2 && (overviewLine(t) || t.days?.routePending == true || line.size <= t.waypoints.size)

    /**
     * The rows of a trip whose stored [line] is no route of this phone ([unrouted]) with the planner's day numbers [facts]
     * (`RouteItems.browserFacts`: tag 10 while it still belongs to the trip; night decision 2026-12-04): a day with numbers shows
     * them (and is flagged above a limit by them), a day without – or every day when there are none – shows none ([DayPickRow.known]),
     * never values along the overview line or a stand-in. A routed line: the rows as they are. Pure.
     */
    fun withNumbers(t: Tour, line: List<GeoPoint>, rows: List<DayPickRow>, facts: List<com.onpath.app.routing.DayFacts?>?): List<DayPickRow> {
        if (!unrouted(t, line)) return rows
        val fs = facts?.takeIf { it.size == rows.size }
        if (facts != null && fs == null) com.onpath.app.debug.Problems.warn("routes", "The planner's day numbers of \"${t.name}\" are for ${facts.size} day(s), the trip has ${rows.size} – shown without numbers")
        val limits = t.days?.limits ?: com.onpath.app.routing.DayLimits.NONE
        return rows.map { r ->
            val f = fs?.getOrNull(r.n - 1) ?: return@map r.copy(known = false, over = emptySet())
            val over = buildSet {
                limits.maxTimeMin?.let { if (f.timeS > it * 60) add(com.onpath.app.routing.DayLimitKind.TIME) }
                limits.maxAscentM?.let { if (f.ascentM > it) add(com.onpath.app.routing.DayLimitKind.ASCENT) }
            }
            r.copy(distanceM = f.distanceM.toDouble(), ascentM = f.ascentM.toDouble(), timeS = f.timeS.toDouble(), over = over, known = true)
        }
    }

    /** [t]'s stored line is the planner's overview line (sync item field 12; [com.onpath.app.data.MultiDay.overviewLine]). */
    fun overviewLine(t: Tour): Boolean = t.days?.overviewLine == true

    /**
     * The overview line is thinned (30–100 m tolerance, PlanOverview): on a straight road its points can lie kilometres apart,
     * and the planner's open ends are found on a line by its points (PlanDays.OPEN_END_MAX_M, 200 m) – so its days are worked
     * out on it with a point at least every this many metres (never stored).
     */
    const val OVERVIEW_STEP_M = 50.0

    /** [line] with points put in on its straight pieces so that no two follow farther apart than [stepM]. Pure. */
    fun dense(line: List<GeoPoint>, stepM: Double): List<GeoPoint> {
        if (line.size < 2) return line
        val out = ArrayList<GeoPoint>(line.size * 2)
        out += line[0]
        for (i in 1 until line.size) {
            val a = line[i - 1]; val b = line[i]
            val k = kotlin.math.ceil(com.onpath.app.data.Geo.distance(a, b) / stepM).toInt().coerceIn(1, 100_000)
            for (j in 1 until k) { val f = j.toDouble() / k; out += GeoPoint(a.lat + (b.lat - a.lat) * f, a.lon + (b.lon - a.lon) * f) }
            out += b
        }
        return out
    }

    /** What the days of a trip are worked out on: [line], or null with the reason [why] (said in My routes, never a guess). */
    data class DaysLine(val line: List<GeoPoint>?, val why: String? = null)

    /**
     * The line [t]'s days are worked out on (field 2026-12-04, S10 0.18.19). A routed [stored] line: itself. A trip not routed
     * yet ([unrouted]): on its bare stops every day end sat ON a stop and a day between a stop and a grey end had no stretch
     * (could not be opened) – so the stand-in is its stops with the planner's open day ends put in on their legs: the days end
     * exactly where the browser put them. Only the planner's ends (captain 2026-12-04): a day end this phone placed on a straight
     * line would be an invented place – when the trip's open ends are missing or do not fit, no day is worked out (null, [DaysLine.why]).
     * Never stored, never synced; the numbers along it are no route's ([DayPickUi.routed]). Pure.
     */
    fun daysLine(t: Tour, stored: List<GeoPoint>): DaysLine {
        // the planner's overview line: its days on it (the open ends lie on it within its tolerance), never a stand-in
        if (!unrouted(t, stored)) return DaysLine(stored)
        // flattened, a gap (no route there) is a straight piece: for the days and the map corridor of all days (MD-11, MapCleanup)
        // that is a precaution – more areas, never fewer; it is never drawn (the pictures draw the stored segments, DayPickUi.segments)
        if (overviewLine(t) && stored.size >= 2) return DaysLine(dense(stored, OVERVIEW_STEP_M))
        val d = t.days ?: return DaysLine(stored)
        val pts = t.waypoints.map { GeoPoint(it.lat, it.lon) }
        val marks = PlanDays.clean(pts, d.nights).size
        val need = maxOf(d.days, marks + 1) - 1 - marks
        val ends = d.openEnds.orEmpty()
        fun no(why: String) = DaysLine(null, "not routed yet and $why – no day end is guessed on a straight line")
        if (ends.size != need) return no("${ends.size} open day end(s) from the planner for $need")
        if (ends.any { it.after !in 0 until pts.lastIndex } || ends.zipWithNext().any { (a, b) -> b.after < a.after }) return no("its open day ends are not in order")
        // the stored line's values where it holds one per stop (its heights)
        val stops = if (stored.size == pts.size) stored else pts
        val byLeg = ends.groupBy { it.after }
        return DaysLine(stops.flatMapIndexed { i, p -> listOf(p) + byLeg[i].orEmpty().map { GeoPoint(it.lat, it.lon) } })
    }

    /**
     * On a stand-in line ([daysLine]) every grey day end of [days] is one of [t]'s open ends from the planner (none worked out
     * here). True on a routed line.
     */
    fun endsFromPlanner(t: Tour, stored: List<GeoPoint>, days: TourDays): Boolean {
        if (!unrouted(t, stored)) return true
        if (overviewLine(t)) {
            // on the overview line each grey end lies at its open end from the planner (placed on the line, PlanDays.OPEN_END_MAX_M)
            val ends = t.days?.openEnds.orEmpty()
            val grey = days.proposals.sortedBy { it.lineIndex }
            return grey.size == ends.size && grey.zip(ends).all { (g, e) -> com.onpath.app.data.Geo.distance(g.point, GeoPoint(e.lat, e.lon)) <= PlanDays.OPEN_END_MAX_M }
        }
        val given = t.days?.openEnds.orEmpty().map { it.lat to it.lon }.toSet()
        return days.proposals.all { (it.point.lat to it.point.lon) in given }
    }

    /**
     * How far a day's start or end may lie from where the ridden tour's day started / ended and still be that day (owner
     * 2026-11-27): 200 m – a stop the router moved onto its way, a night mark nudged in the planner stay the day; a day end
     * moved to the next village, a day added before it (the days renumber) or the route turned round do not.
     */
    const val SAME_END_M = com.onpath.app.ui.MultiDayFlow.SAME_END_M

    /** The start and end of each day along [line] (the day's stretch, [DayPickRow.fromLine]..[DayPickRow.toLine]). */
    fun dayEnds(line: List<GeoPoint>, rows: List<DayPickRow>): Map<Int, Pair<GeoPoint, GeoPoint>> {
        if (line.isEmpty()) return emptyMap()
        return rows.associate { r ->
            val a = r.fromLine.coerceIn(0, line.lastIndex); val b = r.toLine.coerceIn(a, line.lastIndex)
            r.n to (line[a] to line[b])
        }
    }

    /**
     * Recorded tour [t] rode the day whose ends are [ends] now: both its ridden ends ([Tour.planEnds]) lie within [SAME_END_M]
     * of them. Unknown ends on either side never match (no ✓ claimed that cannot be checked).
     */
    fun matches(t: Tour, ends: Pair<GeoPoint, GeoPoint>?): Boolean {
        val r = t.planEnds ?: return false
        val e = ends ?: return false
        return com.onpath.app.data.Geo.distance(r.first, e.first) <= SAME_END_M && com.onpath.app.data.Geo.distance(r.second, e.second) <= SAME_END_M
    }

    /** The rows of [t]'s [days] along its stored [line]; [tours] = My routes' list (the recorded tours that rode a day). */
    fun rows(t: Tour, days: TourDays, tours: List<Tour>, line: List<GeoPoint> = emptyList()): List<DayPickRow> {
        val nights = t.days?.nights.orEmpty()
        fun known(s: String?) = s?.trim()?.takeIf { it.isNotEmpty() }
        // a plan point's name, else its night's hotel name – "as the plan has them", no place lookup
        fun nameAt(i: Int?): String? = i?.let { known(t.waypoints.getOrNull(it)?.name) ?: nights[it]?.hotel?.let { h -> known(h.name) } }
        val ends: List<Int?> = listOf<Int?>(0) + days.days.map { d -> d.end?.planIndex ?: if (d.end == null) t.waypoints.lastIndex else null }
        var startLine = 0
        val rows = days.days.mapIndexed { k, d ->
            val endLine = d.end?.lineIndex ?: Int.MAX_VALUE
            DayPickRow(d.number, nameAt(ends[k]), nameAt(ends[k + 1]), d.distanceM, d.ascentM, d.timeS, d.end?.kind, null,
                startLine, endLine, d.over).also { startLine = d.end?.lineIndex ?: startLine }
        }
        val e = dayEnds(line, rows)
        val rode = ridden(t.uuid, tours, e)
        val began = started(t.uuid, tours, e)
        return rows.map { it.copy(riddenMs = rode[it.n], startedMs = began[it.n]) }
    }

    /** The recorded tours (not in the bin, not recording) that rode a day of route [uuid] whose ends still [matches]. */
    private fun rides(uuid: String, tours: List<Tour>, ends: Map<Int, Pair<GeoPoint, GeoPoint>>): List<Tour> {
        if (uuid.isEmpty()) return emptyList()
        return tours.filter { it.kind == TourKind.RECORDED && it.deletedMs == null && it.state != "active" && it.planUuid == uuid && (it.planDay ?: 0) > 0 }
            .filter { matches(it, ends[it.planDay]) }
    }

    /**
     * The days of route [uuid] done (✓): day → when the newest recorded tour that rode it TO ITS GOAL ([Tour.planReached], MD-5,
     * owner 2026-11-28) was recorded – ridden twice, the newest finished one counts. A tour in the recycle bin or still recording
     * does not count (deleting it takes the ✓ away), nor one whose day no longer starts and ends where it rode it ([matches]
     * with the day's [ends] now – the route was changed since, owner 2026-11-27).
     */
    fun ridden(uuid: String, tours: List<Tour>, ends: Map<Int, Pair<GeoPoint, GeoPoint>>): Map<Int, Long> =
        rides(uuid, tours, ends).filter { it.planReached == true }.groupBy { it.planDay!! }.mapValues { (_, l) -> l.maxOf { it.createdMs } }

    /**
     * The days of route [uuid] begun but not done („angefangen am …“, MD-5): a recording tied to the day stopped before its goal
     * ([Tour.planReached] false); day → the newest such recording. A day that is done is not in here.
     */
    fun started(uuid: String, tours: List<Tour>, ends: Map<Int, Pair<GeoPoint, GeoPoint>>): Map<Int, Long> {
        val all = rides(uuid, tours, ends)
        val done = all.filter { it.planReached == true }.map { it.planDay!! }.toSet()
        return all.filter { it.planReached == false && it.planDay !in done }.groupBy { it.planDay!! }.mapValues { (_, l) -> l.maxOf { it.createdMs } }
    }

    /**
     * The recorded [track] reached [goal] (MD-5: a day is done when navigated to its goal – the arrival is within [SAME_END_M]):
     * a point within [SAME_END_M] of the goal after the track was farther away than that once – so a round day standing at its
     * start does not count, one ridden away and back does. Pure.
     */
    fun reached(track: List<GeoPoint>, goal: GeoPoint): Boolean {
        var away = false
        for (p in track) {
            val d = com.onpath.app.data.Geo.distance(p, goal)
            if (d > SAME_END_M) away = true else if (away) return true
        }
        return false
    }

    /**
     * The day to highlight: the one after the last day ridden, while it is not ridden itself; else the first day not ridden;
     * null when every day of [count] is ridden.
     */
    fun next(count: Int, ridden: Set<Int>): Int? {
        val after = ridden.filter { it in 1..count }.maxOrNull()?.plus(1)
        if (after != null && after <= count && after !in ridden) return after
        return (1..count).firstOrNull { it !in ridden }
    }

    /**
     * The rows as the planner's day table ([com.onpath.app.ui.DayTables], owner 2026-11-27): „Tag N“ + „von → nach“ (the
     * shared [com.onpath.app.routing.DayRowText]), km · Σ km · ↑ m · time, the total row.
     */
    fun table(rows: List<DayPickRow>): com.onpath.app.ui.DayTableUi =
        com.onpath.app.ui.DayTables.of(rows.map { com.onpath.app.ui.DayTables.day(it.n, it.distanceM, it.ascentM, it.timeS, it.end, it.over) },
            rows.map { com.onpath.app.routing.DayRowText.places(it.from, it.to) }).let { u ->
            if (rows.all { it.known }) u else u.copy(lines = u.lines.mapIndexed { i, l -> l.copy(numbers = rows.getOrNull(i)?.known ?: false) })
        }

    /** The saved multi-day route with [uuid] in My routes' list (planned, not in the bin); null = none. */
    fun route(uuid: String, tours: List<Tour>): Tour? =
        tours.firstOrNull { it.uuid == uuid && it.kind == TourKind.PLANNED && it.deletedMs == null && !it.draft && it.days != null }

    /** A card of My routes opens the day sheet (a saved multi-day route), not the normal overview. */
    fun opens(t: Tour): Boolean = t.kind == TourKind.PLANNED && t.days != null && !t.draft && t.deletedMs == null && t.uuid.isNotEmpty()

    /**
     * Gemacht's line: the recorded tours' route names ([Tour.planName]) and whether that route's day sheet can open. A route in
     * My routes whose day no longer [matches] the ride ([endsOf]: its day ends now, null = not known) claims nothing – no line.
     * A route that is gone: the plan copy's name ([planName]), no tap.
     */
    fun named(list: List<Tour>, planName: (Long) -> String?, endsOf: (Tour) -> Map<Int, Pair<GeoPoint, GeoPoint>>?): List<Tour> {
        val routes = list.filter { it.kind == TourKind.PLANNED && it.deletedMs == null && !it.draft && it.days != null }.associateBy { it.uuid }
        return list.map { t ->
            val uuid = t.planUuid?.takeIf { t.kind == TourKind.RECORDED && (t.planDay ?: 0) > 0 } ?: return@map t
            val r = routes[uuid]
            when {
                r == null -> t.copy(planName = planName(t.id), planOpens = false)
                matches(t, endsOf(r)?.get(t.planDay)) -> t.copy(planName = r.name, planOpens = true)
                else -> t.copy(planName = null, planOpens = false)
            }
        }
    }
}
