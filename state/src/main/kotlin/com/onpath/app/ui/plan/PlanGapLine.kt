package com.onpath.app.ui.plan

import com.onpath.app.domain.PlanGap
import com.onpath.app.domain.PlanGaps
import com.onpath.app.routing.PlannedLeg
import com.onpath.app.routing.PlannedRoute

/**
 * The app's side of „a leg without a way“ (captain 2026-12-11, B – Chriss' Papua New Guinea plan; the planner since
 * 071a8a354, WebPlanRules.gapsJson): the plan sheet's red line names the goal when the last leg has no way, the
 * router's sentence is never lost behind a gap line ([PlanGaps.withFailedLegs]); on the map such a leg is red dashed,
 * a leg still waiting / not worked out keeps the blue dashed look ([drawnNoWay]).
 */
object PlanGapLine {
    /**
     * The red line: [line] = the detour / reach / gap line as before (or null), [gaps] the plan's gaps, [goalIndex] the
     * last point's index, [route] the shown route, [error] the route's own red sentence (not the routing-data notice).
     * Null = nothing in red beyond [error] itself.
     */
    fun of(line: String?, gaps: List<PlanGap>, goalIndex: Int, route: PlannedRoute?, error: String?): String? =
        PlanGaps.withFailedLegs(line, gaps, goalIndex, route?.legs?.lastOrNull()?.noWay == true, error)

    /** The map draws this leg red dashed: a straight leg the router said „no route“ for. */
    fun drawnNoWay(leg: PlannedLeg): Boolean = leg.straight && leg.noWay
}
