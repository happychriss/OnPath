package com.onpath.app.domain

import com.onpath.app.data.TourKind
import com.onpath.app.routing.GeoPoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RouteRulesTest {
    private val a = GeoPoint(46.67, 11.16)
    private val b = GeoPoint(46.70, 11.20)
    private val c = GeoPoint(46.72, 11.22)

    @Test fun emptyPlanNothingSaved() {
        val m = RouteRules.menu(hasRoute = false, pointCount = 0, savedCount = 0, navigating = false, recording = false)
        assertEquals(RouteMenuState(load = false, save = false, startRecording = true), m)
        assertTrue(m.manage && m.settings)
    }

    @Test fun routePlannedWithSavedRoutes() {
        val m = RouteRules.menu(hasRoute = true, pointCount = 3, savedCount = 2, navigating = false, recording = false)
        assertTrue(m.load); assertTrue(m.save); assertFalse(m.startRecording)
    }

    @Test fun routeStillCalculatingBlocksFreeRecordingButNotSave() {
        val m = RouteRules.menu(hasRoute = false, pointCount = 2, savedCount = 1, navigating = false, recording = false)
        assertFalse(m.startRecording); assertFalse(m.save); assertTrue(m.load)
        // One point is no route yet: free recording is fine.
        assertTrue(RouteRules.menu(false, 1, 0, navigating = false, recording = false).startRecording)
    }

    @Test fun navigatingOrRecordingBlocksLoadAndRecording() {
        for ((nav, rec) in listOf(true to false, false to true, true to true)) {
            val m = RouteRules.menu(hasRoute = true, pointCount = 3, savedCount = 5, navigating = nav, recording = rec)
            assertFalse(m.load); assertFalse(m.startRecording); assertTrue(m.save); assertTrue(m.manage); assertTrue(m.settings)
        }
        val free = RouteRules.menu(hasRoute = false, pointCount = 0, savedCount = 5, navigating = true, recording = true)
        assertFalse(free.startRecording); assertFalse(free.load)
    }

    /** ☰ → Plan speichern: enabled once a route line exists, also during a tour. */
    @Test fun saveInTheMenuOnceThereIsARoute() {
        val tour = RouteRules.menu(hasRoute = true, pointCount = 3, savedCount = 1, navigating = true, recording = true)
        assertTrue(tour.save)
        assertFalse(RouteRules.menu(hasRoute = false, pointCount = 3, savedCount = 1, navigating = false, recording = false).save)
    }

    @Test fun clearRules() {
        assertFalse(RouteRules.canClear(0))
        assertTrue(RouteRules.canClear(1))
        // also during a tour (owner) – it ends the route guidance like deleting all points (PlanGuidanceTest)
        assertTrue(RouteRules.canClear(3))
    }

    @Test fun aPlannedRouteDuringATourIsFollowedAtOnce() {
        // owner 2026-11-06 22:05: a planned route tapped during a tour is followed at once – no question (was "Plan laden?
        // Du bist gerade unterwegs." with three answers), also over a saved plan
        assertEquals(OpenAsk.FOLLOW_PLAN_DURING_TOUR, RouteRules.openAsk(TourKind.PLANNED, 3, navigating = true, listOf(a, b), listOf(a, b)))
        assertEquals(OpenAsk.FOLLOW_PLAN_DURING_TOUR, RouteRules.openAsk(TourKind.PLANNED, 2, navigating = true, listOf(a, b), null))
        assertEquals(OpenAsk.FOLLOW_PLAN_DURING_TOUR, RouteRules.openAsk(TourKind.PLANNED, 2, navigating = true, emptyList(), null))
        // a track during a tour is followed at once too (no "Dieser Tour folgen?" any more); without a tour it opens beside the plan;
        // a track without a line has nothing to follow
        assertEquals(OpenAsk.FOLLOW_DURING_TOUR, RouteRules.openAsk(TourKind.RECORDED, 0, navigating = true, listOf(a, b), null))
        assertEquals(OpenAsk.FOLLOW_DURING_TOUR, RouteRules.openAsk(TourKind.IMPORTED, 4, navigating = true, listOf(a, b), null))
        assertEquals(OpenAsk.NONE, RouteRules.openAsk(TourKind.IMPORTED, 4, navigating = false, listOf(a, b), null))
        assertEquals(OpenAsk.NONE, RouteRules.openAsk(TourKind.RECORDED, 0, navigating = true, listOf(a, b), null, hasLine = false))
        // a planned route without via points is only shown as a track
        assertEquals(OpenAsk.NONE, RouteRules.openAsk(TourKind.PLANNED, 1, navigating = true, listOf(a, b), null))
    }

    @Test fun withoutATourOnlyAnUnsavedPlanAsks() {
        assertEquals(OpenAsk.REPLACE_PLAN, RouteRules.openAsk(TourKind.PLANNED, 3, navigating = false, listOf(a, b), null))
        assertEquals(OpenAsk.NONE, RouteRules.openAsk(TourKind.PLANNED, 3, navigating = false, listOf(a, b), listOf(a, b)))
        assertEquals(OpenAsk.NONE, RouteRules.openAsk(TourKind.PLANNED, 3, navigating = false, emptyList(), null))
        assertEquals(OpenAsk.NONE, RouteRules.openAsk(TourKind.IMPORTED, 3, navigating = false, listOf(a, b), null))
    }

    @Test fun unsavedPlan() {
        assertFalse(RouteRules.isUnsaved(emptyList(), null))
        assertFalse(RouteRules.isUnsaved(listOf(a), null)) // one point is no route yet
        assertTrue(RouteRules.isUnsaved(listOf(a, b), null)) // never saved
        assertFalse(RouteRules.isUnsaved(listOf(a, b), listOf(a, b))) // as saved / loaded
        assertTrue(RouteRules.isUnsaved(listOf(a, b, c), listOf(a, b))) // point added
        assertTrue(RouteRules.isUnsaved(listOf(b, a), listOf(a, b))) // reversed
        // Elevation does not make a difference (stored points have none).
        assertFalse(RouteRules.isUnsaved(listOf(a.copy(ele = 500.0), b), listOf(a, b)))
    }

    @Test fun askBeforeLoadingOnlyWhenPlanWouldBeLost() {
        assertTrue(RouteRules.askBeforeLoading(TourKind.PLANNED, 2, listOf(a, b), null))
        assertFalse(RouteRules.askBeforeLoading(TourKind.PLANNED, 2, listOf(a, b), listOf(a, b)))
        assertFalse(RouteRules.askBeforeLoading(TourKind.PLANNED, 2, listOf(a), null))
        // Tracks are shown next to the plan, which stays: no question.
        assertFalse(RouteRules.askBeforeLoading(TourKind.RECORDED, 0, listOf(a, b), null))
        assertFalse(RouteRules.askBeforeLoading(TourKind.IMPORTED, 3, listOf(a, b), null))
    }

    @Test fun saveModeOverwriteOnlyForAnExistingSavedRoute() {
        assertEquals(SaveMode.NEW_ROUTE, RouteRules.saveMode(-1, null, listOf(1L, 2L))) // never saved
        assertEquals(SaveMode.OVERWRITE, RouteRules.saveMode(2, "Hirzer", listOf(1L, 2L))) // loaded / saved as #2
        assertEquals(SaveMode.NEW_ROUTE, RouteRules.saveMode(3, "Gone", listOf(1L, 2L))) // deleted meanwhile
        assertEquals(SaveMode.NEW_ROUTE, RouteRules.saveMode(2, null, listOf(2L))) // no name known
    }

    /** A day tour that became a multi-day tour, or the other way round (Chriss 2026-12-06 20:20): Save makes a new route. */
    @Test fun saveModeIsANewRouteWhenTheKindChanged() {
        assertTrue("day tour → multi-day", RouteRules.kindChanged(savedIsTrip = false, nowIsTrip = true))
        assertTrue("multi-day → day tour", RouteRules.kindChanged(savedIsTrip = true, nowIsTrip = false))
        assertFalse(RouteRules.kindChanged(savedIsTrip = true, nowIsTrip = true))
        assertFalse(RouteRules.kindChanged(savedIsTrip = false, nowIsTrip = false))
        assertEquals(SaveMode.NEW_ROUTE, RouteRules.saveMode(2, "Hirzer", listOf(2L), kindChanged = true))
        assertEquals(SaveMode.OVERWRITE, RouteRules.saveMode(2, "Hirzer", listOf(2L), kindChanged = false))
    }

    @Test fun newRouteNameIsTheProposalElseTheDateName() {
        val dated = "Route 31 Oct, 10:12"
        assertEquals("Vellau → Leiteralm", RouteRules.newRouteName("Vellau → Leiteralm", dated, emptyList()))
        assertEquals(dated, RouteRules.newRouteName(null, dated, emptyList())) // nothing fits / place index too slow
        assertEquals(dated, RouteRules.newRouteName("   ", dated, emptyList()))
        assertEquals("Vellau → Leiteralm", RouteRules.newRouteName("  Vellau → Leiteralm ", dated, listOf("Hirzer")))
    }

    @Test fun newRouteNameNeverRepeatsASavedRoutesName() {
        val dated = "Route 31 Oct, 10:12"
        assertEquals("Vellau → Leiteralm (2)", RouteRules.newRouteName("Vellau → Leiteralm", dated, listOf("Vellau → Leiteralm")))
        assertEquals("Vellau → Leiteralm (3)",
            RouteRules.newRouteName("Vellau → Leiteralm", dated, listOf("Vellau → Leiteralm", "Vellau → Leiteralm (2)")))
        assertEquals("$dated (2)", RouteRules.newRouteName(null, dated, listOf(dated)))
    }

    @Test fun copyNameIsTheNextNumber() {
        assertEquals("Hirzer (2)", com.onpath.app.routing.PlanNames.copyName("Hirzer", listOf("Hirzer")))
        assertEquals("Hirzer (3)", com.onpath.app.routing.PlanNames.copyName("Hirzer (2)", listOf("Hirzer", "Hirzer (2)")))
        assertEquals("the original renamed away: still a copy name", "Hirzer (2)", com.onpath.app.routing.PlanNames.copyName("Hirzer", emptyList()))
    }

    @Test fun cleanName() {
        assertEquals("Hirzer", RouteRules.cleanName("  Hirzer ", "Old"))
        assertEquals("Old", RouteRules.cleanName("   ", "Old"))
    }
}
