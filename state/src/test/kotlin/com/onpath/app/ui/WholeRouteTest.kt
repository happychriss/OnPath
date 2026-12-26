package com.onpath.app.ui

import com.onpath.app.testkit.sourceFile
import com.onpath.app.domain.AppMode
import com.onpath.app.routing.GeoPoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** "Show whole route" map button (owner 2026-10-31): when it shows, what it fits, the room it leaves free. */
class WholeRouteTest {
    private val plan = AppMode.PLAN
    private val nav = AppMode.NAVIGATE

    @Test fun planShowsTheShownTrackElseThePlanElseTheFollowedLine() {
        assertEquals(WholeRoute.Source.PLANNED, WholeRoute.source(plan, planned = true, shown = false, followed = false))
        // a shown track hides the plan line: the track is what is on the map
        assertEquals(WholeRoute.Source.SHOWN, WholeRoute.source(plan, planned = true, shown = true, followed = false))
        assertEquals(WholeRoute.Source.SHOWN, WholeRoute.source(plan, planned = false, shown = true, followed = true))
        // a tour runs and the plan was cleared: its followed line is still drawn
        assertEquals(WholeRoute.Source.FOLLOWED, WholeRoute.source(plan, planned = false, shown = false, followed = true))
        // no line at all: the plan's points alone, never before a line
        assertEquals(WholeRoute.Source.PLANNED, WholeRoute.source(plan, planned = false, shown = false, followed = false, points = true))
        assertEquals(WholeRoute.Source.FOLLOWED, WholeRoute.source(plan, planned = false, shown = false, followed = true, points = true))
        assertNull(WholeRoute.source(plan, planned = false, shown = false, followed = false))
    }

    /** The first route is fitted only when nothing moved on meanwhile – each of the four reasons alone stops it. */
    @Test fun theFirstRouteIsFittedOnlyWhenNothingMovedOn() {
        assertTrue(WholeRoute.fitsFirstRoute(touchedSince = false, mode = AppMode.PLAN, shown = false, sameLine = true))
        assertFalse("the user took the map", WholeRoute.fitsFirstRoute(true, AppMode.PLAN, false, true))
        assertFalse("Plan was left", WholeRoute.fitsFirstRoute(false, AppMode.NAVIGATE, false, true))
        assertFalse("a track is shown instead", WholeRoute.fitsFirstRoute(false, AppMode.PLAN, true, true))
        assertFalse("the route changed again", WholeRoute.fitsFirstRoute(false, AppMode.PLAN, false, false))
    }

    @Test fun navigateShowsOnlyTheFollowedLine() {
        assertEquals(WholeRoute.Source.FOLLOWED, WholeRoute.source(nav, planned = true, shown = false, followed = true))
        // free recording: no line, no button (a plan in the background is not on the map in Navigate)
        assertNull(WholeRoute.source(nav, planned = true, shown = false, followed = false))
        assertNull(WholeRoute.source(nav, planned = false, shown = false, followed = false))
    }

    @Test fun buttonShowsOnlyWithALineAndNotInThePointsStep() {
        assertTrue(WholeRoute.shows(plan, pointsOpen = false, planned = true, shown = false, followed = false))
        assertFalse(WholeRoute.shows(plan, pointsOpen = true, planned = true, shown = false, followed = false))
        assertFalse(WholeRoute.shows(plan, pointsOpen = false, planned = false, shown = false, followed = false))
        assertTrue(WholeRoute.shows(nav, pointsOpen = false, planned = false, shown = false, followed = true))
        assertFalse(WholeRoute.shows(nav, pointsOpen = false, planned = true, shown = false, followed = false))
    }

    @Test fun boundsAreTheLinesThePointsAndThePosition() {
        val line = listOf(GeoPoint(46.60, 11.10), GeoPoint(46.62, 11.12))
        val leadIn = listOf(GeoPoint(46.50, 11.00), GeoPoint(46.60, 11.10))
        // a point the route does not reach lies off the line: it counts too
        val offLine = GeoPoint(46.70, 11.30)
        val here = GeoPoint(46.40, 10.90)
        assertEquals(line + offLine, WholeRoute.bounds(listOf(line), listOf(offLine), null))
        val b = WholeRoute.bounds(listOf(leadIn, line), emptyList(), here)
        assertEquals(leadIn + line + here, b)
        assertEquals(46.40, b.minOf { it.lat }, 1e-9)
        assertEquals(46.62, b.maxOf { it.lat }, 1e-9)
    }

    @Test fun paddingKeepsClearOfTopAndBottomElements() {
        val d = 2.5f
        val status = 60
        // Plan: below the status bar (no top band since the Daumen-Karte) or the strip / box under it, above the sheet
        // map button column not measured yet: a MAP_FAB column (56 dp, owner 2026-11-03) beside, no room above it
        val p = FitPaddingRule.of(plan, d, status, planTopDp = 0, sheetPx = 800, navTopDp = 0, navBottomDp = 0)
        assertEquals(FitPadding(60, status + 40, (MAP_FAB_DP * d).toInt() + 80, 800 + 120), p)
        val withBox = FitPaddingRule.of(plan, d, status, planTopDp = 180, sheetPx = 800, navTopDp = 0, navBottomDp = 0)
        assertEquals(status + ((180 + 16) * d).toInt(), withBox.top)
        // Navigate: below the turn / status column (or the box under it), above the slider, clear of the big buttons
        val n = FitPaddingRule.of(nav, d, status, planTopDp = 0, sheetPx = 800, navTopDp = 200, navBottomDp = 90)
        assertEquals(FitPadding(120, status + 530, 200, 285), n)
    }

    /**
     * Field A-019 add-on (01b): with the sheet pulled up the destination lay under the map buttons; with the small sheet
     * the fit left a wide margin. Plan's room: the sheet's current height, beside the measured button column or above it.
     */
    @Test fun planRoomIsBesideOrAboveTheMapButtons() {
        val d = 2.25f
        val status = 54
        val fabW = (48 * d).toInt()
        val fabH = (5 * 48 * d).toInt()
        val px = { dp: Int -> (dp * d).toInt() }
        for (sheet in listOf(310, 2000)) { // the small sheet (one row) and the sheet pulled up: always its height now
            val p = FitPaddingRule.of(plan, d, status, planTopDp = 0, sheetPx = sheet, navTopDp = 0, navBottomDp = 0,
                fabWidthPx = fabW, fabHeightPx = fabH)
            // beside: the right edge clears the column (16 dp margin) by a marker's radius
            assertEquals(fabW + px(16) + px(FitPaddingRule.AIR_DP), p.right)
            assertTrue(p.right >= fabW + px(16) + px(15))
            assertEquals(sheet + px(FitPaddingRule.FOOTER_DP), p.bottom)
            // above: the whole width, the bottom edge over the column's top (12 dp above the sheet) by a marker's radius
            val a = p.above!!
            assertEquals(px(FitPaddingRule.PLAN_SIDE_DP), a.right)
            assertEquals(p.left, a.left)
            assertEquals(p.top, a.top)
            assertEquals(sheet + px(12) + fabH + px(FitPaddingRule.AIR_DP), a.bottom)
            assertTrue(a.above == null)
        }
        // no excessive margin: the sides are a marker's radius + 8 dp, not the old 48 dp
        val p = FitPaddingRule.of(plan, d, status, planTopDp = 0, sheetPx = 310, navTopDp = 0, navBottomDp = 0, fabWidthPx = fabW, fabHeightPx = fabH)
        assertEquals(px(24), p.left)
        assertTrue(p.above!!.right < px(FitPaddingRule.SIDE_DP))
        // Navigate keeps its one room
        assertNull(FitPaddingRule.of(nav, d, status, 0, 310, 200, 90, fabW, fabH).above)
    }

    /** The room that shows the route bigger wins; a tie or an unknown zoom keeps the room beside the buttons. */
    /**
     * Owner's Pixel 2026-11-07 ("Meran → Mutkopf"): after "Show whole route" / a tap on the reach line ② lay under the
     * activity button in the top left. Every room the fit may take keeps its top-left corner – where a route point can
     * land – clear of the button by a marker's radius: beside it (left edge right of it) or below it (top under it).
     */
    @Test fun noRoomPutsAPointUnderTheActivityButton() {
        val d = 2.625f
        val status = 63
        val px = { dp: Int -> (dp * d).toInt() }
        val fabW = px(56)
        // the button as MapScreen places it: 12 dp from the left, under the search pill; 48 dp circle + the T badge
        val btnLeft = px(12)
        val btnTop = status + px(88)
        val btnRight = btnLeft + px(48)
        val btnBottom = btnTop + px(48 + 3 + 26)
        for (fabH in listOf(0, px(5 * 48))) {
            val p = FitPaddingRule.of(plan, d, status, planTopDp = 0, sheetPx = 900, navTopDp = 0, navBottomDp = 0,
                fabWidthPx = fabW, fabHeightPx = fabH, activityRightPx = btnRight, activityBottomPx = btnBottom)
            val rooms = generateSequence(p) { it.above }.toList()
            assertTrue("a room beside and one below the button", rooms.size >= 2)
            for (r in rooms) {
                // the point at the room's top-left corner, drawn with a marker's radius, stays off the button
                val x = r.left; val y = r.top; val air = px(FitPaddingRule.AIR_DP)
                val overlaps = x - air < btnRight && x + air > btnLeft && y - air < btnBottom && y + air > btnTop
                assertTrue("room $r: its top-left point lies under the activity button", !overlaps)
                // and the room is still below the search pill, above the sheet, beside the right-hand buttons
                assertTrue(r.top >= p.top)
                assertTrue(r.bottom >= 900)
            }
            // beside: the full height under the search pill; below: the full width from the left edge
            assertTrue(rooms.any { it.top == p.top && it.left >= btnRight + px(FitPaddingRule.AIR_DP) })
            assertTrue(rooms.any { it.left == px(FitPaddingRule.PLAN_SIDE_DP) && it.top >= btnBottom + px(FitPaddingRule.AIR_DP) })
        }
        // the button not shown / not measured (Navigate has none): the rooms as before
        assertEquals(FitPaddingRule.of(plan, d, status, 0, 900, 0, 0, fabW, 0),
            FitPaddingRule.of(plan, d, status, 0, 900, 0, 0, fabW, 0, activityRightPx = 0, activityBottomPx = 0))
        assertNull(FitPaddingRule.of(nav, d, status, 0, 310, 200, 90, fabW, 0, btnRight, btnBottom).above)
    }

    /** More than one other room: the one that shows the route biggest; a tie keeps the earlier one. */
    @Test fun pickWalksEveryRoom() {
        val c = FitPadding(5, 5, 5, 5)
        val b = FitPadding(4, 4, 4, 4, c)
        val a = FitPadding(3, 3, 3, 3, b)
        assertEquals(c, FitPaddingRule.pick(a) { when (it) { c -> 14.0; b.copy(above = null) -> 13.5; else -> 13.0 } })
        assertEquals(b.copy(above = null), FitPaddingRule.pick(a) { when (it) { c -> 13.5; b.copy(above = null) -> 13.5; else -> 13.0 } })
        assertEquals(a, FitPaddingRule.pick(a) { when (it) { c -> null; b.copy(above = null) -> 12.0; else -> 13.0 } })
    }

    @Test fun pickTakesTheRoomWithTheBiggerRoute() {
        val above = FitPadding(10, 20, 10, 900)
        val pad = FitPadding(10, 20, 200, 400, above)
        // a wide route (01: east–west): above the buttons, over the whole width, is bigger
        assertEquals(above, FitPaddingRule.pick(pad) { if (it == above) 13.6 else 13.3 })
        // a tall route: beside the buttons (down to the sheet) is bigger
        assertEquals(pad, FitPaddingRule.pick(pad) { if (it == above) 12.8 else 13.1 })
        assertEquals(pad, FitPaddingRule.pick(pad) { 13.0 })
        assertEquals(pad, FitPaddingRule.pick(pad) { if (it == above) null else 13.0 })
        val single = FitPadding(1, 2, 3, 4)
        assertEquals(single, FitPaddingRule.pick(single) { error("not asked") })
        // the map asks the camera for both rooms
        val ctl = sourceFile("map/MapController.kt").readText()
        val fit = ctl.substringAfter("fun fitTo(").substringBefore("\n    }\n")
        assertTrue(fit.contains("FitPaddingRule.pick(room)"))
        val screen = sourceFile("ui/MapScreen.kt").readText()
        // since onpath.private#43 (2026-11-06) the column stands at a fixed place above the middle, not on the sheet: the
        // fit keeps beside it; the "above the column, full width" room no longer exists in the app (pick() still serves it)
        assertTrue(screen.contains("fabWidthPx = planFab[0],") && screen.contains("fabHeightPx = 0,"))
        // no activity button on the map since the Daumen-Karte (owner 2026-11-26): it is a chip in the plan card
        assertTrue(!screen.contains("ActivityMapButton("))
        assertTrue(screen.contains("sheetPx = panelHeightPx"))
    }

    /** Field A-019: the first destination / a plan link left the route half off the map. */
    @Test fun firstRouteIsFitted() {
        assertTrue(WholeRoute.firstRoute(1, 2)) // first destination held
        assertTrue(WholeRoute.firstRoute(0, 2)) // "Go here", a route opened into an empty plan
        assertTrue(WholeRoute.firstRoute(0, 5))
        assertTrue(!WholeRoute.firstRoute(2, 3)) // later edits never move the map
        assertTrue(!WholeRoute.firstRoute(3, 2))
        assertTrue(!WholeRoute.firstRoute(0, 1))
        // the same fit as "Show whole route", following stopped first; a touch meanwhile keeps the user's view:
        // MapViewFlowTest.theFirstRouteIsFittedOnceTheSheetHasSettledWithFollowingStoppedFirst / aHandOnTheMapMeanwhileKeepsTheUsersView
        assertTrue(sourceFile("ui/plan/PlanRecalcState.kt").readText().contains("private fun fitFirstRoute(line: List<GeoPoint>, pts: List<GeoPoint>, extraMs: Long = 0L) = ports.fitFirstRoute(line, pts, extraMs)")) // the view model's forwarder went in piece 21: the state's own line asks the port …
        assertTrue(sourceFile("ui/plan/PlanRecalcSlice.kt").readText().contains("override fun fitFirstRoute(line: List<GeoPoint>, pts: List<GeoPoint>, extraMs: Long) = map.fitFirstRoute(line, pts, extraMs)")) // … and the slice's adapter is the fit
        // the first route asks the fit in change(): PlanEditFlowTest.theFirstTwoPointsAreStoredAtOnceAndTheFirstRouteAsksTheFit
        // (fitNext false after one point, true after the second; aLaterEditNeverAsksTheFitAgain)
        // once per order: RouteRunTest.theFirstRouteIsFittedOnce
        assertTrue(sourceFile("ui/plan/PlanRecalcState.kt").readText().contains("if (take.fit) fitFirstRoute(it.points, pts, if (take.rises) SheetRise.FIT_WAIT_MS else 0L)")) // recalc moved to PlanRecalcSlice (piece 9b)
        // a plan link: following stops, the start camera keeps away, the route is fitted once computed
        // (moved to RoutesGoSlice, piece 14, then to the web-ready RoutesOpenState – the host is its ports there; the ORDER is
        // also a flow: RoutesFlowTest.aPlanFromALinkBecomesTheNewUnsavedPlanInTheOrderTheMapNeeds)
        val go = sourceFile("ui/routes/RoutesOpenState.kt").readText()
        assertTrue("anchor found", go.contains("fun openSharedPlan("))
        val link = go.substringAfter("fun openSharedPlan(").substringBefore("\n    }\n")
        assertTrue(link.contains("ports.holdCameraForSharedPlace()"))
        assertTrue(link.indexOf("ports.followMe = false") in 0 until link.indexOf("camera.fit(load.points)"))
        assertTrue(link.contains("ports.routeEvent(RouteRun.Event.FitNext)"))
    }

    /** Field A-019 add-on (09d): after "Add as new destination" from the candidate's menu the map stayed on the place. */
    @Test fun placeAddedFromTheCardOrTheCandidateIsFitted() {
        val a = GeoPoint(46.69, 11.10); val b = GeoPoint(46.70, 11.12); val c = GeoPoint(46.70, 11.14)
        assertTrue(WholeRoute.fitAfterPlace(listOf(a, b), listOf(a, b, c))) // new destination
        assertTrue(WholeRoute.fitAfterPlace(listOf(a, b), listOf(a, c, b))) // stop 2
        assertTrue(WholeRoute.fitAfterPlace(listOf(a), listOf(a, c))) // set as destination
        assertTrue(WholeRoute.fitAfterPlace(listOf(a, c, b), listOf(a, b, c))) // a planned place made the destination
        assertFalse(WholeRoute.fitAfterPlace(listOf(a, b), listOf(a, b))) // nothing changed (e.g. already a stop)
        assertFalse(WholeRoute.fitAfterPlace(emptyList(), listOf(c))) // a start alone: no route to fit
        val vm = sourceFile("ui/AppViewModel.kt").readText()
        // the place card's actions (SMART, START, DESTINATION) all ask the fit, the candidate's hold menu does and a POI of the map
        // held there does not move the map, and the candidate is asked before the menus close: PlaceAddFlowTest.aPlaceFromTheCard…,
        // thePlaceCardsRoles…, aFoundPlacePinGoesIntoThePlan… (the adds moved to PlaceAddSlice, rebuild phase 2 piece 11)
        // the same fit as the first route: following stopped, the user's touch wins
        // once per order: RouteRunTest.theFirstRouteIsFittedOnce
        assertTrue(sourceFile("ui/plan/PlanRecalcState.kt").readText().contains("if (take.fit) fitFirstRoute(it.points, pts, if (take.rises) SheetRise.FIT_WAIT_MS else 0L)")) // recalc moved to PlanRecalcSlice (piece 9b)
    }

    /** The view model's adapters of [MapViewSlice] (no unit test drives them): what the camera port turns into, the clocks, the position. */
    @Test fun theViewModelHandsTheSliceItsCameraItsClocksAndThePosition() {
        val vm = sourceFile("ui/AppViewModel.kt").readText()
        val cam = sourceFile("ui/AppCamera.kt").readText()
        assertTrue("AppCamera not found", cam.isNotEmpty())
        assertTrue(cam.contains("override fun fit(points: List<GeoPoint>) { vm.events += UiEvent.Fit(points) }"))
        assertTrue(cam.contains("override fun centerOn(point: GeoPoint, zoom: Double) { vm.events += UiEvent.CenterOn(point, zoom) }"))
        assertTrue(cam.contains("override fun panTo(point: GeoPoint) { vm.events += UiEvent.PanTo(point) }"))
        val make = vm.substringAfter("val map: com.onpath.app.ui.MapViewSlice = com.onpath.app.ui.MapViewSlice(", "").substringBefore("\n    /**")
        assertTrue("the MapViewSlice construction not found", make.isNotEmpty())
        assertTrue(make.contains("notices, mapCamera,"))
        assertTrue(make.contains("{ tracker.location.value?.let { GeoPoint(it.latitude, it.longitude) } }, mapHost, viewModelScope,"))
        assertTrue(make.contains("uptimeMs = { android.os.SystemClock.uptimeMillis() }, elapsedMs = { android.os.SystemClock.elapsedRealtime() }"))
    }

    /** Pixel 7, 2026-12-26: the map centres a found place again while its menu is open – it keeps the place the menu moved it to. */
    @Test fun theMiddleOfARoomMovesByTheMenusMove() {
        fun middle(r: FitPadding, h: Int) = (r.top + h - r.bottom) / 2
        val room = FitPadding(63, 276, 180, 512)
        for (px in listOf(267, 0, -163)) assertEquals("$px", middle(room, 2400) + px, middle(room.middleMovedDown(px), 2400))
    }
}
