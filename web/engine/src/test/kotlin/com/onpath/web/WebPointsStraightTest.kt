package com.onpath.web

import com.onpath.app.routing.GeoPoint
import com.onpath.app.routing.PlannedLeg
import com.onpath.app.routing.PlannedRoute
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Ignore
import org.junit.Test

/**
 * The Points list's km over a leg drawn straight (no way, not worked out – route-not-ready rule 2, captain 2026-12-05):
 * its row shows none, a round trip's start row („↺ x km“ = the closing leg) too; routed legs keep theirs. The app's
 * PlanEditState.planPointRows has the same rule (PlanEditFlowTest).
 */
class WebPointsStraightTest {
    private val a = GeoPoint(51.0, 7.0)
    private val b = GeoPoint(51.01, 7.02)
    private val c = GeoPoint(51.02, 7.0)

    private fun legTexts(json: String): List<String> =
        Regex("\"legText\":(null|\"[^\"]*\")").findAll(json).map { it.groupValues[1] }.toList()

    @Test fun aStraightLegsRowShowsNoKm() {
        val r = PlannedRoute(listOf(PlannedLeg(listOf(a, b), false), PlannedLeg(listOf(b, c), true)), 5000.0, 0.0, 0.0, 0.0, "no way")
        val t = legTexts(Engine.rowsJson(listOf(a, b, c), r, emptyMap()))
        assertEquals(3, t.size)
        assertTrue(t.toString(), t[1].contains("km")) // a → b routed
        assertEquals("null", t[2]) // b → c straight
    }

    @Test fun aRoundTripsStraightClosingLegShowsNoWayBack() {
        val r = PlannedRoute(listOf(PlannedLeg(listOf(a, b), false), PlannedLeg(listOf(b, c), false), PlannedLeg(listOf(c, a), true)),
            5000.0, 0.0, 0.0, 0.0, "no way")
        val json = Engine.rowsJson(listOf(a, b, c, a), r, emptyMap())
        val t = legTexts(json)
        assertEquals(json, 3, t.size)
        assertTrue(json, json.contains("\"i\":0,") && json.contains("\"loop\":true"))
        assertEquals(json, "null", t[0]) // the way back c → a is straight: no „↺ …“
        assertTrue(json, t[1].contains("km") && t[2].contains("km"))
    }

    @Test fun aRoundTripsRoutedClosingLegKeepsItsWayBack() {
        val r = PlannedRoute(listOf(PlannedLeg(listOf(a, b), true), PlannedLeg(listOf(b, c), false), PlannedLeg(listOf(c, a), false)),
            5000.0, 0.0, 0.0, 0.0, "no way")
        val t = legTexts(Engine.rowsJson(listOf(a, b, c, a), r, emptyMap()))
        assertTrue(t.toString(), t[0].contains("↺"))
        assertEquals("null", t[1]) // a → b straight
    }

    /**
     * A plan with a hidden detour point (an anchor, §8.9: the router's legs are those of the expanded list, one more than
     * the visible pairs) and a straight leg: the row behind the straight leg still shows no km. Known gap: [Engine.rowsJson]
     * (and the app's PlanEditState.planPointRows) take the straight legs only when legs.size == points.size - 1.
     */
    @Ignore("red: with anchors legs.size != points.size - 1, so straightTo is empty and the row behind the straight leg shows km – known gap, backlog (day-climb 2026-12-05, task 4)")
    @Test fun withAHiddenDetourPointTheRowBehindAStraightLegShowsNoKm() {
        val x = GeoPoint(51.005, 7.015) // hidden detour point between a and b
        val r = PlannedRoute(listOf(PlannedLeg(listOf(a, x), false), PlannedLeg(listOf(x, b), false), PlannedLeg(listOf(b, c), true)),
            5000.0, 0.0, 0.0, 0.0, "no way")
        val t = legTexts(Engine.rowsJson(listOf(a, b, c), r, emptyMap()))
        assertEquals(3, t.size)
        assertTrue(t.toString(), t[1].contains("km")) // a → b routed (through the hidden point)
        assertEquals(t.toString(), "null", t[2]) // b → c straight
    }
}
