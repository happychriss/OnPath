package com.onpath.app.domain

import com.onpath.strings.*
import com.onpath.app.data.Format
import com.onpath.app.data.Geo
import com.onpath.app.data.LastActivity
import com.onpath.app.routing.Activity
import com.onpath.app.routing.GeoPoint
import com.onpath.app.routing.PlanDetour
import com.onpath.app.routing.PlanReach

/**
 * A plan point the route does not reach: the router only gets to [routeEnd] (its nearest allowed way, up to 1 km away –
 * a summit above the T level, a via ferrata, a point off any path). [distanceM] = the missing piece. [skipped] = a stop on
 * a way the route still leaves out (BRouter's via correction, see `PlannedRoute.skipped`) – reached by a way, but not
 * by this line.
 */
data class PlanGap(val index: Int, val point: GeoPoint, val routeEnd: GeoPoint, val distanceM: Double, val skipped: Boolean = false)

/**
 * Unreachable plan points (owner): no message box – the map draws the missing piece grey dashed and the point
 * grey and hollow; the plan sheet shows ONE red line while it holds, e.g. `Last 180 m to "Taser Alm" not possible by
 * gravel bike` (+ "Show"). One reason only: the ways near the point are not known to the app, so it says just "not
 * possible by <activity>".
 */
object PlanGaps {
    /** Closer = the router's normal snapping onto the way next to the point (no gap worth a word). */
    const val FAR_M = 150.0
    /**
     * A skipped stop (matched on its way, line cut past it) is a gap from this far: a few metres are snapping noise. The
     * rule for "skipped" (`WaypointSnap.missesMatched`: matched spot > 15 m and > 3 × the tap's distance off the line)
     * already keeps the stop at least ~10 m off the line; this floor only guards rounding.
     */
    const val SKIPPED_MIN_M = 10.0

    /**
     * Gaps of [waypoints] on a route whose router positions are [snapped] (same order; other sizes → none): every point
     * at least [FAR_M] from the line, and the [skipped] stops (`PlannedRoute.skipped`) from [SKIPPED_MIN_M]. [kept] = the
     * points that keep their place (PlanResult.kept – the set WaypointSnap gets; no default: every caller names it), checked
     * against the drawn [line].
     */
    fun of(waypoints: List<GeoPoint>, snapped: List<GeoPoint?>, skipped: Set<Int>, kept: Set<Int>, line: List<GeoPoint>): List<PlanGap> {
        if (waypoints.size < 2 || snapped.size != waypoints.size) return emptyList()
        return waypoints.indices.mapNotNull { i ->
            val s = snapped[i] ?: return@mapNotNull null
            if (!s.lat.isFinite() || !s.lon.isFinite()) return@mapNotNull null
            val d = Geo.distance(waypoints[i], s)
            when {
                d >= FAR_M -> PlanGap(i, waypoints[i], s, d)
                i in skipped && d >= SKIPPED_MIN_M -> PlanGap(i, waypoints[i], s, d, skipped = true)
                // a kept point (pinned, named – start, goal and a night too) stays where it is, so the line may pass it by: from
                // [WaypointSnap.ON_WAY_M] off the drawn line it is not reached, and said (Chriss 2026-12-07: never unreached
                // without a word) – a free point is moved onto the line instead
                i in kept && line.size >= 2 -> com.onpath.app.routing.WaypointSnap.project(waypoints[i], line).let { on ->
                    Geo.distance(waypoints[i], on).takeIf { it >= com.onpath.app.routing.WaypointSnap.ON_WAY_M }?.let { PlanGap(i, waypoints[i], on, it) }
                }
                else -> null
            }
        }
    }

    /** Indices with a gap (they keep their place – no snapping onto a far way, no silent move of a skipped stop). */
    fun farIndices(waypoints: List<GeoPoint>, snapped: List<GeoPoint?>, skipped: Set<Int> = emptySet()): Set<Int> =
        of(waypoints, snapped, skipped, kept = emptySet(), line = emptyList()).map { it.index }.toSet() // before snapping: no line to check kept points against yet

    /** Plain activity name inside a sentence ("by gravel bike"). */
    fun activityWords(a: Activity): String = a.label

    /**
     * The sheet line for the first gap, or null without gaps: `Last 180 m to "Taser Alm" not possible by gravel bike`;
     * the start: `First 180 m from point 1 …`; a skipped stop: `Route misses point 3 by 50 m`; more gaps: ` (+2 more)`.
     * [nameOf] = a point's name (index), or null.
     */
    fun text(gaps: List<PlanGap>, activity: Activity, nameOf: (Int) -> String?): String? {
        val g = gaps.firstOrNull() ?: return null
        val d = Format.distance(Math.round(g.distanceM / 10.0) * 10.0)
        val target = nameOf(g.index)?.trim()?.takeIf { it.isNotEmpty() }?.let { Txt.s(Res.string.plan_quoted, it) }
            ?: Txt.s(Res.string.plan_gap_point, g.index + 1)
        val line = if (g.skipped) Txt.s(Res.string.plan_gap_skipped, d, target)
            else Txt.s(if (g.index == 0) Res.string.plan_gap_first else Res.string.plan_gap_last, d, target, activityWords(activity))
        return if (gaps.size > 1) withMore(line, gaps.size - 1) else line
    }

    /** A plan point's sign in a sentence: its number as a circled digit ("②", 1–20), else "point 21". */
    fun pointSign(index: Int): String =
        if (index in 0..19) (0x2460 + index).toChar().toString() else Txt.s(Res.string.plan_gap_point, index + 1)

    /**
     * The red line when the first gap's point is reached another way ([PlanReach], owner 2026-11-07, replaces
     * "Letzte 550 m … kein Weg für Wandern"): "② erst ab T2 erreichbar", "② nur mit Gravelbike erreichbar", "② mit
     * dem Rad nicht erreichbar – zu Fuß T2", "② nicht erreichbar"; more gaps: " (+1 more)". Null when [reach] is not
     * about the first gap (an older result, a skipped stop) – then [text] says it. A harder level that also saves a long
     * way ([detours], his Mutkopf plan) says it first, in his words (owner 2026-11-24): "Umweg 17,4 km notwendig, ② erst ab
     * Wandern T2 erreichbar".
     */
    fun reachText(gaps: List<PlanGap>, reach: PlanReach?, detours: List<PlanDetour> = emptyList()): String? {
        val g = gaps.firstOrNull() ?: return null
        if (reach == null || g.skipped || reach.index != g.index) return null
        val p = pointSign(g.index)
        val line = when (val f = reach.fix) {
            is PlanReach.Fix.Level -> detours.firstOrNull { it.index == g.index }
                ?.let { Txt.s(Res.string.plan_reach_level_detour, Format.distance(it.extraM), p, LastActivity.name(Activity.HIKE, f.sac)) }
                ?: Txt.s(Res.string.plan_reach_level, p, f.sac)
            is PlanReach.Fix.Bike -> Txt.s(Res.string.plan_reach_activity, p, f.activity.navName)
            is PlanReach.Fix.OnFoot -> Txt.s(Res.string.plan_reach_on_foot, p, f.sac)
            PlanReach.Fix.None -> Txt.s(Res.string.plan_reach_none, p)
        }.replaceFirstChar { it.uppercase() }
        return if (gaps.size > 1) withMore(line, gaps.size - 1) else line
    }

    /**
     * The red line of a plan point the T level sends on a long detour ([PlanDetour], owner 2026-11-21, his words from the
     * picture), with its reason (owner 2026-11-24, „Grund dazu“): "② macht 2,8 km Umweg – mit Wandern T2 kürzer"; more points: " (+1 weitere)". Null without one. Never beside a gap: a point the
     * route does not reach is the more serious line (its own line names the detour, [reachText]).
     */
    fun detourText(detours: List<PlanDetour>): String? {
        val d = detours.firstOrNull() ?: return null
        val line = Txt.s(Res.string.plan_detour, pointSign(d.index), Format.distance(d.extraM), LastActivity.name(Activity.HIKE, d.level)).replaceFirstChar { it.uppercase() }
        return if (detours.size > 1) withMore(line, detours.size - 1) else line
    }

    /**
     * The red line with the plan's failed legs in it (captain 2026-12-11, B – Chriss' Papua New Guinea plan named only ③):
     * [line] = the gap / reach line (or null); the LAST leg without a way ([goalNoWay]) names the goal – beside a lone
     * „③ nicht erreichbar“ as „③, Ziel nicht erreichbar“, alone as „Ziel nicht erreichbar“, else as „(+1 weitere)“; a
     * route [error] elsewhere is never lost behind a gap line: „(+1 weitere)“ (the app's PlanPanel ErrorLine). Null =
     * nothing to add to the router's own sentence (no gap, the goal reached).
     */
    fun withFailedLegs(line: String?, gaps: List<PlanGap>, goalIndex: Int, goalNoWay: Boolean, error: String?): String? {
        val goal = Txt.s(Res.string.plan_point_destination)
        val goalAGap = gaps.any { it.index == goalIndex }
        return when {
            goalNoWay && !goalAGap && line == null -> Txt.s(Res.string.plan_reach_none, goal).replaceFirstChar { it.uppercase() }
            goalNoWay && !goalAGap && gaps.size == 1 && line == Txt.s(Res.string.plan_reach_none, pointSign(gaps[0].index)).replaceFirstChar { it.uppercase() } ->
                Txt.s(Res.string.plan_reach_none, pointSign(gaps[0].index) + ", " + goal).replaceFirstChar { it.uppercase() }
            line != null && (goalNoWay || error != null) && !hasMore(line) -> withMore(line, 1)
            else -> line
        }
    }

    /** "<line> (+2 more)": a red line with [more] further problems behind it. */
    fun withMore(line: String, more: Int): String = Txt.s(Res.string.plan_more, line, more)

    /** The line already says "(+N more)" (any language: the count follows "(+"). */
    fun hasMore(line: String): Boolean = Regex("""\(\+\d+""").containsMatchIn(line)

    /** Where "Show" moves the map: the middle of the missing piece, close enough to see both ends. */
    fun showTarget(g: PlanGap): Pair<GeoPoint, Double> =
        GeoPoint((g.point.lat + g.routeEnd.lat) / 2, (g.point.lon + g.routeEnd.lon) / 2) to
            when { g.distanceM < 300 -> 17.0; g.distanceM < 600 -> 16.0; else -> 15.0 }
}
