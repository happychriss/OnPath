package com.onpath.app.e2e

import androidx.compose.ui.semantics.getOrNull
import com.onpath.strings.common_delete
import com.onpath.strings.Res
import com.onpath.strings.Txt
import com.onpath.strings.common_cancel
import com.onpath.strings.wait_title_route
import com.onpath.strings.routes_overview_follow
import com.onpath.strings.routes_act_chip_desc
import com.onpath.strings.routes_act_all
import com.onpath.strings.routes_overview_plan
import com.onpath.strings.routes_options_desc
import com.onpath.strings.plan_bar_go
import com.onpath.strings.common_ok
import com.onpath.strings.common_resume
import com.onpath.strings.nav_action_pause
import com.onpath.strings.nav_end_tour
import com.onpath.strings.nav_change_plan
import com.onpath.strings.nav_end_tour_title
import com.onpath.strings.nav_arrived_title
import com.onpath.strings.nav_keep_recording
import com.onpath.strings.plan_hint_first_point_question
import com.onpath.strings.nav_hold_hint
import com.onpath.strings.nav_status_paused
import com.onpath.strings.nav_battery_save_off
import com.onpath.strings.nav_battery_saving
import com.onpath.strings.nav_mid_join
import com.onpath.strings.nav_settings_cd
import com.onpath.strings.settings_group_along_route
import com.onpath.strings.nav_off_route
import com.onpath.strings.plan_go_here
import com.onpath.strings.plan_locate_far_cd
import com.onpath.strings.plan_new_during_tour
import com.onpath.strings.plan_undo
import com.onpath.strings.search_card_set_start
import com.onpath.strings.nav_profile_hide
import com.onpath.strings.nav_profile_show
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.uiautomator.By
import androidx.test.uiautomator.Until
import androidx.test.platform.app.InstrumentationRegistry
import com.onpath.app.domain.tour.UnlockWindow
import com.onpath.app.data.TourDb
import com.onpath.app.data.TourKind
import com.onpath.app.gpx.GpxWaypoint
import com.onpath.app.gpx.TrackPoint
import com.onpath.app.routing.Activity
import com.onpath.app.routing.GeoPoint
import com.onpath.app.domain.AppMode
import com.onpath.app.domain.RoutesTab
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.concurrent.thread

/**
 * CORE FEATURE C1 under field conditions (the plain emulator test alone is not enough): a moving GPS position in Meran, the map following it in Plan, "Go here" from my location, real
 * routing data when available (points snapped to ways), Navigate → back to Plan with the plan being followed.
 */
@RunWith(AndroidJUnit4::class)
class CoreFieldE2ETest : E2EBase() {
    private val started = System.currentTimeMillis()

    /** The log lines of this test only: the log lives as long as the process, an earlier test's lines are still in it. */
    private fun traced(): List<String> = com.onpath.app.debug.Problems.events().filter { it.time >= started }.map { it.message }

    @Volatile private var walking = true
    @Volatile private var lat = 46.6714
    @Volatile private var lon = 11.1700

    private fun sh(cmd: String) = device.executeShellCommand(cmd)

    @Before fun setUp() {
        sh("appops set com.android.shell android:mock_location allow")
        // Both providers the app listens to: on a real phone the network provider otherwise reports where the phone
        // really is, the map follows that and the plan's points end up off screen.
        for (p in PROVIDERS) {
            sh("cmd location providers add-test-provider $p")
            sh("cmd location providers set-test-provider-enabled $p true")
        }
        fix()
        // a walker: a fix every 0.5 s, ~1.4 m/s north-east
        thread(isDaemon = true) {
            while (walking) { lat += 0.0000045; lon += 0.0000065; fix(); pause(500, "walker thread: a fix every 0.5 s") }
        }
        launch()
        waitUntil("GPS fix in the app", 20_000) { var ok = false; scenario.onActivity { ok = vm(it).tracker.location.value != null }; ok }
    }

    @After fun stopGps() {
        walking = false
        try { scenario.onActivity { if (vm(it).recState.value != null) vm(it).tourEnd.stopRecording() } } catch (_: Exception) {} // expected: app already closed
        for (p in PROVIDERS) sh("cmd location providers remove-test-provider $p")
    }

    private fun fix() { for (p in PROVIDERS) sh("cmd location providers set-test-provider-location $p --location $lat,$lon --accuracy 4") }

    private companion object {
        val PROVIDERS = listOf("gps", "network")
        /** A hold this far from every point is a map hold, not a point's (a point catches 48 dp – MapGestures.MARKER_RADIUS_DP). */
        const val MIN_DP = 80f
    }

    private fun follow() { scenario.onActivity { vm(it).map.followMe = true }; pause(1_500, "the camera follows me") }

    /** "Go here" from my location, a stop added, then both deleted by holding them – while the map follows me. */
    @Test fun goHereFromMyLocationThenDeleteWhileFollowing() {
        follow()
        val (w, h) = mapSize()
        hold(w * 0.5f, h * 0.25f)
        clickText(Txt.s(Res.string.plan_go_here))
        waitUntil("route from my location", 20_000) { waypointCount() == 2 }
        // the route (and its snap) first, so the hold is measured once: a hold that falls into the snap of the first route
        // (seen 2026-11-19 on a slow emulator) is measured again on the snapped plan (PlaceAddFlowTest
        // .aMeasureForAPlanChangedMeanwhileIsMeasuredAgainOnThePlanNowShown) – it took a few seconds longer there
        routeSettled()
        val (sx, sy) = openSpotAwayFromPoints(w, h)
        hold(sx, sy)
        waitUntil("a stop added", 20_000) { waypointCount() == 3 }
        routeSettled() // route + snapping
        follow() // the map keeps following while the user edits (camera moves under the finger)
        holdOnWaypoint(1)
        clickText(Txt.s(Res.string.common_delete))
        waitUntil("stop deleted", 15_000) { waypointCount() == 2 }
        pause(1_500, "the camera follows after the delete")
        holdOnWaypoint(1) // the destination
        clickText(Txt.s(Res.string.common_delete))
        waitUntil("destination deleted", 15_000) { waypointCount() == 1 }
    }

    /**
     * A tour from the plan: Navigate shows its points (not editable), back to Plan (the plan is being followed) – its
     * points must still be editable.
     */
    @Test fun navigateThenBackToPlanStillDeletes() {
        startPlanWithTwoPoints()
        routeSettled()
        scenario.onActivity { vm(it).tourSession.startNavigation(force = true) }
        waitUntil("Navigate (recording started)", 20_000) { var m: AppMode? = null; scenario.onActivity { m = vm(it).tourSession.mode }; m == AppMode.NAVIGATE }
        pause(2_000, "Navigate's camera move")
        assertPositionDotOnTop("navigate")
        // Navigate shows the plan's numbered points while the tour follows the plan (owner 2026-11-01: "sonst weiß man
        // gar nicht, wo man einen Punkt gemacht hat") – not editable there (MapHost edits only when canEditMap)
        waitUntil("plan markers in Navigate (the tour follows the plan)", 10_000) { drawnMarkers() > 0 }
        var editable = true; scenario.onActivity { editable = vm(it).canEditMap }
        assertFalse("plan points not editable in Navigate", editable)
        scenario.onActivity { vm(it).tourSession.switchToPlan() }
        waitUntil("back in Plan", 10_000) { var m: AppMode? = null; scenario.onActivity { m = vm(it).tourSession.mode }; m == AppMode.PLAN }
        pause(2_000, "Plan's camera move")
        assertPositionDotOnTop("plan during a tour")
        waitUntil("plan markers back in Plan", 10_000) { drawnMarkers() > 0 }
        holdOnWaypoint(1)
        assertNotNull(device.wait(Until.findObject(By.text(Txt.s(Res.string.common_delete))), 3_000))
        clickText(Txt.s(Res.string.common_delete))
        waitUntil("point deleted during a tour", 15_000) { waypointCount() == 1 }
        var rec = false; scenario.onActivity { rec = vm(it).recState.value != null }
        assertTrue("recording goes on in Plan (core feature C4)", rec)
    }

    private fun mode(): AppMode? { var m: AppMode? = null; scenario.onActivity { m = vm(it).tourSession.mode }; return m }
    /** The app draws a followed line and the service navigates one. */
    private fun guided(): Boolean {
        var g = false
        scenario.onActivity { g = vm(it).tourFollow.followLine != null && vm(it).recState.value?.nav != null }
        return g
    }
    private fun recording(): Boolean { var r = false; scenario.onActivity { r = vm(it).recState.value != null }; return r }

    /**
     * The plan's route is computed – a state, not a fixed 3 s: the first real route on a cold GitHub emulator took 18 s
     * (run 42371488087), the tour then started before it ("nothing followed") and never followed it. Never fails: a plan
     * that gets no route goes on after [maxMs], as the fixed sleep did.
     */
    private fun routeSettled(maxMs: Long = 30_000) {
        pause(300, "the edit's routing starts")
        val end = System.currentTimeMillis() + maxMs
        while (System.currentTimeMillis() < end) {
            var done = false
            scenario.onActivity {
                val v = vm(it)
                val r = v.route
                done = !v.planRun.routing && (v.plan.points.size < 2 || (r != null && r.legs.size >= v.plan.points.size - 1))
            }
            if (done) break
            pause(100, "poll interval of routeSettled")
        }
        pause(700, "snapping + camera, as before")
    }

    /**
     * A spot on the open upper map at least [MIN_DP] from every plan point, so a hold there adds a stop instead of
     * opening a point's menu. The fixed spot (0.30 w, 0.30 h) broke when brouter.de's routing data of 2026-11-24 snapped
     * „Hierhin“ elsewhere – the point then lay 16–21 dp from it (runs 45508818926, 45512283913; same commit green before).
     */
    private fun openSpotAwayFromPoints(w: Float, h: Float): Pair<Float, Float> {
        val minPx = MIN_DP * androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().targetContext.resources.displayMetrics.density
        val points = (0 until waypointCount()).map { waypointOnScreen(it) }
        val spots = listOf(0.30f to 0.30f, 0.70f to 0.30f, 0.30f to 0.40f, 0.70f to 0.40f, 0.50f to 0.40f, 0.20f to 0.35f, 0.80f to 0.35f)
            .map { (fx, fy) -> w * fx to h * fy }
        return spots.firstOrNull { (x, y) -> points.all { (px, py) -> kotlin.math.hypot(x - px, y - py) >= minPx } }
            ?: throw AssertionError("no open spot ${MIN_DP.toInt()} dp away from the points $points – ${state()}")
    }

    /**
     * Owner rule: what Plan shows = what Navigate follows (never an old route followed unseen). Navigate → Plan → delete
     * all points (✕ in the list) →
     * Navigate: no route line, no guidance, the recording goes on. Undo → the points and the guidance are back.
     */
    @Test fun deletingAllPointsDuringATourEndsTheGuidanceUndoBringsItBack() {
        startPlanWithTwoPoints()
        routeSettled()
        scenario.onActivity { vm(it).tourSession.startNavigation(force = true) }
        waitUntil("Navigate (recording started)", 20_000) { mode() == AppMode.NAVIGATE }
        waitUntil("the route is followed", 20_000) { guided() }
        scenario.onActivity { vm(it).tourSession.switchToPlan() }
        waitUntil("back in Plan", 10_000) { mode() == AppMode.PLAN }
        scenario.onActivity { vm(it).planEdit.deletePointFromList(1) }
        waitUntil("one point left", 10_000) { waypointCount() == 1 }
        pause(1_500, "the camera follows after the delete")
        scenario.onActivity { vm(it).planEdit.deletePointFromList(0) }
        waitUntil("plan empty", 10_000) { waypointCount() == 0 }
        scenario.onActivity { vm(it).tourSession.continueNavigation() }
        waitUntil("Navigate again", 10_000) { mode() == AppMode.NAVIGATE }
        waitUntil("no route followed any more", 15_000) { !guided() }
        assertTrue("the recording goes on", recording())
        scenario.onActivity { vm(it).tourSession.switchToPlan() }
        waitUntil("back in Plan", 10_000) { mode() == AppMode.PLAN }
        scenario.onActivity { vm(it).planEdit.undoStep() }
        waitUntil("Undo: one point back", 10_000) { waypointCount() == 1 }
        scenario.onActivity { vm(it).planEdit.undoStep() }
        waitUntil("Undo: two points back", 10_000) { waypointCount() == 2 }
        waitUntil("the route is followed again", 30_000) { guided() }
        assertTrue(recording())
        // every step is in the event trace (Undo / Clear / tour start must not have to be guessed)
        val trace = traced()
        for (step in listOf("Tour start", "All points deleted during the tour", "Undo: plan 0 → 1 points",
                "Undo: plan 1 → 2 points", "Plan points back during the tour")) {
            assertTrue("\"$step\" traced: ${trace.take(30)}", trace.any { it.startsWith(step) })
        }
    }

    /**
     * Owner 2026-11-06 22:05 (core feature C4; was the question "Plan laden? Du bist gerade unterwegs."): My routes → a tap
     * on a planned route during a tour follows it at once – no question, Navigate, the same tour records on, its activity
     * stays; Navigate says "Neuer Plan – deine Aufnahme läuft weiter" and its "Rückgängig" brings the plan from before back,
     * which the tour follows again.
     */
    @Test fun aSavedRouteTappedDuringATourIsFollowedAtOnceAndUndoBringsThePlanBack() {
        startPlanWithTwoPoints()
        routeSettled()
        scenario.onActivity { vm(it).tourSession.startNavigation(force = true) }
        waitUntil("Navigate (recording started)", 20_000) { mode() == AppMode.NAVIGATE }
        waitUntil("the route is followed", 20_000) { guided() }
        var tourId = -1L
        var before: List<GeoPoint> = emptyList()
        var activityBefore: Activity? = null
        scenario.onActivity {
            tourId = vm(it).recState.value!!.tourId; before = vm(it).plan.points.toList(); activityBefore = vm(it).planRoute.activity
        }
        // a saved route nearby, for another activity
        val db = TourDb.get(InstrumentationRegistry.getInstrumentation().targetContext)
        val pts = listOf(GpxWaypoint(lat + 0.002, lon - 0.001, "E2E start"), GpxWaypoint(lat + 0.004, lon + 0.002, "E2E goal"))
        val name = "E2E saved route"
        val savedId = db.insertTour(TourKind.PLANNED, name, Activity.BIKE_TOURING.name, 2, 350.0, 0.0, 0.0, 90.0,
            listOf(pts.map { TrackPoint(it.lat, it.lon) }), pts)
        try {
            scenario.onActivity { vm(it).tourSession.switchToPlan() }
            waitUntil("back in Plan", 10_000) { mode() == AppMode.PLAN }
            scenario.onActivity { vm(it).routes.tab = RoutesTab.PLANNED; vm(it).routesGo.openRoutes() }
            // the list is read on the IO threads (slow on GitHub's emulator); an older read must never hide the route
            // (RoutesState.show – E2E 2026-11-07: the list read at the tour start came back last)
            waitUntil("My routes lists \"$name\"", 20_000) {
                var listed = false; scenario.onActivity { listed = vm(it).routes.tours.any { t -> t.id == savedId } }; listed
            }
            // My routes opens on the planning activity (owner 2026-11-13) – during the tour the tour's; the route is for
            // another activity: "Alle" in the activity chip's menu shows it
            val act = activityBefore!!
            device.wait(Until.findObject(By.desc(Txt.s(Res.string.routes_act_chip_desc, act.chip))), 5_000)!!.click()
            clickText(Txt.s(Res.string.routes_act_all))
            clickText(name)
            // a row opens its overview first (owner 2026-11-07); during the tour its primary is "Folgen"
            clickText(Txt.s(Res.string.routes_overview_follow))
            waitUntil("Navigate at once, no question", 10_000) { mode() == AppMode.NAVIGATE }
            val loaded = pts.map { GeoPoint(it.lat, it.lon) }
            waitUntil("the saved route is the plan", 10_000) { var w: List<GeoPoint> = emptyList(); scenario.onActivity { w = vm(it).plan.points.toList() }; w == loaded }
            val line = Txt.s(Res.string.plan_new_during_tour)
            assertNotNull("\"$line\" on Navigate", device.wait(Until.findObject(By.text(line)), 5_000))
            scenario.onActivity {
                assertFalse("My routes closed", vm(it).routes.open)
                assertEquals("the activity stays", activityBefore, vm(it).planRoute.activity)
                assertEquals("the same tour records on", tourId, vm(it).recState.value?.tourId)
            }
            waitUntil("the loaded route is followed", 20_000) { guided() }
            clickText(Txt.s(Res.string.plan_undo))
            waitUntil("Rückgängig: the plan from before is back", 10_000) {
                var w: List<GeoPoint> = emptyList(); scenario.onActivity { w = vm(it).plan.points.toList() }; w == before
            }
            waitUntil("the line is gone", 5_000) { device.findObject(By.text(line)) == null }
            waitUntil("the plan from before is followed again", 20_000) { guided() }
            assertEquals("still Navigate", AppMode.NAVIGATE, mode())
            assertEquals("still recording, not ended", "active", db.getTour(tourId)?.state)
            val trace = traced()
            for (step in listOf("Plan \"$name\" tapped during the tour: followed at once", "Rückgängig on \"Neuer Plan\"")) {
                assertTrue("\"$step\" traced: ${trace.take(30)}", trace.any { it.startsWith(step) })
            }
        } finally {
            scenario.onActivity { vm(it).routes.open = false }
            db.deleteTour(savedId)
        }
    }

    /** The planned routes in My routes now (id set). */
    private fun plannedIds(): Set<Long> {
        var ids: Set<Long> = emptySet()
        scenario.onActivity { ids = vm(it).routes.tours.filter { t -> t.kind == TourKind.PLANNED }.map { t -> t.id }.toSet() }
        return ids
    }

    /** Starts a tour on a new (never saved) two-point plan; returns the planned route saved at "Los geht's". */
    private fun startOnANewPlan(): Long {
        startPlanWithTwoPoints()
        routeSettled()
        val before = plannedIds()
        scenario.onActivity { assertTrue("a new plan is not saved yet", vm(it).plan.unsaved) }
        scenario.onActivity { vm(it).tourSession.startNavigation(force = true) }
        waitUntil("Navigate (recording started)", 20_000) { mode() == AppMode.NAVIGATE }
        waitUntil("Los geht's saved the new plan in My routes → Planned", 15_000) { (plannedIds() - before).size == 1 }
        scenario.onActivity { assertFalse("the plan counts as saved now", vm(it).plan.unsaved) }
        return (plannedIds() - before).single()
    }

    /**
     * Owner 2026-11-06 (the tour and the plan are two things, like Komoot) + 2026-11-07 ("Tour beenden" → back to the
     * start as after "✕ Neu planen"): "Los geht's" saves a new plan; "Tour speichern" asks nothing about the plan, saves
     * the tour, and the map is empty with the guide – the plan still in My routes, one Undo brings it back.
     */
    @Test fun endTourSavesTheTourKeepsThePlanAndClearsTheMap() {
        val planId = startOnANewPlan()
        val before = waypointList()
        var tourId = -1L
        scenario.onActivity { tourId = vm(it).recState.value!!.tourId; vm(it).tourEnd.endTour() }
        waitUntil("the tour has ended", 20_000) { !recording() }
        waitUntil("back at the start: the map is empty", 10_000) { waypointCount() == 0 }
        scenario.onActivity { assertTrue("no Save dialog after the tour", vm(it).save.ask == null) }
        val db = TourDb.get(InstrumentationRegistry.getInstrumentation().targetContext)
        assertEquals("the tour is saved", "done", db.getTour(tourId)?.state)
        assertTrue("the plan is still in My routes", planId in plannedIds())
        assertEquals(AppMode.PLAN, mode())
        scenario.onActivity { vm(it).planEdit.undoStep() }
        waitUntil("Undo brings the plan back", 10_000) { waypointList() == before }
        db.deleteTour(planId)
    }

    /**
     * End and Los geht's within milliseconds (follow-up of v0.17.3, TourRun cfe0d6f2): the old tour's stop reaches the
     * service after the new start was already queued to it. A plain `stopSelf()` then stopped the service that had
     * just begun the new tour – its GPS was off until Continue. The service stops only when no newer start came.
     */
    @Test fun endAndANewStartWithinMillisecondsKeepTheNewTourRecording() {
        val planId = startOnANewPlan()
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        var oldId = -1L
        // both on the main thread in one go: the service gets STOP and then START before it handles either
        scenario.onActivity {
            oldId = vm(it).recState.value!!.tourId
            com.onpath.app.recording.RecordingService.send(ctx, com.onpath.app.recording.RecordingService.ACTION_STOP)
            com.onpath.app.recording.RecordingService.send(ctx, com.onpath.app.recording.RecordingService.ACTION_START) {
                putExtra(com.onpath.app.recording.RecordingService.EXTRA_ACTIVITY, Activity.HIKE.name)
                putExtra(com.onpath.app.recording.RecordingService.EXTRA_SAC, 2)
            }
        }
        waitUntil("the new tour records", 10_000) { com.onpath.app.recording.RecordingService.state.value?.tourId.let { it != null && it != oldId } }
        pause(3_000, "a stop meant for the old tour would have ended the service by now")
        val st = com.onpath.app.recording.RecordingService.state.value
        assertNotNull("the service still records the new tour (not stopped by the old tour's end)", st)
        assertTrue("a new tour, not the ended one", st!!.tourId != oldId)
        val db = TourDb.get(ctx)
        assertEquals("the old tour is saved", "done", db.getTour(oldId)?.state)
        // its GPS goes on: the walker's points still come in
        val d0 = st.distanceM
        waitUntil("the new tour gets points", 30_000) { (com.onpath.app.recording.RecordingService.state.value?.distanceM ?: 0.0) > d0 + 5 }
        db.deleteTour(planId)
    }

    /**
     * „Los geht's“ while maps load, the phone in the pocket at once (owner, captain): the service starts with the tap and
     * records; the tour begins behind the lock screen – where Android starts no recording – and its first point is from the tap. When the
     * maps are there is the session's part (TourSessionFlowTest). Given up instead: no tour is left.
     */
    @Test fun aStartThatWaitsForItsMapsRecordsFromTheTapAndBeginsBehindTheLockScreen() {
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        val db = TourDb.get(ctx)
        val client = com.onpath.app.recording.ServiceRecordingClient(ctx)
        fun waiting() = com.onpath.app.recording.RecordingService.waiting
        scenario.onActivity { client.waitForMaps(Activity.HIKE.name, 2) }
        waitUntil("the service records and waits", 10_000) { waiting() && db.findActiveRecording() != null }
        val dropped = db.findActiveRecording()!!.id
        assertNull("no tour for the app yet", client.state.value)
        scenario.onActivity { client.dropWait() }
        waitUntil("given up: the service waits no more", 10_000) { !waiting() }
        assertNull("… and nothing is left of it", db.getTour(dropped))

        val tap = System.currentTimeMillis()
        scenario.onActivity { client.waitForMaps(Activity.HIKE.name, 2) }
        waitUntil("the service records and waits again", 10_000) { waiting() }
        device.pressHome(); device.sleep()
        try {
            pause(30_000, "in the pocket, longer than Android still counts the app as just seen")
            assertTrue("it still waits", waiting() && client.state.value == null)
            InstrumentationRegistry.getInstrumentation().runOnMainSync { client.start(Activity.HIKE.name, 2) }
            waitUntil("the tour runs", 10_000) { client.state.value != null }
            val d0 = client.state.value!!.distanceM
            waitUntil("it goes on recording behind the lock screen", 40_000) { (client.state.value?.distanceM ?: 0.0) > d0 + 5 }
            val id = client.state.value!!.tourId
            val first = db.loadSegments(id).first().first().timeMs!!
            assertTrue("its first point is from the tap, not from the start (${first - tap} ms)", first - tap < 15_000)
            assertTrue("the clock runs since the tap", client.state.value!!.elapsedS >= 30)
            InstrumentationRegistry.getInstrumentation().runOnMainSync { client.stop() }
            waitUntil("the tour has ended", 20_000) { client.state.value == null }
            db.deleteTour(id)
        } finally { device.wakeUp() }
    }

    /**
     * Chriss 2026-12-03 22:30–22:37, option A („Geplant ändert sich nur beim Speichern“, replaces the owner's rule of 2026-11-07
     * that updated the route in place): a saved plan changed and started again with "Los geht's" leaves THAT route as it was
     * saved; the tour's copy (tour_plan) is the changed plan; a short recording (0 m here) is not kept, so its plan goes under Entwurf.
     */
    @Test fun losGehtsWithAChangedSavedPlanKeepsItAndTheTourHasTheChange() {
        val planId = startOnANewPlan()
        val old = waypointList()
        scenario.onActivity { vm(it).tourEnd.endTour() }
        waitUntil("the tour has ended", 20_000) { !recording() }
        waitUntil("back at the start (owner 2026-11-07)", 10_000) { waypointCount() == 0 }
        scenario.onActivity { vm(it).planEdit.undoStep() } // the saved plan back on the map, as it was
        waitUntil("Undo: the saved plan is back", 10_000) { waypointList() == old }
        scenario.onActivity { assertFalse("back as saved", vm(it).plan.unsaved) }
        // change the saved plan: one more point beyond the goal
        val goal = old.last()
        scenario.onActivity { vm(it).placeAdd.addPoint(GeoPoint(goal.lat + 0.004, goal.lon + 0.004)) }
        waitUntil("the plan has three points", 10_000) { waypointList().size == 3 }
        routeSettled()
        val changed = waypointList()
        scenario.onActivity { assertTrue("the changed saved plan counts as unsaved", vm(it).plan.unsaved) }
        val idsBefore = plannedIds()
        scenario.onActivity { vm(it).tourSession.startNavigation(force = true) }
        waitUntil("Navigate (recording started)", 20_000) { mode() == AppMode.NAVIGATE }
        val db = TourDb.get(InstrumentationRegistry.getInstrumentation().targetContext)
        fun key(points: List<GeoPoint>) = points.map { it.lat to it.lon }
        var tourId = -1L
        scenario.onActivity { tourId = vm(it).recState.value!!.tourId }
        waitUntil("the tour's copy is the changed plan", 15_000) { db.getTourPlan(tourId)?.waypoints?.map { it.lat to it.lon } == key(changed) }
        assertEquals("the saved route stays as it was saved", key(old), db.getTour(planId)!!.waypoints.map { it.lat to it.lon })
        assertEquals("no new saved route – no \"Name (2)\"", idsBefore, plannedIds())
        scenario.onActivity { vm(it).tourEnd.endTour() }
        waitUntil("the tour has ended", 20_000) { !recording() }
        waitUntil("back at the start", 10_000) { waypointCount() == 0 }
        // the emulator stands still: a 0 m tour is a short recording – it goes to the recycle bin, nothing was walked, so the
        // changed plan was dropped and IS an Entwurf („Entwurf hat nur, was du verworfen hast“); a tour kept in Gemacht holds
        // it instead (TourSessionFlowTest.losGehtsOnAChangedSavedRouteKeepsItTheCopyHasTheChangeAndTheEndMakesNoDraft)
        waitUntil("the short tour's changed plan is under Entwurf", 10_000) {
            var d = false
            scenario.onActivity { d = vm(it).routes.tours.any { t -> t.draft && t.waypoints.map { w -> w.lat to w.lon } == key(changed) } }
            d
        }
        assertEquals("the saved route is still as it was saved", key(old), db.getTour(planId)!!.waypoints.map { it.lat to it.lon })
        db.deleteTour(planId)
    }

    /**
     * The same for "Löschen" (flow map H2): only the tour goes to the bin; the plan stays in My routes, the map is back
     * at the start (owner 2026-11-07), Undo brings it back.
     */
    @Test fun endTourDeleteBinsTheTourAndKeepsThePlan() {
        val planId = startOnANewPlan()
        val before = waypointList()
        var tourId = -1L
        scenario.onActivity { tourId = vm(it).recState.value!!.tourId; vm(it).tourEnd.endTourAndDelete() }
        waitUntil("the tour has ended", 20_000) { !recording() }
        pause(1_500, "no Save dialog may appear after the tour has ended")
        scenario.onActivity { assertTrue("no Save dialog after Löschen", vm(it).save.ask == null) }
        val db = TourDb.get(InstrumentationRegistry.getInstrumentation().targetContext)
        assertTrue("the tour is in the bin", (db.getTour(tourId)?.deletedMs ?: 0L) > 0L)
        waitUntil("back at the start: the map is empty", 10_000) { waypointCount() == 0 }
        assertTrue("the plan is still in My routes", planId in plannedIds())
        scenario.onActivity { vm(it).planEdit.undoStep() }
        waitUntil("Undo brings the plan back", 10_000) { waypointList() == before }
        db.deleteTour(planId)
    }

    /**
     * Owner 2026-11-07: at the goal "Du bist angekommen." offers "Weiter aufzeichnen" | "Tour beenden"; "Tour beenden"
     * saves the tour (in My routes → Gemacht), the plan saved at "Los geht's" stays in My routes → Planned, and the map
     * is back at the start – empty, with the empty sheet's guide.
     */
    @Test fun arrivalEndTourBringsTheStartScreen() {
        walking = false
        pause(800, "the walker thread stops feeding")
        val start = GeoPoint(lat, lon)
        val goal = GeoPoint(lat + 0.0035, lon + 0.0020)    // ~430 m away
        val db = TourDb.get(InstrumentationRegistry.getInstrumentation().targetContext)
        val before = plannedIds()
        scenario.onActivity { vm(it).placeAdd.addPoint(start); vm(it).placeAdd.addPoint(goal) }
        waitUntil("two points", 10_000) { waypointCount() == 2 }
        waitUntil("the route", 30_000) { var ok = false; scenario.onActivity { ok = (vm(it).route?.points?.size ?: 0) >= 2 }; ok }
        scenario.onActivity { vm(it).tourSession.startNavigation(force = true) }
        waitUntil("Navigate (recording started)", 20_000) { mode() == AppMode.NAVIGATE }
        waitUntil("the route is followed", 20_000) { guided() }
        waitUntil("Los geht's saved the plan", 15_000) { (plannedIds() - before).size == 1 }
        val planId = (plannedIds() - before).single()
        var tourId = -1L
        scenario.onActivity { tourId = vm(it).recState.value!!.tourId }
        val line = com.onpath.app.recording.RecordingService.state.value!!.nav!!.line
        try {
            // ride to the goal (the demo position feeds the service like GPS – walking pace, × 20)
            InstrumentationRegistry.getInstrumentation().runOnMainSync {
                com.onpath.app.recording.DemoLocation.startRide(com.onpath.app.recording.DemoPath.constant(line, 1.4)!!, "E2E arrival", 20)
            }
            waitUntil("\"Du bist angekommen.\"", 120_000) { var a = false; scenario.onActivity { a = vm(it).tour.arrivalAsk }; a }
            assertNotNull("the arrival box", findFresh(By.text(Txt.s(Res.string.nav_arrived_title)), 10_000))
            assertNotNull("Weiter aufzeichnen", findFresh(By.text(Txt.s(Res.string.nav_keep_recording)), 5_000))
            assertNotNull("Tour beenden", findFresh(By.text(Txt.s(Res.string.nav_end_tour)), 5_000))
            shot("arrival-box")
            pause(com.onpath.app.domain.tour.EndSheetGuard.GUARD_MS, "the box ignores a press in its first half second")
            clickText(Txt.s(Res.string.nav_end_tour))
            waitUntil("the tour has ended", 30_000) { !recording() }
            waitUntil("the tour is saved", 15_000) { db.getTour(tourId)?.state == "done" }
            waitUntil("in My routes → Gemacht", 15_000) {
                var ok = false; scenario.onActivity { ok = vm(it).routes.tours.any { t -> t.id == tourId && t.kind == TourKind.RECORDED } }; ok
            }
            assertTrue("the plan in My routes → Planned", planId in plannedIds())
            waitUntil("the map is empty", 10_000) { waypointCount() == 0 }
            assertEquals("back in Plan", AppMode.PLAN, mode())
            scenario.onActivity { vm(it).closeSavedTour() } // the "Tour gespeichert" box
            assertNotNull("the empty card's search field (Daumen-Karte)", findFresh(By.desc(Txt.s(Res.string.plan_hint_first_point_question)), 10_000))
            shot("start-after-arrival")
        } finally {
            InstrumentationRegistry.getInstrumentation().runOnMainSync { com.onpath.app.recording.DemoLocation.stop("E2E arrival done") }
            db.deleteTour(planId)
        }
    }

    /**
     * Owner 2026-11-07: from a recorded tour under Gemacht back to the plan it followed, to ride it again. Plan → Los geht's
     * → walk (GPS mock) → End tour; the saved route is then deleted and the map cleared – the tour's copy is a copy: the
     * row's ⋮ → "Planen" loads the same plan points on the map ("Los geht's" beside it, both on top).
     */
    @Test fun aDoneTourBringsBackThePlanItFollowed() {
        val planId = startOnANewPlan()
        waitUntil("the route is followed", 20_000) { guided() }
        val followed = waypointList()
        var tourId = -1L
        scenario.onActivity { tourId = vm(it).recState.value!!.tourId }
        // walking along (the GPS mock moves every 0.5 s) – more than 50 m away from the start, or the tour would go to the
        // recycle bin as a short recording (owner 2026-11-12)
        waitUntil("more than 60 m recorded", 60_000) {
            (com.onpath.app.recording.RecordingService.state.value?.distanceM ?: 0.0) > 60.0
        }
        scenario.onActivity { vm(it).tourEnd.endTour() }
        waitUntil("the tour has ended", 20_000) { !recording() }
        val db = TourDb.get(InstrumentationRegistry.getInstrumentation().targetContext)
        waitUntil("the tour carries the plan it followed", 10_000) { db.getTour(tourId)?.hasPlan == true }
        val copied = db.getTourPlan(tourId)!!.waypoints.map { GeoPoint(it.lat, it.lon) }
        assertTrue("the copy holds the plan's points: $copied vs $followed", copied.size == followed.size &&
            copied.zip(followed).all { (a, b) -> com.onpath.app.data.Geo.distance(a, b) < 5.0 })
        // the place name for the tour comes by itself: once it has settled, a name of our own to find the row
        var last = ""; var stableSince = System.currentTimeMillis()
        waitUntil("the tour's name settled", 20_000) {
            val n = db.getTour(tourId)?.name ?: ""
            if (n != last) { last = n; stableSince = System.currentTimeMillis() }
            System.currentTimeMillis() - stableSince > 3_000
        }
        val name = "E2E tour with its plan"
        db.rename(tourId, name)
        // the "Tour saved" box: OK
        device.wait(Until.findObject(By.text(Txt.s(Res.string.common_ok))), 5_000)?.click()
        // the copy outlives the planned route and the plan on the map
        db.deleteTour(planId)
        scenario.onActivity { vm(it).planEdit.clearPlan() }
        waitUntil("the map is empty", 10_000) { waypointCount() == 0 }
        try {
            scenario.onActivity { vm(it).routes.tab = RoutesTab.DONE; vm(it).routesGo.openRoutes() }
            waitUntil("My routes lists \"$name\"", 20_000) {
                var listed = false; scenario.onActivity { listed = vm(it).routes.tours.any { t -> t.id == tourId && t.name == name && t.hasPlan } }; listed
            }
            val more = findFresh(By.desc(Txt.s(Res.string.routes_options_desc, name)), 8_000)
            if (more == null) shot("0-no-row-menu")
            assertNotNull("the row's ⋮ – seen: ${seenDescriptions()} – ${state()}", more)
            more!!.click()
            assertNotNull("\"Los geht's\" in ⋮", device.wait(Until.findObject(By.text(Txt.s(Res.string.plan_bar_go))), 5_000))
            shot("1-gemacht-menu-plan-go")
            clickText(Txt.s(Res.string.routes_overview_plan))
            waitUntil("the plan it followed is on the map again", 15_000) {
                val w = waypointList()
                w.size == followed.size && w.zip(followed).all { (a, b) -> com.onpath.app.data.Geo.distance(a, b) < 5.0 }
            }
            scenario.onActivity {
                assertFalse("My routes closed", vm(it).routes.open)
                assertFalse("nothing records", vm(it).recState.value != null)
            }
            val trace = traced()
            assertTrue("traced: ${trace.takeLast(20)}", trace.any { it.startsWith("Planen on tour \"$name\": its followed plan from the tour's copy") })
        } finally {
            scenario.onActivity { vm(it).routes.open = false }
            db.deleteTour(tourId)
        }
    }

    /**
     * Field bug (owner 2026-11-06, onpath.private#39): during a tour the START of a start → goal plan was deleted (hold →
     * Delete) – the plan had one point left, the sheet said "Neuer Plan", but the tour still followed the OLD line with
     * the deleted start. Owner: one point left during a tour = "Hierhin": the plan becomes position → that point, the
     * sheet shows that route and the tour follows exactly it. Undo brings the plan and its guidance back.
     */
    @Test fun deletingTheStartDuringATourRoutesFromHereToTheOnePointLeft() {
        startPlanWithTwoPoints()
        routeSettled()
        scenario.onActivity { vm(it).tourSession.startNavigation(force = true) }
        waitUntil("Navigate (recording started)", 20_000) { mode() == AppMode.NAVIGATE }
        waitUntil("the route is followed", 20_000) { guided() }
        var plan: List<GeoPoint> = emptyList()
        var oldLine: List<GeoPoint>? = null
        scenario.onActivity { plan = vm(it).plan.points.toList(); oldLine = vm(it).tourFollow.followLine }
        val goal = plan[1]
        scenario.onActivity { vm(it).tourSession.switchToPlan() }
        waitUntil("back in Plan", 10_000) { mode() == AppMode.PLAN }
        // as in the field: hold on point 1 → Delete
        scenario.onActivity { vm(it).placeMenus.openPointMenu(0, via = "e2e"); vm(it).planEdit.deletePointFromMenu() }
        waitUntil("the plan is position → the point left", 20_000) {
            val w = waypointList(); w.size == 2 && w[1] == goal && w[0] != plan[0]
        }
        waitUntil("the sheet has a route for it", 30_000) { var ok = false; scenario.onActivity { ok = (vm(it).route?.points?.size ?: 0) >= 2 }; ok }
        waitUntil("the tour follows position → the point left, not the old line", 30_000) {
            var ok = false
            scenario.onActivity {
                val l = vm(it).tourFollow.followLine
                val here = vm(it).tracker.location.value?.let { p -> GeoPoint(p.latitude, p.longitude) }
                ok = l != null && l != oldLine && here != null &&
                    com.onpath.app.data.Geo.distance(l.first(), here) < 150.0 &&
                    com.onpath.app.data.Geo.distance(l.last(), goal) < 150.0
            }
            ok
        }
        assertTrue("the recording goes on", recording())
        scenario.onActivity { vm(it).planEdit.undoStep() }
        waitUntil("Undo: the two points from before", 10_000) { waypointList() == plan }
        waitUntil("Undo: the old guidance again", 30_000) { var ok = false; scenario.onActivity { ok = vm(it).tourFollow.followLine == oldLine }; ok }
        val trace = traced()
        assertTrue("traced: ${trace.take(30)}", trace.any { it.startsWith("One point left during the tour") })
    }

    /**
     * Field bug 2026-11-07, tour 207 (owner, Pixel): at home in Hilden with the plan "Meran → Mutkopf" ~700 km away, Los
     * geht's, then Hike T1 → T5 in the activity sheet: every row was routed Hilden → Meran (15 s timeout each, ~90 s of
     * spinners) and T5 never came. Now nothing is routed before a choice; the T5 chip routes Hike T5 alone from the
     * plan's start, and – the route never reached – the whole plan is planned again as T5 and followed: the line reaches
     * point 2, which T1 cannot (its line ends ~550 m short – the path up is above T1). Unit tests: ActivityCheckTest
     * (farFromARouteNeverReached…), ActivityCheckRulesTest.onlyTheChosenRowIsRouted….
     */
    @Test fun farFromThePlanTheT5ChipPlansItAgainAndReachesThePointT1CouldNot() {
        org.junit.Assume.assumeTrue("needs the real routing data (E10_N45.rd5)", realRouting)
        val meran = GeoPoint(46.67135, 11.16464)
        val mutkopf = GeoPoint(46.71077, 11.13787)
        fun dist(a: GeoPoint, b: GeoPoint) = com.onpath.app.data.Geo.distance(a, b)
        // in Hilden (the Fabriciusstraße bus stop), 700 km away
        lat = 51.16985; lon = 6.92581
        waitUntil("the position at home", 20_000) {
            var ok = false
            scenario.onActivity { ok = vm(it).tracker.location.value?.let { p -> p.latitude > 51.0 } == true }
            ok
        }
        scenario.onActivity { vm(it).planRoute.selectActivity(Activity.HIKE); vm(it).planRoute.selectSac(1) }
        scenario.onActivity { vm(it).placeAdd.addPoint(meran); vm(it).placeAdd.addPoint(mutkopf) }
        waitUntil("two points", 10_000) { waypointCount() == 2 }
        waitUntil("the T1 plan routed", 60_000) { var ok = false; scenario.onActivity { ok = !vm(it).planRun.routing && vm(it).route != null }; ok }
        var t1End: GeoPoint? = null
        scenario.onActivity { t1End = vm(it).route?.points?.lastOrNull() }
        assertTrue("T1 cannot reach point 2 (ends ${dist(t1End!!, mutkopf).toInt()} m from it)", dist(t1End!!, mutkopf) > 200.0)
        scenario.onActivity { vm(it).tourSession.startNavigation(force = true) }
        waitUntil("Navigate (recording started)", 20_000) { mode() == AppMode.NAVIGATE }
        waitUntil("the plan is followed", 20_000) { guided() }
        var reached = true
        scenario.onActivity { reached = vm(it).recState.value?.nav?.session?.reached ?: true }
        assertFalse("700 km away the route was never reached", reached)

        scenario.onActivity { vm(it).tourSession.switchToPlan() } // the activity changes in Plan only (Chriss 2026-12-28)
        scenario.onActivity { vm(it).activityCheckSlice.openActivityCheck() }
        var rows: List<com.onpath.app.ui.ActivityRowState> = emptyList()
        scenario.onActivity { rows = vm(it).activityCheckSlice.activityCheck?.rows?.map { r -> r.state }.orEmpty() }
        assertTrue("nothing routed before a choice: $rows", rows.isNotEmpty() && rows.all { it == com.onpath.app.ui.ActivityRowState.Idle })
        val t0 = System.currentTimeMillis()
        scenario.onActivity { vm(it).activityCheckSlice.chooseHikeLevel(5) }
        waitUntil("the tour follows Hike T5 to point 2", 60_000) {
            var ok = false
            scenario.onActivity {
                val s = vm(it).recState.value?.nav?.session
                val l = vm(it).tourFollow.followLine
                ok = s != null && s.activity == Activity.HIKE && s.sac == 5 && l != null && dist(l.last(), mutkopf) < 60.0
            }
            ok
        }
        val took = System.currentTimeMillis() - t0
        scenario.onActivity {
            assertEquals("the plan is Hike T5 now", 5, vm(it).planRoute.sac)
            assertTrue("the plan line reaches point 2", vm(it).route?.points?.lastOrNull()?.let { p -> dist(p, mutkopf) < 60.0 } == true)
            assertTrue("the sheet closed", vm(it).activityCheckSlice.activityCheck == null)
        }
        assertTrue("recording goes on", recording())
        assertTrue("one routing of the plan, not six 15 s timeouts ($took ms)", took < 40_000)
        val trace = traced()
        assertTrue("routed from the route's start: ${trace.takeLast(30)}",
            trace.any { it.startsWith("Activity check: routing the rest for HIKE T5 from the route's start") })
        assertFalse("never routed from the position", trace.any { it.startsWith("Activity check: routing the rest") && it.endsWith("from the position") })
    }

    /**
     * Field 2026-11-07 10:45 (Pixel, tour "Gewerbepark Süd → Unterstand"): a held place during a tour offered "Als Start
     * setzen" instead of joining the route the tour follows. Now: the POI menu says what really happens (the same
     * insertion as the add), a place beside the route is stop 2 between the points, and the tour follows the new route.
     */
    @Test fun aPlaceAddedDuringATourIsAStopBetweenNotANewStart() {
        startPlanWithTwoPoints()
        routeSettled()
        scenario.onActivity { vm(it).tourSession.startNavigation(force = true) }
        waitUntil("Navigate (recording started)", 20_000) { mode() == AppMode.NAVIGATE }
        waitUntil("the route is followed", 20_000) { guided() }
        var plan: List<GeoPoint> = emptyList()
        var oldLine: List<GeoPoint>? = null
        scenario.onActivity { plan = vm(it).plan.points.toList(); oldLine = vm(it).tourFollow.followLine }
        scenario.onActivity { vm(it).tourSession.switchToPlan() }
        waitUntil("back in Plan", 10_000) { mode() == AppMode.PLAN }
        // a place a little beside the middle of the route (a POI menu adds it this way)
        val mid = GeoPoint((plan[0].lat + plan[1].lat) / 2 + 0.0003, (plan[0].lon + plan[1].lon) / 2)
        val poi = com.onpath.app.poi.Poi("e2e-shelter", "shelter", "Unterstand E2E", mid.lat, mid.lon)
        var label = ""
        var menu: com.onpath.app.domain.PlaceAddMenu.Menu? = null
        scenario.onActivity { label = vm(it).placeMenus.poiAdd(poi).label; menu = vm(it).placeMenus.placeMenu(poi) }
        assertFalse("never a new start during a tour: \"$label\"", label == Txt.s(Res.string.search_card_set_start))
        // beside the middle: a clear stop – the menu offers „Als Stopp“ first (owner 2026-11-07 / 2026-11-15), no start
        assertEquals("the menu: $menu", com.onpath.app.domain.PlaceAddMenu.Item.ADD_STOP, menu?.emphasised)
        scenario.onActivity { vm(it).placeAdd.addPoiAsStop(poi) }
        waitUntil("3 points, the place between start and goal", 10_000) {
            val w = waypointList()
            w.size == 3 && w[0] == plan[0] && w[2] == plan[1] &&
                com.onpath.app.data.Geo.distance(w[1], mid) < 5.0
        }
        waitUntil("the tour follows the new route", 30_000) {
            var ok = false
            scenario.onActivity { val l = vm(it).tourFollow.followLine; ok = l != null && l != oldLine }
            ok
        }
        assertTrue("the recording goes on", recording())
    }

    /**
     * Owner 2026-11-14: while planning (no tour), "Als Ziel" goes on forward – the place is the new goal and the old
     * goal stays as the last stop („beim Planen anhängen, unterwegs ersetzen“); one Undo brings the plan before back.
     */
    @Test fun aPlaceMadeTheDestinationWhilePlanningKeepsTheOldGoalAsAStop() {
        startPlanWithTwoPoints()
        routeSettled()
        var plan: List<GeoPoint> = emptyList()
        scenario.onActivity { plan = vm(it).plan.points.toList() }
        assertEquals("a plan of two points", 2, plan.size)
        val past = GeoPoint(plan[1].lat + (plan[1].lat - plan[0].lat) / 2, plan[1].lon + (plan[1].lon - plan[0].lon) / 2)
        val poi = com.onpath.app.poi.Poi("e2e-hut", "alpine_hut", "Hütte E2E", past.lat, past.lon)
        scenario.onActivity { vm(it).placeAdd.poiAsNewDestination(poi) }
        waitUntil("the plan goes on to the place, the old goal stays as a stop", 10_000) {
            val w = waypointList()
            w.size == 3 && w[0] == plan[0] && w[1] == plan[1] && com.onpath.app.data.Geo.distance(w[2], past) < 5.0
        }
        assertFalse("no tour started", recording())
        scenario.onActivity { vm(it).planEdit.undoStep() }
        waitUntil("Undo: the plan before is back", 10_000) { waypointList() == plan }
    }

    /**
     * Owner 2026-11-17 „Always real paths“ (F-PLAN-15): a hold beside the plan while planning is measured on the router's
     * paths off the main thread – the hold returns at once, the main thread answers meanwhile, and a decision (a new point
     * or the small menu) comes within the time limit; with real routing data it was measured on the paths – or, when the
     * router did not finish within the limit, the straight lines decided (the requirement's own fallback, logged), never
     * a routing failure (that would mean the paths do not work on the phone).
     *
     * Why both outcomes (2026-11-19): the same 0.6 km route took 1.9 s on GitHub's emulator one night and 6.4 s the next
     * morning on the same code and data; the hold's measure then missed its 1.5 s limit by a few ms on every state. How
     * fast the paths come is the device's speed, not the app's logic – the decision on the paths themselves is pinned on
     * the JVM: HoldPathsTest.feldstrasseOnThePathsIsTheNewGoal / aTimeoutKeepsTheStraightLines and
     * PlaceAddFlowTest.aHoldBesideThePlanIsMeasuredOnThePathsAndTheShorterWinsAtOnce.
     */
    @Test fun aHoldBesideThePlanIsDecidedOnThePathsWithoutBlocking() {
        startPlanWithTwoPoints()
        routeSettled()
        var plan: List<GeoPoint> = emptyList()
        scenario.onActivity { plan = vm(it).plan.points.toList() }
        assertEquals("a plan of two points", 2, plan.size)
        // ~170 m beside the middle of the route: not on the line, so it is measured
        val spot = GeoPoint((plan[0].lat + plan[1].lat) / 2 + 0.0015, (plan[0].lon + plan[1].lon) / 2)
        com.onpath.app.debug.Problems.clear()
        var callMs = 0L
        scenario.onActivity {
            val t0 = android.os.SystemClock.elapsedRealtime()
            vm(it).placeAdd.holdOnMap(spot, 30.0)
            callMs = android.os.SystemClock.elapsedRealtime() - t0
        }
        assertTrue("the hold returns at once: $callMs ms", callMs < 300)
        // the main thread answers while the paths are measured (no ANR)
        val t1 = android.os.SystemClock.elapsedRealtime()
        scenario.onActivity { }
        val answerMs = android.os.SystemClock.elapsedRealtime() - t1
        assertTrue("the main thread answers during the measure: $answerMs ms", answerMs < 500)
        val measuredMs = waitHoldMeasured()
        var menuOpen = false
        scenario.onActivity { menuOpen = vm(it).placeAdd.holdAddMenu != null }
        val trace = traced()
        val line = trace.firstOrNull { it.contains("paths: ") || it.contains("paths failed") }
        android.util.Log.i("OnPathE2E", "hold beside the plan: call $callMs ms, main answered $answerMs ms, decided after " +
            "$measuredMs ms, realRouting $realRouting: $line")
        assertTrue("decided within the time limit: $measuredMs ms – $trace", measuredMs < 3_500)
        assertTrue("a decision: a new point or the menu – $trace", waypointCount() == 3 || menuOpen)
        assertTrue("the decision says how it measured – $trace", line != null)
        if (realRouting) assertTrue("with real routing data: measured on the paths, or the time limit ran out (straight " +
            "lines) – never a routing failure: $line",
            line!!.contains("paths: insert") || line.contains("paths failed: timeout after"))

        // one wait sign from the hold to the route (Chriss 2026-12-29): the pill never goes and comes back between the measure and the run
        if (menuOpen) scenario.onActivity { vm(it).placeMenus.closeMapOverlays("test") }
        routeSettled()
        scenario.onActivity { plan = vm(it).plan.points.toList() }
        val points = plan.size
        val (from, goal) = plan.takeLast(2)
        val beyond = GeoPoint(goal.lat + (goal.lat - from.lat) * 25, goal.lon + (goal.lon - from.lon) * 25) // appending clearly shorter: a point at once; far enough that measure and run both take a while
        // read in the app itself: UiAutomator waits for a quiet screen, and the pill's spinner never is
        val words = Txt.s(Res.string.wait_title_route)
        fun signShown(root: android.view.View): Boolean {
            if (com.onpath.app.ui.progress.PlanWait.shown.sign == com.onpath.app.ui.progress.OneWait.Sign.BOX) return true
            fun says(n: androidx.compose.ui.semantics.SemanticsNode): Boolean =
                n.config.getOrNull(androidx.compose.ui.semantics.SemanticsProperties.Text)?.any { it.text == words } == true || n.children.any(::says)
            if (root is androidx.compose.ui.node.RootForTest) return says(root.semanticsOwner.rootSemanticsNode)
            return root is android.view.ViewGroup && (0 until root.childCount).any { signShown(root.getChildAt(it)) }
        }
        val signs = ArrayList<Pair<Long, Boolean>>()
        val h0 = android.os.SystemClock.elapsedRealtime()
        // as MapHost on a map still drawing: the press waits for the map's next frame first, the sign has begun already
        scenario.onActivity { val add = vm(it).placeAdd; add.holdWaitsForMap = true
            it.window.decorView.postDelayed({ add.holdWaitsForMap = false; add.holdOnMap(beyond, 30.0) }, 1_000) }
        var settledAt = -1L
        while (true) {
            val now = android.os.SystemClock.elapsedRealtime() - h0
            var busy = false; var seen = false
            scenario.onActivity { val v = vm(it); busy = v.placeAdd.holdWaitsForMap || v.placeAdd.holdMeasuring != null || v.planRun.routing; seen = signShown(it.window.decorView) }
            if (signs.lastOrNull()?.second != seen) signs += now to seen
            if (busy) settledAt = -1 else if (settledAt < 0) settledAt = now
            if (settledAt >= 0 && now - settledAt > 2_000 || now > 40_000) break
            pause(40, "poll interval of the wait sign")
        }
        val said = signs.joinToString { (ms, on) -> "$ms ms ${if (on) "sign" else "nothing"}" }
        android.util.Log.i("OnPathE2E", "wait sign from the hold to the route: $said; points $points → ${waypointCount()}; ${traced().filter { it.contains("by a hold") }}")
        assertEquals("the point is set – ${traced()}", points + 1, waypointCount())
        assertTrue("one sign, never gone and back: $said", signs.count { it.second } <= 1)
    }

    /**
     * Owner 2026-11-07 11:20: during a tour, a place past the goal → its menu says "Als Ziel" first; tapped, the plan
     * ends there (the old goal is dropped), one Undo brings the old goal back. The recording goes on throughout.
     */
    @Test fun aPlaceMadeTheDestinationDuringATourEndsThePlanThereUndoBringsTheGoalBack() {
        startPlanWithTwoPoints()
        routeSettled()
        scenario.onActivity { vm(it).tourSession.startNavigation(force = true) }
        waitUntil("Navigate (recording started)", 20_000) { mode() == AppMode.NAVIGATE }
        waitUntil("the route is followed", 20_000) { guided() }
        var plan: List<GeoPoint> = emptyList()
        scenario.onActivity { plan = vm(it).plan.points.toList() }
        scenario.onActivity { vm(it).tourSession.switchToPlan() }
        waitUntil("back in Plan", 10_000) { mode() == AppMode.PLAN }
        // half the route again beyond the goal, in its direction
        val past = GeoPoint(plan[1].lat + (plan[1].lat - plan[0].lat) / 2, plan[1].lon + (plan[1].lon - plan[0].lon) / 2)
        val poi = com.onpath.app.poi.Poi("e2e-church", "place_of_worship", "Kirche E2E", past.lat, past.lon)
        var menu: com.onpath.app.domain.PlaceAddMenu.Menu? = null
        scenario.onActivity { menu = vm(it).placeMenus.placeMenu(poi) }
        assertEquals("the menu: $menu", com.onpath.app.domain.PlaceAddMenu.Item.NEW_DESTINATION, menu?.main?.firstOrNull())
        assertTrue("„Als Stopp“ is shown too: $menu", com.onpath.app.domain.PlaceAddMenu.Item.ADD_STOP in menu!!.main)
        scenario.onActivity { vm(it).placeAdd.poiAsNewDestination(poi) }
        waitUntil("the plan ends at the place, the old goal dropped", 10_000) {
            val w = waypointList()
            w.size == 2 && w[0] == plan[0] && com.onpath.app.data.Geo.distance(w[1], past) < 5.0
        }
        assertTrue("the recording goes on", recording())
        scenario.onActivity { vm(it).planEdit.undoStep() }
        waitUntil("Undo: the old goal is back", 10_000) { waypointList() == plan }
        assertTrue("the recording goes on after Undo", recording())
    }

    /** A done tour (a recorded line) near the walker, for the follow-a-track cases below. */
    private fun insertDoneTour(name: String): Long {
        val db = TourDb.get(InstrumentationRegistry.getInstrumentation().targetContext)
        val line = (0..20).map { i -> TrackPoint(lat + 0.0003 * i, lon + 0.0002 * i) }
        return db.insertTour(TourKind.RECORDED, name, Activity.BIKE_TOURING.name, 2, 600.0, 0.0, 0.0, 300.0, listOf(line), emptyList())
    }

    private fun tourWith(id: Long) = TourDb.get(InstrumentationRegistry.getInstrumentation().targetContext).getTour(id)!!

    /**
     * A tour following a plan changed on the way (owner 2026-11-06: "Los geht's" saved the two-point plan – a third point
     * set during the tour makes it unsaved again – it goes under Zuletzt when it leaves the map). Returns the planned route saved at the start.
     *
     * The third point is a stop: on a tour a hold in doubt asks „Als Stopp“ / „Als Ziel“ (owner 2026-11-15, F-PLAN-15 –
     * the zone; here GOAL_FIRST), and „Als Ziel“ replaces the goal on a tour (owner 2026-11-14, `keepsOldGoal`) – the
     * plan would stay at two points. This fixture needs a third point, so it takes „Als Stopp“ itself, not the likelier row.
     */
    private fun tourWithAnUnsavedPlan(): Long {
        val planId = startOnANewPlan()
        waitUntil("the plan is followed", 20_000) { guided() }
        scenario.onActivity { vm(it).tourSession.switchToPlan() }
        waitUntil("back in Plan", 10_000) { mode() == AppMode.PLAN }
        val (w, h) = mapSize()
        hold(w * 0.50f, h * 0.62f, takeAddMenu = false)
        scenario.onActivity { vm(it).placeAdd.holdAsStop() } // only when it asks; a clear case was set at once
        waitUntil("a third point set on the way", 10_000) { waypointCount() == 3 }
        routeSettled()
        var unsaved = false
        scenario.onActivity { unsaved = vm(it).plan.unsaved }
        assertTrue("the plan changed on the way is not saved", unsaved)
        return planId
    }

    private fun followName(): String? { var n: String? = null; scenario.onActivity { n = vm(it).tourFollow.followName }; return n }
    private fun drafts(): List<com.onpath.app.data.Tour> =
        TourDb.get(InstrumentationRegistry.getInstrumentation().targetContext).listTours().filter { it.draft }

    /**
     * The draft of exactly these plan points (null = none yet). Counting all drafts is not enough: since the end of a
     * tour clears the plan the "Neu planen" way (owner 2026-11-07), a test that edits the plan on the way and ends its
     * tour in @After leaves its own plan under Zuletzt (GitHub run 2026-11-07: "kept under Zuletzt" saw two).
     */
    private fun draftOf(pts: List<GeoPoint>): com.onpath.app.data.Tour? = drafts().firstOrNull { d ->
        d.waypoints.size == pts.size &&
            d.waypoints.zip(pts).all { (a, b) -> kotlin.math.abs(a.lat - b.lat) < 1e-6 && kotlin.math.abs(a.lon - b.lon) < 1e-6 }
    }

    /**
     * Flow map M1 + owner 2026-11-06 ("Zuletzt"): a done tour tapped during a tour is followed – no question; the plan built on the
     * way leaves the map, kept under My routes → Zuletzt, and the tour follows the track alone. Undo brings the plan back.
     */
    @Test fun followingATrackDuringATourKeepsTheUnsavedPlanUnderZuletzt() {
        val planId = tourWithAnUnsavedPlan()
        val name = "E2E done tour ${System.currentTimeMillis() % 100_000}"
        val id = insertDoneTour(name)
        val db = TourDb.get(InstrumentationRegistry.getInstrumentation().targetContext)
        try {
            scenario.onActivity { vm(it).routesGo.requestOpen(tourWith(id)) }
            waitUntil("the plan has left the map", 10_000) { waypointCount() == 0 }
            waitUntil("the tour follows the track", 10_000) { followName() == name }
            assertTrue("the recording goes on", recording())
            waitUntil("the plan is under Zuletzt", 10_000) { drafts().any { it.waypoints.size == 3 } }
            scenario.onActivity { vm(it).planEdit.undoStep() }
            waitUntil("Undo brings the plan back", 10_000) { waypointCount() == 3 }
        } finally {
            db.deleteTour(id); db.deleteTour(planId); drafts().forEach { db.deleteTour(it.id) }
        }
    }

    /**
     * Field bug 2026-11-07 (owner's S10, Play 0.17.3, "Wir haben Punkte ohne Route"): during a tour on a plan he opened a
     * done tour of 0 m in My routes – no line, so it is only shown, not followed – and went back to Navigate. Navigate drew
     * the plan's points and no route (the map line showed that empty track), while the guidance ran on. Navigate keeps
     * the followed line on the map whatever is shown.
     */
    @Test fun anEmptyDoneTourOpenedDuringATourKeepsTheFollowedLineInNavigate() {
        startPlanWithTwoPoints()
        routeSettled()
        scenario.onActivity { vm(it).tourSession.startNavigation(force = true) }
        waitUntil("Navigate (recording started)", 20_000) { mode() == AppMode.NAVIGATE }
        waitUntil("the route is followed", 20_000) { guided() }
        waitUntil("Navigate draws the followed line", 15_000) { followedLineDrawn() }
        val db = TourDb.get(InstrumentationRegistry.getInstrumentation().targetContext)
        val name = "E2E 0 m tour ${System.currentTimeMillis() % 100_000}"
        val id = db.insertTour(TourKind.RECORDED, name, Activity.BIKE_TOURING.name, 2, 0.0, 0.0, 0.0, 0.0, emptyList(), emptyList())
        try {
            scenario.onActivity { vm(it).tourSession.switchToPlan() }
            waitUntil("back in Plan", 10_000) { mode() == AppMode.PLAN }
            scenario.onActivity { vm(it).routesGo.requestOpen(tourWith(id)) }
            waitUntil("the 0 m tour is shown (nothing to follow)", 10_000) {
                var s = false; scenario.onActivity { s = vm(it).routesFlow.shown?.tourId == id }; s
            }
            scenario.onActivity { vm(it).tourSession.continueNavigation(force = true) }
            waitUntil("Navigate again", 10_000) { mode() == AppMode.NAVIGATE }
            assertTrue("the plan is still followed", guided())
            waitUntil("Navigate draws the followed line, not the shown empty tour", 15_000) { followedLineDrawn() }
            scenario.onActivity {
                assertEquals("the followed line is route blue", com.onpath.app.map.MapController.TrackLook.FOLLOW, vm(it).trackLook())
            }
        } finally {
            scenario.onActivity { vm(it).routesFlow.closeShown() }
            db.deleteTour(id)
        }
    }

    /** The followed line's source holds a line on the map (features in the rendered tiles). */
    private fun followedLineDrawn(): Boolean {
        var n = 0
        onMap { m ->
            n = m.style?.getSourceAs<org.maplibre.android.style.sources.GeoJsonSource>(com.onpath.app.map.MapController.SRC_GPX)
                ?.querySourceFeatures(null)?.size ?: 0
        }
        return n > 0
    }

    /**
     * Owner 2026-11-06 ("Zuletzt" in My routes): a new plan cleared → kept under Zuletzt, no question; Speichern there makes
     * it a saved plan; Löschen moves another one to the recycle bin; "Los geht's" saves the plan it starts with.
     */
    @Test fun aClearedPlanIsUnderZuletztSavedOrDeletedThere() {
        val db = TourDb.get(InstrumentationRegistry.getInstrumentation().targetContext)
        try {
            // each plan gets an own third point: a plan with the points of a saved route (another test saved these two
            // at "Los geht's", and the first plan below is saved too) is no draft – RoutesState.keepDraft
            val (w, h) = mapSize()
            startPlanWithTwoPoints()
            hold(w * 0.50f, h * 0.30f)
            waitUntil("a third point", 8_000) { waypointCount() == 3 }
            routeSettled()
            val first = waypointList()
            scenario.onActivity { vm(it).planEdit.clearPlan() }
            waitUntil("cleared at once, no question", 5_000) { waypointCount() == 0 }
            waitUntil("kept under Zuletzt", 10_000) { draftOf(first) != null }
            val draft = draftOf(first)!!
            scenario.onActivity { vm(it).recent.saveDraft(draft) }
            waitUntil("saved: no longer a draft", 10_000) { db.getTour(draft.id)?.draft == false }
            // the mark is set on the main thread after the database write the wait above saw (GitHub 2026-11-14: read in
            // between, -1) – wait for it the same way
            waitUntil("\"✓ Gerade gespeichert\" on it", 5_000) { var id = -1L; scenario.onActivity { id = vm(it).routes.justSavedId }; id == draft.id }
            // a second one, deleted from Zuletzt → recycle bin
            startPlanWithTwoPoints()
            hold(w * 0.45f, h * 0.65f)
            waitUntil("another third point", 8_000) { waypointCount() == 3 }
            routeSettled()
            val secondPts = waypointList()
            scenario.onActivity { vm(it).planEdit.clearPlan() }
            waitUntil("the second one under Zuletzt", 10_000) { draftOf(secondPts) != null }
            val second = draftOf(secondPts)!!
            scenario.onActivity { vm(it).recent.deleteDraft(second) }
            waitUntil("in the recycle bin", 10_000) { (db.getTour(second.id)?.deletedMs ?: 0L) > 0L }
            db.deleteTour(draft.id); db.deleteTour(second.id)
        } finally {
            drafts().forEach { db.deleteTour(it.id) }
        }
    }

    /**
     * Owner 2026-11-06: ✕ Neu planen during a tour asks nothing ("Plan leeren? Deine Tour läuft weiter" gone) – the plan
     * changed on the way goes under Zuletzt, the recording goes on, Undo brings the plan back.
     */
    @Test fun clearingThePlanDuringATourAsksNothing() {
        val planId = tourWithAnUnsavedPlan()
        val db = TourDb.get(InstrumentationRegistry.getInstrumentation().targetContext)
        try {
            val changed = waypointList()
            scenario.onActivity { vm(it).planEdit.clearPlan() }
            waitUntil("cleared at once, no question", 5_000) { waypointCount() == 0 }
            assertTrue("the recording goes on", recording())
            waitUntil("the changed plan under Zuletzt", 10_000) { draftOf(changed) != null }
            scenario.onActivity { vm(it).planEdit.undoStep() }
            waitUntil("Undo: the plan is back", 10_000) { waypointCount() == 3 }
        } finally {
            drafts().forEach { db.deleteTour(it.id) }
            db.deleteTour(planId)
        }
    }

    /** M1: a saved plan asks nothing – it stays in My routes, leaves the map, the tour follows the track. */
    @Test fun followingATrackDuringATourWithASavedPlanGoesAtOnce() {
        val planId = tourWithAnUnsavedPlan()
        val planName = "E2E saved plan ${System.currentTimeMillis() % 100_000}"
        scenario.onActivity { vm(it).requestSave() }
        waitUntil("Save's dialog", 5_000) { var a = false; scenario.onActivity { a = vm(it).save.ask != null }; a }
        scenario.onActivity { vm(it).save.confirm(planName) }
        waitUntil("the plan is saved", 10_000) { var s = true; scenario.onActivity { s = vm(it).plan.unsaved }; !s }
        val name = "E2E done tour ${System.currentTimeMillis() % 100_000}"
        val id = insertDoneTour(name)
        val db = TourDb.get(InstrumentationRegistry.getInstrumentation().targetContext)
        try {
            scenario.onActivity { vm(it).routesGo.requestOpen(tourWith(id)) }
            waitUntil("the tour follows the track", 10_000) { followName() == name }
            waitUntil("the plan has left the map", 10_000) { waypointCount() == 0 }
        } finally {
            db.deleteTour(id)
            db.deleteTour(planId) // saved at the start, overwritten (renamed) by the Save above
            scenario.onActivity { vm(it).routes.tours.filter { t -> t.name == planName }.forEach { t -> db.deleteTour(t.id) } }
        }
    }


    /**
     * The map's orientation (MapOrientation): Plan opens north up and keeps after Navigate what Navigate showed. North up:
     * whole route, Navigate, back in Plan and locate all end north up, also after a hand rotation. Walking direction:
     * the map is never snapped north by a fit or by leaving Navigate.
     */
    @Test fun oneOrientationNorthStaysNorthAndTravelKeepsTheBearing() {
        var before: com.onpath.app.data.AppSettings? = null
        scenario.onActivity { before = vm(it).settingsSlice.settings; vm(it).settingsSlice.updateSettings(vm(it).settingsSlice.settings.copy(navHeadingUp = false)) }
        fun bearing(): Double { var b = -1.0; onMap { m -> b = m.cameraPosition.bearing }; return b }
        fun turnByHand() = onMap { m ->
            m.moveCamera(org.maplibre.android.camera.CameraUpdateFactory.newCameraPosition(
                org.maplibre.android.camera.CameraPosition.Builder(m.cameraPosition).bearing(137.0).build()))
        }
        fun near(want: Double, got: Double) = kotlin.math.abs(((got - want + 540) % 360) - 180) < 2.0
        try {
            startPlanWithTwoPoints()
            routeSettled()
            // NORTH: a hand rotation, then "whole route" → north up
            turnByHand(); pause(500, "the hand rotation settles")
            scenario.onActivity { vm(it).map.showWholeRoute() }
            pause(1_500, "the whole-route camera move")
            assertTrue("north: whole route turns north (${bearing()})", near(0.0, bearing()))
            scenario.onActivity { vm(it).tourSession.startNavigation(force = true) }
            waitUntil("Navigate", 20_000) { mode() == AppMode.NAVIGATE }
            pause(2_000, "Navigate's camera move")
            assertTrue("north: Navigate north up (${bearing()})", near(0.0, bearing()))
            scenario.onActivity { vm(it).tourSession.switchToPlan() }
            waitUntil("back in Plan", 10_000) { mode() == AppMode.PLAN }
            pause(2_000, "Plan's camera move")
            assertTrue("north: back in Plan north up (${bearing()})", near(0.0, bearing()))
            scenario.onActivity { vm(it).map.locate() }
            pause(1_500, "locate's camera move")
            assertTrue("north: locate in Plan north up (${bearing()})", near(0.0, bearing()))
            // TRAVEL: Navigate, looked around by hand, back in Plan – the bearing stays; a fit keeps it too
            scenario.onActivity { vm(it).settingsSlice.updateSettings(vm(it).settingsSlice.settings.copy(navHeadingUp = true)) }
            scenario.onActivity { vm(it).tourSession.continueNavigation(force = true) }
            waitUntil("Navigate again", 20_000) { mode() == AppMode.NAVIGATE }
            pause(2_000, "Navigate's camera move")
            turnByHand(); pause(800, "the hand rotation settles")
            scenario.onActivity { vm(it).tourSession.switchToPlan() }
            waitUntil("back in Plan again", 10_000) { mode() == AppMode.PLAN }
            pause(2_000, "Plan's camera move")
            assertTrue("travel: leaving Navigate keeps the bearing (${bearing()})", near(137.0, bearing()))
            scenario.onActivity { vm(it).map.showWholeRoute() }
            pause(1_500, "the fit's camera move")
            assertTrue("travel: whole route keeps the bearing (${bearing()})", near(137.0, bearing()))
        } finally {
            scenario.onActivity { if (vm(it).recState.value != null) vm(it).tourEnd.stopRecording(); before?.let { s -> vm(it).settingsSlice.updateSettings(s) } }
        }
    }

    /**
     * Owner 2026-11-06 ("Ich bin in Hilden, Plan in Köln – im Planmodus steht mein Standort, wo ist mein Plan?"): with
     * a plan, Navigate → Plan shows the whole plan, not the own position (PlanCamera).
     */
    @Test fun backInPlanTheMapShowsThePlanNotThePosition() = planInFrontAfterNavigate(walkingDirectionUp = false)

    /**
     * Owner 2026-11-07 ("Plan in Meran, ich in Hilden – Navigation, zurück in Plan, ich sehe meinen Standort"): the same
     * with the walking direction up in Navigate (the compass cycle) – Plan keeps following the position there until the
     * plan's fit; the fit must win, the map must not end on the position.
     */
    @Test fun backInPlanWithWalkingDirectionUpTheMapShowsThePlan() = planInFrontAfterNavigate(walkingDirectionUp = true)

    /**
     * Plan far away, me off the map (Chriss: the map stopped halfway over the ocean): the locate button says the
     * distance ("Du bist … km entfernt") and a tap goes to my position, also the next one; the plan has its own button.
     */
    @Test fun locateOffTheMapShowsTheDistanceAndATapShowsMe() {
        val db = TourDb.get(InstrumentationRegistry.getInstrumentation().targetContext)
        val far = listOf(GpxWaypoint(18.48, -69.93, "E2E far start"), GpxWaypoint(18.50, -69.90, "E2E far goal"))
        val name = "E2E far locate ${System.currentTimeMillis() % 100_000}"
        val id = db.insertTour(TourKind.PLANNED, name, Activity.HIKE.name, 2, 3_000.0, 0.0, 0.0, 3600.0,
            listOf(far.map { TrackPoint(it.lat, it.lon) }), far)
        try {
            scenario.onActivity { vm(it).routesFlow.refreshTours(); vm(it).openTour(db.getTour(id)!!) }
            waitUntil("the far plan is on the map", 10_000) { waypointCount() == 2 }
            // the plan is routed once its data is there; the wait window over the map hides the locate button until then
            waitUntil("the far plan is routed", 90_000) {
                var ok = false; scenario.onActivity { ok = !vm(it).planRun.routing && (vm(it).route?.points?.size ?: 0) > 2 }; ok
            }
            waitNoLoadModal()
            val prefix = Txt.s(Res.string.plan_locate_far_cd, "").substringBefore(" ").ifBlank { "Du" }
            val label = findFresh(By.desc(java.util.regex.Pattern.compile(
                java.util.regex.Pattern.quote(prefix) + ".*km.*", java.util.regex.Pattern.DOTALL)), 20_000)
            assertNotNull("the locate button tells the distance while I am off the map (seen: ${seenDescriptions()}; ${state()})", label)
            val at = label!!.visibleCenter
            for (tap in listOf("first", "second")) {
                device.click(at.x, at.y)
                pause(2_500, "the map goes to the position")
                var target: org.maplibre.android.geometry.LatLng? = null
                onMap { m -> target = m.cameraPosition.target }
                val t = target!!
                assertTrue("the $tap tap shows my position (map at ${t.latitude}, ${t.longitude})",
                    kotlin.math.abs(t.latitude - lat) < 0.02 && kotlin.math.abs(t.longitude - lon) < 0.02)
            }
        } finally {
            db.deleteTour(id)
        }
    }

    /**
     * The same with me ON the plan and moving, the walking direction up (Pixel 7, 2026-12-12: the map stayed close up on
     * the position): the whole route comes into view, at any moment of the follow camera's own moves.
     */
    @Test fun backInPlanWhileMovingWithWalkingDirectionUpTheWholeRouteIsShown() {
        val db = TourDb.get(InstrumentationRegistry.getInstrumentation().targetContext)
        // about 3 km to the north-east, ridden from its start
        val ends = listOf(GpxWaypoint(lat, lon, "E2E near start"), GpxWaypoint(lat + 0.02, lon + 0.03, "E2E near goal"))
        val line = (0..40).map { com.onpath.app.routing.GeoPoint(lat + 0.02 * it / 40, lon + 0.03 * it / 40) }
        val id = db.insertTour(TourKind.PLANNED, "E2E near plan ${System.currentTimeMillis() % 100_000}", Activity.HIKE.name, 2, 3_000.0, 0.0, 0.0,
            3600.0, listOf(line.map { TrackPoint(it.lat, it.lon) }), ends)
        // the emulator runs switch animations off; on a phone MapLibre's own follow animations run, and the fit has to win over them
        val scale = device.executeShellCommand("settings get global animator_duration_scale").trim()
        device.executeShellCommand("settings put global animator_duration_scale 1")
        try {
            scenario.onActivity { vm(it).routesFlow.refreshTours(); vm(it).openTour(db.getTour(id)!!) }
            waitUntil("the plan is on the map", 10_000) { waypointCount() == 2 }
            com.onpath.app.recording.DemoLocation.startRide(com.onpath.app.recording.DemoPath.timed(line, Activity.HIKE, com.onpath.app.time.Factors())!!, "E2E")
            scenario.onActivity { vm(it).tourSession.startNavigation(force = true) }
            waitUntil("Navigate", 20_000) { mode() == AppMode.NAVIGATE }
            for (round in 1..4) {
                if (round > 1) scenario.onActivity { vm(it).tourSession.enter(AppMode.NAVIGATE) }
                scenario.onActivity { if (!vm(it).map.headingUp) vm(it).map.onCompass(false) }
                pause(3_000L + 130L * round, "Navigate's camera move; the walker goes on")
                scenario.onActivity { vm(it).tourSession.switchToPlan() }
                if (round > 2) {
                    // a finger on the map and „show whole route“ right away: in the middle of the follow camera's own move
                    Thread.sleep(150)
                    scenario.onActivity { vm(it).map.lastMapTouchMs = android.os.SystemClock.uptimeMillis(); vm(it).map.showWholeRoute() }
                }
                waitUntil("back in Plan", 10_000) { mode() == AppMode.PLAN }
                pause(4_000, "settle + fit animation")
                var seen: List<Boolean> = emptyList()
                var zoom = 0.0
                onMap { m ->
                    val r = android.graphics.RectF(0f, 0f, m.width, m.height)
                    seen = ends.map { val p = m.projection.toScreenLocation(org.maplibre.android.geometry.LatLng(it.lat, it.lon)); r.contains(p.x, p.y) }
                    zoom = m.cameraPosition.zoom
                }
                assertEquals("round $round: start and goal are both in view (zoom $zoom)", listOf(true, true), seen)
            }
        } finally {
            if (scale == "null") device.executeShellCommand("settings delete global animator_duration_scale")
            else device.executeShellCommand("settings put global animator_duration_scale $scale")
            com.onpath.app.recording.DemoLocation.stop()
            scenario.onActivity { if (vm(it).recState.value != null) vm(it).tourEnd.stopRecording() }
            db.deleteTour(id)
        }
    }

    /**
     * Chriss 2026-12-13 ("wenn der Standort in Hilden ist und die Route ganz weit weg … dann will man die Route sehen, nicht
     * seinen Standort und die Route"): „Show whole route“ while navigating a route 25 km away shows the route alone.
     */
    @Test fun wholeRouteInNavigateShowsTheRouteNotAFarAwayPosition() {
        val db = TourDb.get(InstrumentationRegistry.getInstrumentation().targetContext)
        val far = listOf(GpxWaypoint(lat + 0.22, lon - 0.01, "E2E far start"), GpxWaypoint(lat + 0.24, lon + 0.02, "E2E far goal"))
        val id = db.insertTour(TourKind.PLANNED, "E2E far whole ${System.currentTimeMillis() % 100_000}", Activity.HIKE.name, 2, 3_000.0, 0.0, 0.0,
            3600.0, listOf(far.map { TrackPoint(it.lat, it.lon) }), far)
        try {
            scenario.onActivity { vm(it).routesFlow.refreshTours(); vm(it).openTour(db.getTour(id)!!) }
            waitUntil("the far plan is on the map", 10_000) { waypointCount() == 2 }
            routeSettled()
            scenario.onActivity { vm(it).tourSession.startNavigation(force = true) }
            waitUntil("Navigate", 20_000) { mode() == AppMode.NAVIGATE }
            waitUntil("the route is followed", 20_000) { var on = false; scenario.onActivity { a -> on = vm(a).tourFollow.followLine != null }; on }
            pause(2_500, "Navigate's camera move")
            scenario.onActivity { vm(it).map.showWholeRoute() }
            pause(2_500, "the whole-route camera move")
            shot("whole-route-far")
            var bounds: org.maplibre.android.geometry.LatLngBounds? = null
            onMap { m -> bounds = m.projection.visibleRegion.latLngBounds }
            for (p in far) assertTrue("${p.name} is in view", bounds!!.contains(org.maplibre.android.geometry.LatLng(p.lat, p.lon)))
            assertFalse("my position, 25 km away, is not", bounds!!.contains(org.maplibre.android.geometry.LatLng(lat, lon)))
        } finally {
            scenario.onActivity { if (vm(it).recState.value != null) vm(it).tourEnd.stopRecording() }
            db.deleteTour(id)
        }
    }

    private fun planInFrontAfterNavigate(walkingDirectionUp: Boolean) {
        val db = TourDb.get(InstrumentationRegistry.getInstrumentation().targetContext)
        // a saved plan about 25 km north of the walker
        val far = listOf(GpxWaypoint(lat + 0.22, lon - 0.01, "E2E far start"), GpxWaypoint(lat + 0.24, lon + 0.02, "E2E far goal"))
        val name = "E2E far plan ${System.currentTimeMillis() % 100_000}"
        val id = db.insertTour(TourKind.PLANNED, name, Activity.HIKE.name, 2, 3_000.0, 0.0, 0.0, 3600.0,
            listOf(far.map { TrackPoint(it.lat, it.lon) }), far)
        try {
            var t: com.onpath.app.data.Tour? = null
            scenario.onActivity { vm(it).routesFlow.refreshTours(); t = db.getTour(id); vm(it).openTour(t!!) }
            waitUntil("the far plan is on the map", 10_000) { waypointCount() == 2 }
            // Navigate follows the own position
            scenario.onActivity { vm(it).tourSession.startNavigation(force = true) }
            waitUntil("Navigate", 20_000) { mode() == AppMode.NAVIGATE }
            // Navigate starts in the setting's orientation: its compass gives the one this case is about
            scenario.onActivity { if (vm(it).map.headingUp != walkingDirectionUp) vm(it).map.onCompass(false) }
            waitUntil("the orientation of this case", 5_000) { var h = !walkingDirectionUp; scenario.onActivity { a -> h = vm(a).map.headingUp }; h == walkingDirectionUp }
            pause(2_500, "Navigate's camera move")
            scenario.onActivity { vm(it).tourSession.switchToPlan() }
            waitUntil("back in Plan", 10_000) { mode() == AppMode.PLAN }
            pause(3_000, "settle + fit animation")
            pause(3_000, "a following camera would have pulled the map back to the position by now")
            var at: org.maplibre.android.geometry.LatLng? = null
            onMap { m -> at = m.cameraPosition.target }
            val c = at!!
            val toPlan = com.onpath.app.data.Geo.distance(c.latitude, c.longitude, lat + 0.23, lon + 0.005)
            val toMe = com.onpath.app.data.Geo.distance(c.latitude, c.longitude, lat, lon)
            assertTrue("the map shows the plan (${toPlan.toInt()} m from it), not the position (${toMe.toInt()} m)", toPlan < toMe && toPlan < 5_000)
        } finally {
            scenario.onActivity { if (vm(it).recState.value != null) vm(it).tourEnd.stopRecording() }
            db.deleteTour(id)
        }
    }

    /**
     * Flow map N4 (owner 2026-11-15 after a hike: „aus der Aufzeichnung verlassen wir die App nicht“): Android's back in
     * Navigate while a tour records does nothing – no question, the app stays in front, Navigate stays, the tour records on.
     */
    @Test fun backInNavigateDuringATourStaysInTheApp() {
        startPlanWithTwoPoints()
        routeSettled()
        scenario.onActivity { vm(it).tourSession.startNavigation(force = true) }
        waitUntil("Navigate (recording started)", 20_000) { mode() == AppMode.NAVIGATE }
        pause(1_000, "the tour's first state")
        var tourId = -1L
        scenario.onActivity { tourId = vm(it).recState.value!!.tourId }
        repeat(2) {
            device.pressBack()
            pause(1_500, "proving that Back does not leave Navigate")
            assertEquals("still in Navigate", AppMode.NAVIGATE, mode())
            assertEquals("the app is still in front", androidx.lifecycle.Lifecycle.State.RESUMED, scenario.state)
        }
        val db = TourDb.get(InstrumentationRegistry.getInstrumentation().targetContext)
        assertEquals("the tour records on", "active", db.getTour(tourId)?.state)
        assertTrue("the recording service still runs", com.onpath.app.recording.RecordingService.state.value != null)
        val trace = traced()
        assertTrue(trace.any { it.startsWith("Back in Navigate while recording: stays in the app") })
    }

    /**
     * Owner 2026-11-06: the tour's ONE bottom bar – with the lock off (with the lock on the same, held): "Pause |
     * Planen"; ending only out of a pause ("Weiter · Beenden · ✎"); "Beenden" asks first (the end sheet).
     */
    /**
     * Owner 2026-11-07: Navigate's ⚙ opens the settings in the new look "on the way" – the Navigation page first – and
     * Android's back returns to Navigate with the tour still recording (the app stays in front, no switch to Plan).
     */
    @Test fun navigateGearOpensSettingsOnTheWayAndBackReturns() {
        var before: com.onpath.app.data.AppSettings? = null
        scenario.onActivity { before = vm(it).settingsSlice.settings; vm(it).settingsSlice.updateSettings(vm(it).settingsSlice.settings.copy(navHoldMs = 0)) }
        try {
            startPlanWithTwoPoints()
            routeSettled()
            scenario.onActivity { vm(it).tourSession.startNavigation(force = true) }
            waitUntil("Navigate (recording started)", 20_000) { mode() == AppMode.NAVIGATE }
            // the battery nearly empty minutes after the start (Chriss 2026-12-30, R-10): said at once and it saves by itself; an answer or a
            // broken reading never touches the recording. Before the switch below: off by hand holds for the tour.
            // The reading goes straight to the watcher: a real level ≤ 20 % crashes the emulator's SystemUI
            waitUntil("the tour follows the route", 20_000) { com.onpath.app.recording.RecordingService.state.value?.nav != null }
            // the test stands in the middle of its route: that question comes first and stays until answered – one box at a time,
            // the battery's waits behind it
            val join = Txt.s(Res.string.nav_mid_join)
            findFresh(By.text(join), 10_000)?.let { it.click(); assertTrue("„$join“ answers the question", goneFresh(By.text(join), 10_000)) }
            val watch = com.onpath.app.recording.BatteryWatch
            val tourId = com.onpath.app.recording.RecordingService.state.value!!.tourId
            fun battery(level: Int) = android.content.Intent().putExtra(android.os.BatteryManager.EXTRA_LEVEL, level).putExtra(android.os.BatteryManager.EXTRA_SCALE, 100)
            try {
                sh("dumpsys battery unplug") // the emulator charges: its own readings would end the warning
                waitUntil("the emulator's battery no longer charges", 10_000) { watch.now.value.let { it.tourId == tourId && it.level != null && !it.charging } }
                scenario.onActivity { watch.read(battery(8), tourId) }
                waitUntil("the battery warning, saving on", 10_000) { watch.question.value?.let { it.tourId == tourId && it.level == 8 && it.saving } == true && watch.saveMark.value == tourId }
                val notes = InstrumentationRegistry.getInstrumentation().targetContext.getSystemService(android.app.NotificationManager::class.java)
                waitUntil("its notification", 10_000) { notes.activeNotifications.any { it.id == com.onpath.app.recording.BatteryNote.ID } }
                // no button on it: a press in the pocket does not end the saving (Chriss 2026-12-30); „Sparen ausschalten“ is in the box
                assertEquals(0, notes.activeNotifications.first { it.id == com.onpath.app.recording.BatteryNote.ID }.notification.actions?.size ?: 0)
                // held like the bar's buttons (Chriss 2026-12-30): a short tap on either changes nothing and says so, a hold on „Sparen ausschalten“ switches off
                scenario.onActivity { vm(it).settingsSlice.updateSettings(vm(it).settingsSlice.settings.copy(navHoldMs = 1_000)) }
                val offWord = Txt.s(Res.string.nav_battery_save_off)
                for (word in listOf(offWord, Txt.s(Res.string.common_ok))) {
                    val hint = By.text(Txt.s(Res.string.nav_hold_hint))
                    assertTrue("no hint at rest", goneFresh(hint, 5_000))
                    var hintSeen: androidx.test.uiautomator.UiObject2? = null
                    for (attempt in 1..3) { // as on the bar: a tap can land before a new box takes touches
                        val button = findFresh(By.desc(word), 10_000)
                        assertNotNull("„$word“ in the box, to hold – ${seenDescriptions()}", button)
                        quickTap(button)
                        hintSeen = findFresh(hint, 3_000)
                        if (hintSeen != null) break
                    }
                    assertNotNull("the hint after a short tap on „$word“", hintSeen)
                    assertTrue("a short tap on „$word“ changes nothing", watch.saveMark.value == tourId && watch.question.value != null)
                }
                holdButton(offWord, ms = 2_500)
                waitUntil("saving off, the warning answered", 10_000) { watch.saveMark.value == null && watch.question.value == null }
                scenario.onActivity {
                    watch.answer(tourId, saveOff = true)
                    watch.read(object : android.content.Intent() { override fun getIntExtra(name: String?, defaultValue: Int): Int = throw IllegalStateException("broken battery reading (test)") }, tourId)
                    watch.read(battery(7), tourId)
                }
                waitUntil("the notification goes with the answer", 10_000) { notes.activeNotifications.none { it.id == com.onpath.app.recording.BatteryNote.ID } }
                assertTrue("said once, saving stays off", watch.question.value == null && watch.saveMark.value == null)
                assertTrue("the tour records on", recording() && com.onpath.app.recording.RecordingService.state.value?.let { it.tourId == tourId && !it.saveFailed } == true)
            } finally {
                sh("dumpsys battery reset")
                scenario.onActivity { vm(it).settingsSlice.updateSettings(vm(it).settingsSlice.settings.copy(navHoldMs = 0)) }
            }
            // „Akku sparen“ for this tour (Chriss 2026-11-28): the pill under the card, a tap on the pill opens ⚙
            val pill = Txt.s(Res.string.nav_battery_saving)
            assertTrue("no pill before saving is on", goneFresh(By.text(pill), 2_000))
            try {
                scenario.onActivity { com.onpath.app.recording.BatteryWatch.setSaving(true) }
                val shown = findFresh(By.text(pill), 10_000)
                assertNotNull("„Akku sparen an“ under the card", shown)
                shown!!.click()
                var open = false
                waitUntil("the pill's tap opens ⚙ on the way", 10_000) { scenario.onActivity { open = vm(it).settingsSlice.showSettings && vm(it).settingsSlice.settingsOnTheWay }; open }
                device.pressBack()
                waitUntil("settings closed", 5_000) { var s = true; scenario.onActivity { s = vm(it).settingsSlice.showSettings }; !s }
            } finally {
                scenario.onActivity { com.onpath.app.recording.BatteryWatch.setSaving(false) }
            }
            assertTrue("the pill goes with the switch", goneFresh(By.text(pill), 10_000))
            val gear = findFresh(By.desc(Txt.s(Res.string.nav_settings_cd)), 10_000)
            assertNotNull("⚙ in Navigate's map controls", gear)
            gear!!.click()
            assertNotNull("the Navigation page's first group", findFresh(By.text(Txt.s(Res.string.settings_group_along_route)), 10_000))
            var onTheWay = false
            scenario.onActivity { onTheWay = vm(it).settingsSlice.showSettings && vm(it).settingsSlice.settingsOnTheWay }
            assertTrue("settings on the way", onTheWay)
            assertTrue("the tour records on", recording())
            device.pressBack()
            waitUntil("settings closed", 5_000) { var s = true; scenario.onActivity { s = vm(it).settingsSlice.showSettings }; !s }
            assertTrue("back in Navigate", mode() == AppMode.NAVIGATE)
            assertEquals("the app is still in front", androidx.lifecycle.Lifecycle.State.RESUMED, scenario.state)
            assertTrue("still recording", recording())
        } finally {
            scenario.onActivity { vm(it).settingsSlice.updateSettings(before!!) }
        }
    }

    @Test fun lockOffPauseThenEndOpensTheEndSheet() {
        var before: com.onpath.app.data.AppSettings? = null
        scenario.onActivity { before = vm(it).settingsSlice.settings; vm(it).settingsSlice.updateSettings(vm(it).settingsSlice.settings.copy(navHoldMs = 0)) }
        try {
            startPlanWithTwoPoints()
            routeSettled()
            scenario.onActivity { vm(it).tourSession.startNavigation(force = true) }
            waitUntil("Navigate (recording started)", 20_000) { mode() == AppMode.NAVIGATE }
            assertNotNull("Anhalten at the bottom, no slider", findFresh(By.text(Txt.s(Res.string.nav_action_pause)), 10_000))
            assertTrue("no Tour beenden before a stop", goneFresh(By.text(Txt.s(Res.string.nav_end_tour)), 2_000))
            clickText(Txt.s(Res.string.nav_action_pause))
            waitUntil("paused", 10_000) { com.onpath.app.recording.RecordingService.state.value?.paused == true }
            assertNotNull("Weiter at the bottom", findFresh(By.text(Txt.s(Res.string.common_resume)), 5_000))
            // the stopped head in the status card (owner 2026-11-07, "Anhalten" variant 5): "Angehalten seit 14:32" – or
            // "Angehalten" over "seit 14:32" at large font (no calm line under it since owner 2026-11-18).
            assertNotNull("the stopped head in the card",
                findFresh(By.textStartsWith(Txt.s(Res.string.nav_status_paused)), 5_000))
            clickText(Txt.s(Res.string.nav_end_tour))
            assertNotNull("the end sheet", findFresh(By.text(Txt.s(Res.string.nav_end_tour_title)), 10_000))
            assertTrue("asking does not end the tour", recording())
        } finally {
            scenario.onActivity { vm(it).settingsSlice.updateSettings(before!!) }
        }
    }

    /**
     * Owner 2026-11-06 22:20 (variant A): locked, the same bar's buttons fire only when held – a short tap does
     * nothing but show "Gedrückt halten"; held Pause pauses, held Beenden opens the end sheet (asks first).
     */
    @Test fun lockOnHoldPauseThenHoldEnd() {
        var before: com.onpath.app.data.AppSettings? = null
        // the longest hold (2 s). The short taps that "fired the hold" on GitHub (2026-11-07, runs 42361613981,
        // 42362929806, 42363890364: "Pause on the locked bar (short tap 2)") were an app bug, not the tap: CI runs with
        // animations off and the band was a tween, full on its first frame – "Held button fired" 50 ms after a 21 ms tap.
        // The band now fills by the frame clock (HoldRule.fill, HoldFillTest); this test runs with animations off on CI.
        val holdMs = com.onpath.app.data.HoldSetting.MAX_MS
        UnlockWindow.openMsForTests = 1_500 // the 10 s unlock window, short – no test waits 10 s
        scenario.onActivity { before = vm(it).settingsSlice.settings; vm(it).settingsSlice.updateSettings(vm(it).settingsSlice.settings.copy(navHoldMs = holdMs)) }
        try {
            startPlanWithTwoPoints()
            routeSettled()
            scenario.onActivity { vm(it).tourSession.startNavigation(force = true) }
            waitUntil("Navigate (recording started)", 20_000) { mode() == AppMode.NAVIGATE }
            val pause = findFresh(By.desc(Txt.s(Res.string.nav_action_pause)), 10_000)
            assertNotNull("locked: Anhalten at the bottom, no slider", pause)
            // owner 2026-11-07 09:30: nothing over the light buttons at rest – the hint only after a short tap
            assertTrue("no hint at rest", goneFresh(By.text(Txt.s(Res.string.nav_hold_hint)), 2_000))
            // a short tap: the band starts and falls back. Right after the switch to Navigate (a janky first frame on the
            // emulator, GitHub run 2026-11-06 22:46) a tap can land before the bar takes touches – tap again then; a short
            // tap never acts, so a second one is harmless
            var hintSeen: androidx.test.uiautomator.UiObject2? = null
            for (attempt in 1..3) {
                // the bar can be redrawn between the find and the click: find it again each time, never `!!`
                val button = findFresh(By.desc(Txt.s(Res.string.nav_action_pause)), 5_000)
                assertNotNull("Anhalten on the locked bar (short tap $attempt)", button)
                quickTap(button) // a real short tap – UiAutomator's click() became a hold on a loaded CI emulator
                hintSeen = findFresh(By.text(Txt.s(Res.string.nav_hold_hint)), 3_000)
                if (hintSeen != null) break
            }
            assertNotNull("a short tap shows the hint", hintSeen)
            pause(1_500, "proving that a short tap does not pause")
            assertTrue("a short tap does not pause", com.onpath.app.recording.RecordingService.state.value?.paused != true)
            holdButton(Txt.s(Res.string.nav_action_pause), ms = holdMs + 1_000)
            waitUntil("paused", 10_000) { com.onpath.app.recording.RecordingService.state.value?.paused == true }
            assertNotNull("the stopped head in the card",
                findFresh(By.textStartsWith(Txt.s(Res.string.nav_status_paused)), 5_000))
            // the unlock window (owner 2026-11-08, 10 s; here 1.5 s) is over: the bar is locked again. Checked by its look,
            // not by another tap: a held button carries its word as a description, an open one as plain text
            val end = Txt.s(Res.string.nav_end_tour)
            val resumeWord = Txt.s(Res.string.common_resume)
            waitUntil("locked again after the window: Tour beenden and Weiter are held buttons", UnlockWindow.openMs + 10_000) {
                findFresh(By.desc(end), 500) != null && findFresh(By.text(end), 500) == null &&
                    findFresh(By.desc(resumeWord), 500) != null && findFresh(By.text(resumeWord), 500) == null
            }
            // outside the window a tap on Weiter does nothing but show the hint (pale = hold)
            var resumeHint: androidx.test.uiautomator.UiObject2? = null
            for (attempt in 1..3) {
                val resume = findFresh(By.desc(resumeWord), 5_000)
                assertNotNull("Weiter is a held button outside the window (short tap $attempt)", resume)
                quickTap(resume) // a real short tap – UiAutomator's click() became a hold on a loaded CI emulator
                resumeHint = findFresh(By.text(Txt.s(Res.string.nav_hold_hint)), 3_000)
                if (resumeHint != null) break
            }
            assertNotNull("a short tap on Weiter outside the window shows the hint", resumeHint)
            pause(1_000, "proving that a short tap does not resume")
            assertTrue("a short tap on Weiter outside the window does not resume", com.onpath.app.recording.RecordingService.state.value?.paused == true)
            holdButton(Txt.s(Res.string.nav_end_tour), ms = holdMs + 1_000)
            assertNotNull("the end sheet", findFresh(By.text(Txt.s(Res.string.nav_end_tour_title)), 10_000))
            assertTrue("asking does not end the tour", recording())
        } finally {
            UnlockWindow.openMsForTests = null
            scenario.onActivity { vm(it).settingsSlice.updateSettings(before!!) }
        }
    }

    /**
     * Owner 2026-11-07 09:05 ("nur einmal entriegeln") and 2026-11-08 ("pale = hold, strong = tap", one rule everywhere):
     * one held Anhalten opens the bar – Weiter then resumes on a plain tap and the moving bar is locked at once; Planen on a
     * tap goes to Plan and "Weiter geht's" comes back locked; a held Weiter resumes and locks too; Beenden on a plain tap in
     * the window opens the end sheet, which still asks.
     */
    @Test fun lockOnOneHoldOpensTheBarWeiterOnATapLocksAgain() {
        var before: com.onpath.app.data.AppSettings? = null
        val holdMs = com.onpath.app.data.HoldSetting.MAX_MS // see lockOnHoldPauseThenHoldEnd (a short tap on Weiter resumed: HoldFillTest)
        // the window long: this test checks what ONE hold opens, not the window's length (SheetAndLockRulesTest) – a loaded
        // GitHub emulator took 13 s from the fired hold to the next step (run 42363890364)
        UnlockWindow.openMsForTests = 60_000
        scenario.onActivity { before = vm(it).settingsSlice.settings; vm(it).settingsSlice.updateSettings(vm(it).settingsSlice.settings.copy(navHoldMs = holdMs)) }
        val pauseWord = Txt.s(Res.string.nav_action_pause)
        val resumeWord = Txt.s(Res.string.common_resume)
        val endWord = Txt.s(Res.string.nav_end_tour)
        val planWord = Txt.s(Res.string.nav_change_plan)
        fun paused() = com.onpath.app.recording.RecordingService.state.value?.paused == true
        // a held (pale) button carries its word as a description, a tap (strong) one as plain text
        fun lockedLook(word: String) = findFresh(By.desc(word), 500) != null && findFresh(By.text(word), 500) == null
        try {
            startPlanWithTwoPoints()
            routeSettled()
            scenario.onActivity { vm(it).tourSession.startNavigation(force = true) }
            waitUntil("Navigate (recording started)", 20_000) { mode() == AppMode.NAVIGATE }
            assertNotNull("locked: Anhalten at the bottom", findFresh(By.desc(pauseWord), 10_000))
            // 1 held Anhalten → stopped, the bar open: Weiter is a plain button – a tap resumes
            holdButton(pauseWord, ms = holdMs + 1_000)
            waitUntil("paused", 10_000) { paused() }
            assertNotNull("Weiter is a plain (strong) button in the window", findFresh(By.text(resumeWord), 5_000))
            clickText(resumeWord)
            waitUntil("resumed by a tap on Weiter in the window", 10_000) { !paused() }
            waitUntil("locked at once after Weiter: Anhalten is a held button", 5_000) { lockedLook(pauseWord) }
            // 2 the pause has no Planen any more (owner 2026-11-26): a held Planen goes to Plan; back with "Weiter geht's"
            // the bar is locked
            holdButton(planWord, ms = holdMs + 1_000)
            waitUntil("Plan", 10_000) { mode() == AppMode.PLAN }
            scenario.onActivity { vm(it).tourSession.continueNavigation(force = true) }
            waitUntil("back in Navigate", 10_000) { mode() == AppMode.NAVIGATE }
            waitUntil("back from Plan the bar is locked: Anhalten and Planen held", 5_000) {
                lockedLook(pauseWord) && lockedLook(planWord)
            }
            // 3 held Anhalten, Weiter in the window resumes and leaves the moving bar locked too
            holdButton(pauseWord, ms = holdMs + 1_000)
            waitUntil("paused for step 3", 10_000) { paused() }
            assertNull("the pause has no Planen (owner 2026-11-26)", findFresh(By.text(planWord), 1_000))
            clickText(resumeWord)
            waitUntil("resumed by Weiter", 10_000) { !paused() }
            waitUntil("locked after a held Weiter: Anhalten is a held button", 5_000) { lockedLook(pauseWord) }
            // 4 held Anhalten → Beenden is a plain button in the window – a tap, no hold
            holdButton(pauseWord, ms = holdMs + 1_000)
            waitUntil("paused once more", 10_000) { paused() }
            clickText(endWord)
            assertNotNull("the end sheet after a plain tap", findFresh(By.text(Txt.s(Res.string.nav_end_tour_title)), 10_000))
            assertTrue("asking does not end the tour", recording())
        } finally {
            UnlockWindow.openMsForTests = null
            scenario.onActivity { vm(it).settingsSlice.updateSettings(before!!) }
        }
    }

    /**
     * Field bug (owner, Pixel 2026-11-06 21:18, "es gibt keinen Punkt 1 mehr"): during a tour the one-point rule (#39)
     * rebuilt position → point after every delete – deleting point 2 of "position → point" over and over never emptied
     * the plan, and a goal 11 m away gave "Punkt 1 → 2: kein Weg gefunden". Now: deleting the goal of the rule's own
     * "position → point" empties the plan (guidance ends, the recording goes on).
     */
    @Test fun deletingTheGoalAgainAfterOnePointLeftEmptiesThePlan() {
        // the field: "Start here" where I stand, a goal far off; on the way point 2 is deleted in the Points list
        val start = GeoPoint(lat, lon)
        val goal = GeoPoint(lat + 0.0050, lon + 0.0030)    // ~640 m away
        scenario.onActivity { vm(it).placeAdd.addPoint(start); vm(it).placeAdd.addPoint(goal) }
        waitUntil("two points", 10_000) { waypointCount() == 2 }
        routeSettled()
        scenario.onActivity { vm(it).tourSession.startNavigation(force = true) }
        waitUntil("Navigate (recording started)", 20_000) { mode() == AppMode.NAVIGATE }
        waitUntil("the route is followed", 20_000) { guided() }
        scenario.onActivity { vm(it).tourSession.switchToPlan() }
        waitUntil("back in Plan", 10_000) { mode() == AppMode.PLAN }
        val plan = waypointList()
        scenario.onActivity { vm(it).planEdit.deletePointFromList(1) }
        // the point left is where I stand: no "position → point" (that looped: delete point 2, it came back, again …)
        waitUntil("the plan is empty", 15_000) { waypointCount() == 0 }
        waitUntil("no route followed any more", 15_000) { !guided() }
        assertTrue("the recording goes on", recording())
        scenario.onActivity { vm(it).planEdit.undoStep() }
        waitUntil("Undo: both points back", 10_000) { waypointList() == plan }
    }

    /** The same field bug, other side: the one point left is right at the position (11 m) – no "position → point". */
    @Test fun onePointLeftRightHereEmptiesThePlan() {
        val start = GeoPoint(lat + 0.0030, lon - 0.0020)   // ~380 m away
        val near = GeoPoint(lat + 0.0001, lon)             // ~11 m away
        scenario.onActivity { vm(it).placeAdd.addPoint(start); vm(it).placeAdd.addPoint(near) }
        waitUntil("two points", 10_000) { waypointCount() == 2 }
        routeSettled()
        scenario.onActivity { vm(it).tourSession.startNavigation(force = true) }
        waitUntil("Navigate (recording started)", 20_000) { mode() == AppMode.NAVIGATE }
        waitUntil("the route is followed", 20_000) { guided() }
        scenario.onActivity { vm(it).tourSession.switchToPlan() }
        waitUntil("back in Plan", 10_000) { mode() == AppMode.PLAN }
        val plan = waypointList()
        scenario.onActivity { vm(it).planEdit.deletePointFromList(0) }
        waitUntil("the plan is empty (the point left is where I stand)", 15_000) { waypointCount() == 0 }
        waitUntil("no route followed any more", 15_000) { !guided() }
        assertTrue("the recording goes on", recording())
        scenario.onActivity { vm(it).planEdit.undoStep() }
        waitUntil("Undo: both points back", 10_000) { waypointList() == plan }
    }

    /**
     * Found by PlanFlowPropertyTest (audit 2026-11-07): Undo during a tour back to one point right where I stand left the
     * old 2-point line followed. Undo never empties the plan – the point stays – but the guidance ends (the recording
     * goes on); Redo brings the goal back and the tour follows it again.
     */
    @Test fun undoDuringATourBackToOnePointHereEndsTheGuidance() {
        val near = GeoPoint(lat + 0.0001, lon)             // ~11 m away
        val goal = GeoPoint(lat + 0.0050, lon + 0.0030)    // ~640 m away
        scenario.onActivity { vm(it).placeAdd.addPoint(near); vm(it).placeAdd.addPoint(goal) }
        waitUntil("two points", 10_000) { waypointCount() == 2 }
        routeSettled()
        scenario.onActivity { vm(it).tourSession.startNavigation(force = true) }
        waitUntil("Navigate (recording started)", 20_000) { mode() == AppMode.NAVIGATE }
        waitUntil("the route is followed", 20_000) { guided() }
        scenario.onActivity { vm(it).tourSession.switchToPlan() }
        waitUntil("back in Plan", 10_000) { mode() == AppMode.PLAN }
        val plan = waypointList()
        scenario.onActivity { vm(it).planEdit.undoStep() }
        waitUntil("Undo: the one point stays (Undo never empties)", 10_000) { waypointCount() == 1 }
        waitUntil("no route followed any more (not the old line)", 15_000) { !guided() }
        assertTrue("the recording goes on", recording())
        scenario.onActivity { vm(it).planEdit.redoStep() }
        waitUntil("Redo: both points back", 10_000) { waypointList() == plan }
        waitUntil("the tour follows the plan again", 20_000) { guided() }
    }

    /**
     * Owner 2026-11-06 23:42: Navigate's top card keeps its chevron but opens / closes like the plan sheet – a tap
     * anywhere on the card (not the chevron) toggles it, pushing it up closes it, pulling it down opens it.
     */
    @Test fun theNavigateCardOpensByATapAndClosesByADragUp() {
        startPlanWithTwoPoints()
        routeSettled()
        scenario.onActivity { vm(it).tourSession.startNavigation(force = true) }
        waitUntil("Navigate (recording started)", 20_000) { mode() == AppMode.NAVIGATE }
        val chevron = findFresh(By.desc(Txt.s(Res.string.nav_profile_show)), 10_000)
        assertNotNull("the card with its chevron (closed)", chevron)
        val b = chevron!!.visibleBounds
        // a point on the card's head, well left of the chevron (the time / distance text – no button of its own)
        val x = (b.left - b.width() * 3).coerceAtLeast(b.width())
        val y = b.centerY()
        device.click(x, y)
        assertNotNull("a tap on the card opens it", findFresh(By.desc(Txt.s(Res.string.nav_profile_hide)), 5_000))
        device.swipe(x, y, x, y - b.height() * 4, 25)
        assertNotNull("pushing it up closes it", findFresh(By.desc(Txt.s(Res.string.nav_profile_show)), 5_000))
        device.swipe(x, y, x, y + b.height() * 4, 25)
        assertNotNull("pulling it down opens it", findFresh(By.desc(Txt.s(Res.string.nav_profile_hide)), 5_000))
        assertEquals("a drag on the card is no map gesture: still Navigate", AppMode.NAVIGATE, mode())
    }

    /**
     * Owner field 2026-11-07 (tour 221, on foot, voice on: "Abseits der Route" was said, no message on the phone; four
     * questions in 2½ minutes, two of them silent): leaving the route is two steps, both on screen and said.
     * Walk the plan's line, then away from it: step 1 – the amber "Off route" card on Navigate and the voice sentence
     * ("To say: …" in the event log), or – the phone has no voice, as GitHub's emulator – the off-route vibration
     * ("Off route told by vibration", never silent: GuidanceGate.offRouteCue); step 2 – the question with "New
     * route" under the card, which stays; back on the line the card goes.
     */
    @Test fun leavingTheRouteShowsAndSaysBothStepsAndTheCardGoesBackOnTheRoute() {
        walking = false
        pause(800, "the walker thread stops feeding")
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        // as on a fresh phone: the test sentence was never confirmed (Chriss 2026-11-29, VoiceReady)
        com.onpath.app.data.Prefs(ctx).voiceHeard = com.onpath.app.setup.Felt.UNKNOWN
        scenario.onActivity {
            vm(it).settingsSlice.updateSettings(vm(it).settingsSlice.settings.copy(junctionGuide = com.onpath.app.data.JunctionGuide.VOICE,
                offRouteWarning = true, offRouteM = 40))
            vm(it).planRoute.selectActivity(Activity.HIKE)
        }
        val a = GeoPoint(lat, lon)
        scenario.onActivity { vm(it).placeAdd.addPoint(a); vm(it).placeAdd.addPoint(GeoPoint(lat + 0.0005, lon + 0.009)) }
        waitUntil("two points", 10_000) { waypointCount() == 2 }
        waitUntil("the plan routed", 60_000) { var ok = false; scenario.onActivity { ok = !vm(it).planRun.routing && vm(it).route != null }; ok }
        scenario.onActivity { vm(it).tourSession.startNavigation(force = true) }
        waitUntil("Navigate (recording started)", 20_000) { mode() == AppMode.NAVIGATE }
        waitUntil("the route is followed", 20_000) { guided() }
        val line = navState()!!.line
        val cum = com.onpath.app.data.Geo.cumulative(line)
        val along = line.filterIndexed { i, _ -> cum[i] <= 150.0 }
        val turnAt = along.last()
        // a walker (2.5 m per half second) along the first 150 m, then 400 m straight north, away from the line
        path = densify(listOf(GeoPoint(lat, lon)) + along + GeoPoint(turnAt.lat + 0.0036, turnAt.lon), 2.5)
        driving = true
        val driver = thread(isDaemon = true) {
            var i = 0
            var mine = path
            while (driving) {
                if (path !== mine) { mine = path; i = 0 }
                if (i < mine.size) { lat = mine[i].lat; lon = mine[i].lon; i++ }
                fix(); pause(500, "driver thread: one fix per 0.5 s")
            }
        }
        val offRoute = Txt.s(Res.string.nav_off_route)
        // the card is one node for a screen reader: "Off route. 120 m north (direct)"
        val card = By.desc(java.util.regex.Pattern.compile("^" + java.util.regex.Pattern.quote(offRoute) + "(\\. .*)?$",
            java.util.regex.Pattern.DOTALL))
        try {
            waitUntil("on the route", 30_000) { navState()?.shownAlongM != null }
            waitUntil("off the route confirmed", 150_000) { com.onpath.app.navigation.OffRouteSteps.card(navState()?.prompt) }
            // step 1: the amber card and the voice sentence
            assertNotNull("step 1: the \"$offRoute\" card on Navigate", findFresh(card, 10_000))
            // (a voice whose engine stayed silent for 3 s on this tour is none either: "voice FAILED", Speaker.silent – GitHub 2026-12-14)
            // told either – or: said with a voice, vibrated without one (GitHub's emulator has no voice – 2d06b5e6: a
            // voiceless tour vibrates; E2E 2026-11-07 waited for a sentence that is never said there)
            // the sentence is the plain one or carries the side and the metres ("… Die Route liegt rechts, 40 Meter."):
            // both start alike; what follows is exactly one of the two (the side sentence of any side, a number, a unit)
            val plain = com.onpath.app.navigation.VoiceText.of(com.onpath.app.navigation.Phrase.OffRoute())
            val first = plain.substringBefore('.') + "."
            val said = "To say: $first"
            val sideHeads = com.onpath.app.navigation.RouteSide.values().map {
                com.onpath.app.navigation.VoiceText.of(com.onpath.app.navigation.Phrase.OffRoute(it, 40.0)).substringAfter("$first ").substringBefore("40")
            }
            fun validRest(rest: String) = rest == plain.substringAfter("$first ") ||
                sideHeads.any { h -> rest.startsWith(h) && Regex("[0-9.,]+ \\D+\\.").matches(rest.removePrefix(h)) }
            val buzz = com.onpath.app.recording.GuidanceGate.OFF_ROUTE_VIBRATED
            fun saidNow() = com.onpath.app.debug.Problems.events().any { it.area == "voice" && it.message.startsWith("$said ") && validRest(it.message.removePrefix("$said ")) }
            fun vibratedNow() = com.onpath.app.debug.Problems.events().firstOrNull { it.area == "navigation" && it.message.startsWith(buzz) }
            waitUntil("step 1 told: \"$said\" with a voice, \"$buzz\" without", 10_000) { saidNow() || vibratedNow() != null }
            val vibrated = vibratedNow()
            if (vibrated != null) {
                assertFalse("vibrated only when the phone has no voice: ${vibrated.message}", vibrated.message.contains("voice READY"))
                assertFalse("not said and vibrated: ${vibrated.message}", saidNow())
            }
            // step 2: the question under the card, which stays
            waitUntil("step 2: the question", 60_000) { navState()?.prompt is com.onpath.app.navigation.NavPrompt.Question }
            assertNotNull("\"${com.onpath.app.navigation.NavText.TAKE}\" in the box",
                findFresh(By.text(com.onpath.app.navigation.NavText.TAKE), 10_000))
            assertNotNull("the card stays with the question", findFresh(card, 5_000))
            shot("off-route-two-steps")
            // the same question as a notification: quiet while the app is on screen (its box asks), a heads-up when it is not,
            // and quiet again when the user comes back (owner 2026-10-31: no double question)
            val nm = ctx.getSystemService(android.app.NotificationManager::class.java)
            fun alertChannel() = nm.activeNotifications.firstOrNull { it.id == com.onpath.app.recording.RecordingService.ALERT_ID }?.notification?.channelId
            waitUntil("the question's notification is on the quiet channel while the app is on screen", 20_000, { "channel ${alertChannel()}" }) {
                alertChannel() == com.onpath.app.recording.TourChannels.NAVIGATION }
            device.pressHome()
            waitUntil("the question's notification is a heads-up while the app is not on screen", 30_000, { "channel ${alertChannel()}" }) {
                alertChannel() == com.onpath.app.recording.TourChannels.QUESTION }
            ctx.startActivity(ctx.packageManager.getLaunchIntentForPackage(ctx.packageName)!!.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
            waitUntil("back on screen the notification is quiet again", 30_000, { "channel ${alertChannel()}" }) {
                alertChannel() == com.onpath.app.recording.TourChannels.NAVIGATION }
            val trace = traced()
            assertTrue("both steps traced: ${trace.take(20)}", trace.any { it.startsWith("Navigate: off the route (step 1) + question") })
            // back onto the line and along it: the card goes
            path = densify(listOf(GeoPoint(lat, lon), turnAt) + line.filterIndexed { i, _ -> cum[i] in 150.0..450.0 }, 2.5)
            waitUntil("back on the route: nothing open", 240_000) { navState()?.prompt == null }
            assertTrue("the card is gone", device.wait(Until.gone(card), 10_000))
        } finally {
            driving = false
            driver.join(2_000)
        }
    }

    @Volatile private var path: List<GeoPoint> = emptyList()
    @Volatile private var driving = false

    private fun navState(): com.onpath.app.navigation.NavState? {
        var n: com.onpath.app.navigation.NavState? = null
        scenario.onActivity { n = vm(it).recState.value?.nav }
        return n
    }

    /** [pts] with a point every [stepM] metres (the walker's half-second steps). */
    private fun densify(pts: List<GeoPoint>, stepM: Double): List<GeoPoint> {
        val out = ArrayList<GeoPoint>()
        for (k in 0 until pts.size - 1) {
            val a = pts[k]; val b = pts[k + 1]
            val n = maxOf(1, (com.onpath.app.data.Geo.distance(a, b) / stepM).toInt())
            for (j in 0 until n) out += GeoPoint(a.lat + (b.lat - a.lat) * j / n, a.lon + (b.lon - a.lon) * j / n)
        }
        out += pts.last()
        return out
    }

    private fun waypointList(): List<GeoPoint> { var l: List<GeoPoint> = emptyList(); scenario.onActivity { l = vm(it).plan.points.toList() }; return l }
}
