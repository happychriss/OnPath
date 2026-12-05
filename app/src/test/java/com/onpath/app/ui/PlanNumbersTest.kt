package com.onpath.app.ui

import com.onpath.app.routing.Activity
import com.onpath.app.routing.GeoPoint
import com.onpath.app.routing.PlannedLeg
import com.onpath.app.routing.PlannedRoute
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Only a routed stretch has numbers (route-not-ready rule 2, captain 2026-12-04): the plan sheet's time · km · ↑ · difficulty. */
class PlanNumbersTest {
    private val a = GeoPoint(46.60, 11.10); private val b = GeoPoint(46.61, 11.13); private val c = GeoPoint(46.62, 11.10)
    private fun ui(vararg straight: Boolean) = PlanUi(straight.size + 1,
        PlannedRoute(straight.map { PlannedLeg(listOf(a, b, c), it) }, 12_480.0, 842.0, 310.0, 4.6 * 3600, null),
        routing = false, error = null, canUndo = true, canRedo = false, activity = Activity.HIKE)

    @Test fun everyLegRoutedShowsTheNumbers() = assertTrue(ui(false, false).numbers)

    @Test fun oneLegNotRoutedShowsNoNumbersAtAll() {
        assertFalse(ui(false, true).numbers)
        assertFalse(ui(true).numbers)
    }

    @Test fun noRouteNoNumbers() = assertFalse(ui(false).copy(route = null).numbers)
}
