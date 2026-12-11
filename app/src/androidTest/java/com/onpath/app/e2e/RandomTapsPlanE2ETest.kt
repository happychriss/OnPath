package com.onpath.app.e2e

import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Test
import org.junit.runner.RunWith

/**
 * H5 „wilder Rumklick im Plan-Modus“ (owner Chriss 2026-12-11): one person's restless round in Plan, all by real taps and
 * holds ([PlanTapSteps]) – bike chosen in the picker, a start by a hold in Meran, a goal by a hold on the Ortler summit (no
 * way for bikes: the last leg red dashed, the red line names the goal), a POI's details and its „Google Maps“ (the outgoing
 * intent caught, nothing opened), the POI held and taken as a stop, a place shared from Google Maps taken as a stop. At the
 * end no point is lost, the order holds, nothing crashed and the problem log has no WARN / ERROR.
 */
@RunWith(AndroidJUnit4::class)
class RandomTapsPlanE2ETest : E2EBase() {
    @Test fun wildTapsInPlanLoseNothing() {
        val steps = PlanTapSteps(hands)
        steps.planStart()
        steps.noWayGoal()
        steps.poiToGoogleMapsAndBack()
        steps.poiAsStop()
        steps.sharedPlaceIntoRoute()
        steps.nothingLost()
    }
}
