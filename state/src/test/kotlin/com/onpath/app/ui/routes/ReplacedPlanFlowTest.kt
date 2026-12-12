package com.onpath.app.ui.routes

import com.onpath.app.routing.Activity
import com.onpath.app.routing.AnchorSet
import com.onpath.app.routing.Anchors
import com.onpath.app.routing.GeoPoint
import com.onpath.app.routing.SharedPlan
import com.onpath.app.ui.TrackThen
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A new plan replaces the plan on the map without a question ("Restore your old plan?" went, Chriss 2026-11-29): nothing is
 * lost. A saved plan as it is stays a saved route, a changed or never saved one is under Zuletzt at once, with its own
 * activity, T level and detour points, and opens from there as it was. Flows of the REAL slices ([RoutesFlowBase]).
 */
class ReplacedPlanFlowTest : RoutesFlowBase() {
    private val anchor = GeoPoint(46.690, 11.130) // between a and b, at the precision the store keeps
    private val own = mapOf(1 to Anchors(before = listOf(anchor)))
    private val d = GeoPoint(46.720, 11.090)
    private val e = GeoPoint(46.730, 11.080)

    private fun App.oldHike() {
        planRoute.activity = Activity.HIKE; planRoute.sac = 3
        plan.pin(b)
        plan.arriving(listOf(a, b, c), AnchorSet.of(own, Activity.HIKE, 3))
        plan.edit { clear(); addAll(listOf(a, b, c)) }
    }

    private fun link(vararg pts: GeoPoint) = SharedPlan(pts.toList(), Activity.BIKE_TOURING, 2, emptySet(), emptyMap(), "From link")
    private fun pts(l: List<GeoPoint>) = l.map { it.lat to it.lon }
    private fun com.onpath.app.data.Tour.pts() = waypoints.map { it.lat to it.lon }

    @Test fun anUnchangedSavedPlanStaysASavedRoute() {
        val app = App()
        val alm = planned("Alm", "HIKE", 4, a, b, c)
        app.slice.openTour(alm); app.settle()
        app.slice.openTour(planned("Rad", "BIKE_TOURING", 2, a, c)); app.settle()
        assertEquals("no draft of a saved route as it is", 0, app.drafts().size)
        assertTrue(db.listTours().any { it.id == alm.id && it.pts() == pts(listOf(a, b, c)) })
    }

    @Test fun aChangedSavedPlanIsUnderZuletztAndItsOriginalStaysAsItWas() {
        val app = App()
        val alm = planned("Alm", "HIKE", 2, a, b, c)
        app.slice.openTour(alm); app.settle()
        app.plan.edit { add(d) }
        app.slice.openTour(planned("Rad", "BIKE_TOURING", 2, a, c)); app.settle()
        assertEquals(pts(listOf(a, b, c, d)), app.drafts().single().pts())
        assertEquals("the original is untouched", pts(listOf(a, b, c)), db.getTour(alm.id)!!.pts())
    }

    @Test fun aNeverSavedPlanIsUnderZuletztWithItsOwnProfileAndOpensAsItWas() {
        val app = App()
        app.oldHike()
        app.go.openSharedPlan(link(a, c, d)); app.settle()
        val old = app.drafts().single()
        assertEquals(pts(listOf(a, b, c)), old.pts())
        assertEquals("HIKE", old.activity); assertEquals(3, old.sac)
        app.slice.openTour(old); app.settle()
        assertEquals(listOf(a, b, c), app.plan.points.toList())
        assertEquals(Activity.HIKE, app.planRoute.activity); assertEquals(3, app.planRoute.sac)
        assertEquals(setOf(1), app.plan.pinnedIndices())
        assertEquals(own, app.plan.anchorsFor(Activity.HIKE, 3))
    }

    @Test fun aTracksPlanKeepsTheOldPlanUnderZuletztWithItsOwnProfile() {
        val app = App()
        app.oldHike()
        app.slice.openTour(recorded("Ride", "BIKE_TOURING", 3, a, c, d), trackThen = TrackThen.PLAN); app.settle()
        val old = app.drafts().single()
        assertEquals("HIKE", old.activity); assertEquals(pts(listOf(a, b, c)), old.pts())
    }

    /** How it is (owner 2026-11-12, one plan under Zuletzt): the second changed plan sends the first to the recycle bin. */
    @Test fun theSecondChangedPlanSendsTheFirstToTheRecycleBinNotAway() {
        val app = App()
        app.plan.edit { clear(); addAll(listOf(a, b, d)) }
        app.slice.openTour(planned("Rad", "BIKE_TOURING", 2, a, c)); app.settle()
        val first = app.drafts().single()
        app.plan.edit { add(e) }
        app.slice.openTour(planned("Berg", "HIKE", 2, b, c)); app.settle()
        assertEquals("one plan under Zuletzt: the second", pts(listOf(a, c, e)), app.drafts().single().pts())
        assertEquals("the first waits in the bin with its points", pts(listOf(a, b, d)), db.listDeleted().single { it.id == first.id }.pts())
    }

    /** How it is: a saved route only switched to another activity (points the same) counts as unchanged – the switch is not kept. */
    @Test fun anActivitySwitchAloneIsNotKept() {
        val app = App()
        val alm = planned("Alm", "HIKE", 4, a, b, c)
        app.slice.openTour(alm); app.settle()
        app.planRoute.activity = Activity.MTB
        app.slice.openTour(planned("Rad", "BIKE_TOURING", 2, a, c)); app.settle()
        assertEquals(0, app.drafts().size)
        assertEquals("the saved route keeps its own activity", "HIKE", db.getTour(alm.id)!!.activity)
    }

    @Test fun aPlanOfOnePointIsNotKept() {
        val app = App()
        app.plan.edit { add(a) }
        app.slice.openTour(planned("Rad", "BIKE_TOURING", 2, a, c)); app.settle()
        assertEquals(0, app.drafts().size)
    }

    /**
     * The same plan link opened again, its plan unchanged – only snapped onto its route (~25 m) – keeps no draft of itself
     * (parity with the planner 34efad1d2: CI import-smoke 48755161883 kept the snapped link plan as a second draft).
     */
    @Test fun theSameLinkOpenedAgainKeepsNoDraftOfItsOwnPlan() {
        val app = App()
        val l = link(a, c, d)
        app.go.openSharedPlan(l); app.settle()
        val routed = app.plan.points.toList()
        app.plan.moveSnapped(routed, listOf(GeoPoint(a.lat + 0.0002, a.lon - 0.0002)) + routed.drop(1)) // the route's snap
        app.go.openSharedPlan(l); app.settle()
        assertEquals("no draft of the link's own plan", 0, app.drafts().size)
    }

    /** The same link opened again after the plan was changed: the changed plan is kept (W4b). */
    @Test fun theSameLinkOpenedAgainAfterAChangeKeepsTheChangedPlan() {
        val app = App()
        val l = link(a, c, d)
        app.go.openSharedPlan(l); app.settle()
        app.plan.edit { add(e) }
        app.go.openSharedPlan(l); app.settle()
        assertEquals(pts(listOf(a, c, d, e)), app.drafts().single().pts())
    }
}
