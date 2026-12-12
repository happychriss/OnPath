package com.onpath.app.ui.plan

import com.onpath.app.domain.PlanGap
import com.onpath.app.domain.PlanGaps
import com.onpath.app.routing.GeoPoint
import com.onpath.app.routing.PlannedLeg
import com.onpath.app.routing.PlannedRoute
import com.onpath.strings.*
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** A leg without a way in the app, as the planner (captain 2026-12-11, B): the goal named, the leg drawn red. Synthetic legs. */
class PlanGapLineTest {
    private val a = GeoPoint(-6.0, 147.0); private val b = GeoPoint(-6.1, 147.1); private val c = GeoPoint(-6.5, 147.6)
    private fun route(vararg legs: PlannedLeg) = PlannedRoute(legs.toList(), 0.0, 0.0, 0.0, 0.0, null)
    private val routed = PlannedLeg(listOf(a, b), straight = false)
    private val noWay = PlannedLeg(listOf(b, c), straight = true, noWay = true)
    private val waiting = PlannedLeg(listOf(b, c), straight = true)
    private val goal = Txt.s(Res.string.plan_point_destination)
    private val error = "Keine Route gefunden"

    @Test fun theLastLegWithoutAWayNamesTheGoal() {
        assertEquals(Txt.s(Res.string.plan_reach_none, goal).replaceFirstChar { it.uppercase() },
            PlanGapLine.of(null, emptyList(), 2, route(routed, noWay), error, null))
    }

    @Test fun aLoneUnreachablePointAndTheGoalInOneLine() {
        val gaps = listOf(PlanGap(1, b, a, 300.0))
        val line = Txt.s(Res.string.plan_reach_none, PlanGaps.pointSign(1)).replaceFirstChar { it.uppercase() }
        assertEquals(Txt.s(Res.string.plan_reach_none, PlanGaps.pointSign(1) + ", " + goal).replaceFirstChar { it.uppercase() },
            PlanGapLine.of(line, gaps, 2, route(routed, noWay), error, null))
    }

    @Test fun aWaitingLastLegAddsNothing() {
        assertNull(PlanGapLine.of(null, emptyList(), 2, route(routed, waiting), null, null))
    }

    @Test fun theRoutersSentenceIsNeverLostBehindAGapLine() {
        val line = "Letzte 180 m zu „Taser Alm“: kein Weg"
        assertEquals(PlanGaps.withMore(line, 1), PlanGapLine.of(line, listOf(PlanGap(1, b, a, 180.0)), 2, route(routed, waiting), error, null))
        assertEquals(line, PlanGapLine.of(line, listOf(PlanGap(1, b, a, 180.0)), 2, route(routed, waiting), null, null))
    }

    @Test fun theMapLook() {
        assertEquals(PlanGapLine.NO_WAY_COLOR, PlanGapLine.look(noWay))
        assertEquals(PlanGapLine.WAITING_COLOR, PlanGapLine.look(waiting))
        assertEquals(PlanGapLine.WAITING_COLOR, PlanGapLine.look(routed.copy(direct = true))) // a direct line as before
        assertNull(PlanGapLine.look(routed))
        assertEquals(listOf(b, c), PlanGapLine.goalWay(route(routed, noWay)))
        assertNull(PlanGapLine.goalWay(route(routed, waiting)))
    }

    @Test fun theRoutingDataNoticeIsNoFailedLeg() {
        val line = "Letzte 180 m zu „Taser Alm“: kein Weg"
        // the notice („Routendaten laden …“) is an info line of its own, never a „+1 weitere“ behind the red line
        assertEquals(line, PlanGapLine.of(line, listOf(PlanGap(1, b, a, 180.0)), 2, route(routed, waiting),
            com.onpath.app.data.RoutingDataNotice.LOADING, null))
    }

    @Test fun onlyANoWayLegIsDrawnRed() {
        assertTrue(PlanGapLine.drawnNoWay(noWay))
        assertFalse(PlanGapLine.drawnNoWay(waiting))
        assertFalse(PlanGapLine.drawnNoWay(routed))
        assertFalse(PlanGapLine.drawnNoWay(routed.copy(noWay = true))) // never on a routed leg
    }
}
