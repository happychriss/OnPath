@file:JvmName("WebApiKt") // one facade with WebApi.kt: the page's exports stay top-level names of the module
@file:JvmMultifileClass
package com.onpath.web

import com.onpath.app.data.AppSettings
import com.onpath.app.data.Format
import com.onpath.app.data.Geo
import com.onpath.app.routing.WayChoice
import com.onpath.app.routing.GeoPoint
import com.onpath.app.routing.Planner
import com.onpath.app.time.RouteTimes
import com.onpath.app.routing.Activity
import com.onpath.app.time.Pace
import com.onpath.app.time.TimeEstimate
import com.onpath.strings.*
import org.teavm.jso.JSExport

/**
 * The pace setting on the web (owner 2026-10-29: "like the app's Settings → Pace", in the activity drop-down). The
 * app keeps one level for hiking and one for cycling ([AppSettings.hikePace] / [AppSettings.bikePace], Prefs keys
 * "hikePaceLevel" / "bikePaceLevel"); every plan time, the long-route estimate aside (the app: Average), and an
 * imported track's model time use it through the app's own [TimeEstimate.planFactors]. The page remembers the two
 * levels in localStorage and hands them over with [set] after the engine loaded.
 */
object WebPace {
    /** Only the two pace fields are used; the rest stays the app's defaults. */
    var settings = AppSettings()
        private set

    /** [hike] / [bike] = [Pace] names; unknown → the app's rule ([Pace.of]: "NORMAL" → Average, else the default). */
    fun set(hike: String, bike: String): String {
        settings = settings.copy(hikePace = Pace.of(hike), bikePace = Pace.of(bike))
        return "{\"hike\":" + Engine.str(settings.hikePace.name) + ",\"bike\":" + Engine.str(settings.bikePace.name) + "}"
    }

    fun factors(a: Activity) = TimeEstimate.planFactors(a, settings)

    /**
     * The drop-down's pace section for [activity]'s group – the app's PaceSection (ui/PaceSettings.kt): title "Your
     * pace", the group ("Hiking" / "Cycling · Trekking bike"), the five levels with what each means for this activity,
     * the chosen one, and the intro line. JSON.
     */
    fun choices(activity: String): String {
        val a = Activity.valueOf(activity)
        val bike = TimeEstimate.isBike(a)
        val group = if (bike) Txt.s(Res.string.settings_pace_cycling, a.navName) else Txt.s(Res.string.settings_pace_hiking)
        val on = TimeEstimate.pace(a, settings)
        return buildString {
            append("{\"title\":").append(Engine.str(Txt.s(Res.string.settings_page_pace)))
            append(",\"group\":").append(Engine.str(if (bike) "bike" else "hike"))
            append(",\"groupLabel\":").append(Engine.str(group))
            append(",\"intro\":").append(Engine.str(Txt.s(Res.string.settings_pace_intro)))
            append(",\"selected\":").append(Engine.str(on.name))
            append(",\"levels\":").append(Pace.entries.joinToString(",", "[", "]") {
                "{\"key\":" + Engine.str(it.name) + ",\"label\":" + Engine.str(it.label) + ",\"meaning\":" + Engine.str(it.meaning(a)) + "}"
            })
            // the „Wegwahl“ choices this activity offers (routing/WayChoice), as bits of the routing value
            append(",\"ways\":").append(listOf(WayChoice.NATURE, WayChoice.LESS_ASPHALT, WayChoice.MORE_ASPHALT).filter { WayChoice.offered(a, it) }.joinToString(",", "[", "]"))
            append('}')
        }
    }

    /**
     * The last plan's time again with the current pace (no new routing): what the sheet shows after a pace change.
     * Same call as [Engine.plan] ([TimeEstimate.planSeconds]), so the number is the one a new plan would give.
     * "null" when the last plan was made for other points, activity or level (the page then plans again).
     */
    fun planTime(points: String, activity: String, sac: Int): String {
        val a = Activity.valueOf(activity)
        val p = Engine.lastPlanPoints(Engine.parsePoints(points), a, sac) ?: return "null"
        val s = if (p.size >= 2) TimeEstimate.planSeconds(p, a, factors(a)) else 0.0
        return "{\"timeS\":" + Engine.num(s) + ",\"time\":" + Engine.str(com.onpath.app.routing.PlannedNumbers.time(s)) + "}"
    }

    /** [RouteTimes] of the last line asked for in [rangeStats] (dragging asks many times for the same line). */
    private var rangeTimes: Triple<List<GeoPoint>, Activity, RouteTimes>? = null

    /**
     * A stretch of the last plan between [fromM] and [toM] metres along its line (the big profile's marked range, owner
     * 2026-11-06): length, time and climb with the plan's own rules – the time from the same [RouteTimes] the plan's
     * total comes from ([TimeEstimate.planSeconds]: pace factors, [TimeEstimate.round]), climb with the plan's
     * hysteresis ([Planner.ELE_FILTER_M]: BRouter's 10 m filter) counted along the WHOLE line ([Geo.routeClimbAlong]) and
     * taken as the difference at the range's two ends – the way the days are cut ([com.onpath.app.routing.DayLine.upM]),
     * so a day's profile says the day row's climb (Pixel test 2026-12-05: row ↑ 409 m, profile ↑ 399 m with a filter
     * started afresh at the day's start) and ranges side by side add up to the plan's total. Distances along the line as
     * [Geo.cumulative] counts them (the profile's own). "null" when the last plan was made for other points, activity or
     * level.
     */
    fun rangeStats(points: String, activity: String, sac: Int, fromM: Double, toM: Double): String {
        val a = Activity.valueOf(activity)
        val p = Engine.lastPlanPoints(Engine.parsePoints(points), a, sac) ?: return "null"
        return rangeJson(p, a, fromM, toM)
    }

    /** [rangeStats] on the routed line [p]. */
    internal fun rangeJson(p: List<GeoPoint>, a: Activity, fromM: Double, toM: Double): String {
        if (p.size < 2) return "null"
        val cum = Geo.cumulative(p)
        val total = cum.last()
        val from = minOf(fromM, toM).coerceIn(0.0, total)
        val to = maxOf(fromM, toM).coerceIn(0.0, total)
        val rt = rangeTimes?.takeIf { it.first === p && it.second == a }?.third
            ?: RouteTimes.of(p, a).also { rangeTimes = Triple(p, a, it) }
        val f = factors(a)
        val g = rt.between(from, to)
        val s = TimeEstimate.round(g.indices.sumOf { f[it] * g[it] })
        val climb = rangeClimb?.takeIf { it.first === p }?.second
            ?: Geo.routeClimbAlong(p.map { it.ele }, Planner.ELE_FILTER_M).also { rangeClimb = p to it }
        val up = along(climb.first, cum, to) - along(climb.first, cum, from)
        val down = along(climb.second, cum, to) - along(climb.second, cum, from)
        val len = to - from
        return "{\"lengthM\":" + Engine.num(len) + ",\"timeS\":" + Engine.num(s) + ",\"upM\":" + Engine.num(up) +
            ",\"downM\":" + Engine.num(down) + ",\"text\":" +
            Engine.str(Format.distance(len) + " · " + Format.duration(s) + " · ↑ " + Format.meters(up) + " ↓ " + Format.meters(down)) + "}"
    }

    /** The climb along the last line asked for in [rangeStats] ([Geo.routeClimbAlong]: ascent, descent from the start). */
    private var rangeClimb: Pair<List<GeoPoint>, Pair<DoubleArray, DoubleArray>>? = null

    /**
     * [v] (a value per line point, [cum] = its cumulative distances) at [m] metres along, between its points. Within
     * [SNAP_M] of a point that point's own value: the page gets a day's ends rounded to 0.1 m (WebDays.view) and the day
     * row takes the values at the line points ([com.onpath.app.routing.PlanDays]) – a hair off must not change the metre shown.
     */
    private fun along(v: DoubleArray, cum: DoubleArray, m: Double): Double {
        val hi = cum.indexOfFirst { it >= m }
        if (hi < 0) return v.last()
        if (hi == 0) return v[0]
        val lo = hi - 1
        if (cum[hi] - m <= SNAP_M) return v[hi]
        if (m - cum[lo] <= SNAP_M) return v[lo]
        val span = cum[hi] - cum[lo]
        return if (span > 0) v[lo] + (v[hi] - v[lo]) * (m - cum[lo]) / span else v[hi]
    }

    private const val SNAP_M = 0.1
}

// ---- exports for the page (TeaVM; the module's names, see WebApi.kt) ----
// pace setting (WebPace.kt – the app's Settings → Pace)
@JSExport fun paceSet(hike: String, bike: String): String = WebPace.set(hike, bike)
@JSExport fun paceChoices(activity: String): String = WebPace.choices(activity)
@JSExport fun planTime(points: String, activity: String, sac: Int): String = WebPace.planTime(points, activity, sac)
/** The big profile's marked range: length, time and climb of the last plan between two distances (WebPace.rangeStats). */
@JSExport fun rangeStats(points: String, activity: String, sac: Int, fromM: Double, toM: Double): String = WebPace.rangeStats(points, activity, sac, fromM, toM)
