package com.onpath.app.ui.plan

import com.onpath.app.data.RoutingDataNotice
import com.onpath.app.domain.DirectLegs
import com.onpath.app.domain.PlanGap
import com.onpath.app.domain.PlanGaps
import com.onpath.app.routing.GeoPoint
import com.onpath.app.routing.PlannedLeg
import com.onpath.app.routing.PlannedRoute

/**
 * The app's side of „a leg without a way“ (captain 2026-12-11, B – Chriss' Papua New Guinea plan; the planner since
 * 071a8a354, WebPlanRules.gapsJson): the plan sheet's red line names the goal when the last leg has no way, the
 * route's own red sentence is never lost behind a gap line ([PlanGaps.withFailedLegs]); on the map such a leg is red
 * dashed, a leg still waiting / not worked out keeps the blue dashed look ([look]).
 */
object PlanGapLine {
    /** The error red of a leg without a way (the planner's NO_WAY / style.css --error). */
    const val NO_WAY_COLOR = "#C62828"
    /** A straight leg still waiting / not worked out, and a direct line (not checked): the route's blue (MapController.ROUTE_COLOR). */
    const val WAITING_COLOR = "#1E3FAE"

    /**
     * The red line: [line] = the detour / reach / gap line as before (or null), [gaps] the plan's gaps, [goalIndex] the
     * last point's index, [route] the shown route; the route's own red sentence is [routeError] (null while a retry
     * runs), else the direct legs' line of [settled] (null while routing) – as PlanPanel's ErrorLine, never the
     * routing-data notice. Null = nothing in red beyond that sentence itself.
     */
    fun of(line: String?, gaps: List<PlanGap>, goalIndex: Int, route: PlannedRoute?, routeError: String?, settled: PlannedRoute?): String? {
        val error = (routeError ?: DirectLegs.text(settled))?.takeUnless { RoutingDataNotice.isNotice(it) }
        return PlanGaps.withFailedLegs(line, gaps, goalIndex, route?.legs?.lastOrNull()?.noWay == true, error)
    }

    /** The map's look of a leg: null = routed (solid), else the dashed line's colour – red for no way, blue while waiting. */
    fun look(leg: PlannedLeg): String? = when {
        drawnNoWay(leg) -> NO_WAY_COLOR
        leg.straight || leg.direct -> WAITING_COLOR
        else -> null
    }

    /** The map draws this leg red dashed: a straight leg the router said „no route“ for. */
    fun drawnNoWay(leg: PlannedLeg): Boolean = leg.straight && leg.noWay

    /** „Show“ on the goal's line when the last leg has no way: that stretch (null = it has one). */
    fun goalWay(route: PlannedRoute?): List<GeoPoint>? = route?.legs?.lastOrNull()?.takeIf(::drawnNoWay)?.points
}
