package com.onpath.web

import com.onpath.app.domain.PlanGap
import com.onpath.app.domain.PlanGaps
import com.onpath.app.routing.Activity
import com.onpath.app.routing.GeoPoint
import com.onpath.app.routing.PlanReach
import com.onpath.app.routing.PlanResult
import com.onpath.app.routing.PlannedLeg
import com.onpath.app.routing.PlannedRoute
import com.onpath.strings.Res
import com.onpath.strings.Txt
import com.onpath.strings.plan_point_destination
import com.onpath.strings.plan_reach_none
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A leg the router has no way for never goes unsaid (Chriss 2026-12-10, Papua New Guinea: „auch hier ist das Ziel nicht
 * erreichbar, oder?“ – the planner named only ③; captain 2026-12-11, B): when the LAST leg has no way, the red line names
 * the goal too („③, Ziel nicht erreichbar“), and „Show“ has the failed stretch to show; a failed leg elsewhere keeps the
 * router's sentence behind the gap line as „(+1 weitere)“ – the app's PlanPanel does the same.
 */
class WebNoWayLineTest {
    private val p = listOf(GeoPoint(-5.21, 145.80), GeoPoint(-5.215, 145.795), GeoPoint(-5.15, 145.79), GeoPoint(-5.553, 150.143))
    private val end3 = GeoPoint(-5.152, 145.793) // where the route reaches nearest ③
    private val gap3 = PlanGap(2, p[2], end3, 370.0)
    private val error = "Punkt 3 → 4: kein Weg gefunden"

    private fun result(gaps: List<PlanGap>, lastNoWay: Boolean, middleFails: Boolean = false): PlanResult {
        val legs = listOf(
            PlannedLeg(listOf(p[0], p[1]), straight = middleFails, noWay = middleFails),
            PlannedLeg(listOf(p[1], end3), false),
            PlannedLeg(listOf(end3, p[3]), straight = lastNoWay, noWay = lastNoWay))
        val route = PlannedRoute(legs, 20_000.0, 10.0, 10.0, 3600.0, error)
        return PlanResult(p, route, Activity.BIKE_TOURING, 2, emptySet(), emptySet(), p, false, emptySet(), gaps, emptyList())
    }

    private fun text(json: String): String = Regex(""""text":"([^"]*)"""").find(json)!!.groupValues[1]
    private val goal get() = Txt.s(Res.string.plan_point_destination)

    @Test fun theLastLegWithoutAWayNamesTheGoalBesideTheGap() {
        val json = WebPlanRules.gapsJson(result(listOf(gap3), lastNoWay = true), emptyMap(), PlanReach(2, PlanReach.Fix.None, listOf(end3, p[2])))
        assertEquals(Txt.s(Res.string.plan_reach_none, PlanGaps.pointSign(2) + ", " + goal), text(json))
    }

    @Test fun theLastLegWithoutAWayAndNoGapSaysTheGoalAndShowsTheStretch() {
        val json = WebPlanRules.gapsJson(result(emptyList(), lastNoWay = true), emptyMap(), null)
        assertEquals(Txt.s(Res.string.plan_reach_none, goal), text(json))
        // „Anzeigen“ shows the stretch without a way (there is no gap to show)
        assertTrue(json, json.contains("\"way\":[[-5.152000,145.793000],[-5.553000,150.143000]]"))
    }

    @Test fun aFailedLegElsewhereKeepsTheRoutersSentenceBehindTheReachLine() {
        val reach = PlanReach(2, PlanReach.Fix.None, listOf(end3, p[2]))
        val json = WebPlanRules.gapsJson(result(listOf(gap3), lastNoWay = false, middleFails = true), emptyMap(), reach)
        assertEquals(PlanGaps.withMore(PlanGaps.reachText(listOf(gap3), reach)!!, 1), text(json))
    }
}
