package com.onpath.app.e2e

import android.content.Intent
import android.net.Uri
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.Until
import com.onpath.app.data.Geo
import com.onpath.app.data.Prefs
import com.onpath.app.data.TourDb
import com.onpath.app.data.TourKind
import com.onpath.app.debug.Problems
import com.onpath.app.gpx.GpxWaypoint
import com.onpath.app.gpx.TrackPoint
import com.onpath.app.navigation.NavPrompt
import com.onpath.app.navigation.NavState
import com.onpath.app.navigation.NavText
import com.onpath.app.plansync.PlanSync
import com.onpath.app.recording.DemoLocation
import com.onpath.app.recording.DemoPath
import com.onpath.app.routing.Activity
import com.onpath.app.routing.GeoPoint
import com.onpath.app.routing.PlanCode
import com.onpath.app.routing.RouteSummary
import com.onpath.app.routing.SharedPlan
import com.onpath.app.sync.PairCode
import com.onpath.app.sync.SyncFormat
import com.onpath.app.sync.SyncKeys
import com.onpath.app.sync.SyncLedger
import com.onpath.app.sync.SyncRound
import com.onpath.app.domain.AppMode
import com.onpath.app.ui.AppViewModel
import com.onpath.app.domain.RoutesTab
import com.onpath.strings.Res
import com.onpath.strings.Txt
import com.onpath.strings.common_cancel
import com.onpath.strings.common_delete
import com.onpath.strings.routes_overview_follow
import com.onpath.strings.routes_act_chip_desc
import com.onpath.strings.routes_act_all
import com.onpath.strings.common_ok
import com.onpath.strings.nav_status_paused
import com.onpath.strings.nav_arrived_title
import com.onpath.strings.nav_end_tour
import com.onpath.strings.nav_keep_recording
import com.onpath.strings.nav_action_pause
import com.onpath.strings.nav_activity_cd
import com.onpath.strings.nav_change_plan
import com.onpath.strings.plan_activity_chip_desc
import com.onpath.strings.nav_mid_lead
import com.onpath.strings.nav_end_tour_title
import com.onpath.strings.nav_save_recording
import com.onpath.strings.plan_pin_chip_desc
import com.onpath.strings.nav_route_back
import com.onpath.strings.nav_route_back_title
import com.onpath.strings.plan_start_here
import com.onpath.strings.plan_undo
import com.onpath.strings.plan_new_during_tour
import com.onpath.strings.routes_tag_new
import com.onpath.strings.routes_just_saved
import com.onpath.strings.routes_saved_open
import com.onpath.strings.routes_track_saved
import com.onpath.strings.sync_pair
import com.onpath.strings.sync_during_tour
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.FixMethodOrder
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.MethodSorters
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * The Release-Rundgang (owner 2026-10-31, docs/release-rundgang.md): a fixed list of real user flows, played in the
 * emulator before every release with the demo location (never real GPS) and the real routing data (E10_N45.rd5 in
 * /data/local/tmp – tools/ci/release_rundgang.sh and e2e.yml push it). One test = one flow, run in name order; every
 * step has one assertion and a screenshot (/sdcard/e2e → the report). Rule: every field bug the owner finds becomes one
 * more flow here.
 *
 * Bike (touring) in Meran: Theatre → station, ~1.4 km, five junction cues and the amber "pushing · steps" hint (checked
 * on the JVM with the real profiles).
 */
@OwnJob
@RunWith(AndroidJUnit4::class)
@FixMethodOrder(MethodSorters.NAME_ASCENDING)
class ReleaseRundgang : E2EBase() {
    private val ctx get() = InstrumentationRegistry.getInstrumentation().targetContext
    private val db get() = TourDb.get(ctx)
    private val started = System.currentTimeMillis()

    // ------------------------------------------------------------------------------------------------ flows

    /** 1 · Hold two points → the route appears with its difficulty badge and the hint line. */
    @Test fun flow01_planTwoPointsShowsRouteDifficultyAndHints() {
        launch { Prefs(ctx).activity = Activity.BIKE_TOURING; demoAt(THEATRE) }
        requireRealRouting()
        showOnMap(THEATRE, STATION)
        holdAt(THEATRE)
        clickText(Txt.s(Res.string.plan_start_here))
        waitUntil("hold → first point", 10_000) { waypointCount() == 1 }
        holdAt(STATION)
        waitUntil("hold → second point", 10_000) { waypointCount() == 2 }
        waitRouted()
        shot("1-route")
        val r = read { it.route!! }
        assertTrue("a route along the ways (${r.points.size} points)", r.points.size > 10)
        val badge = RouteSummary.rating(Activity.BIKE_TOURING, r.distanceM, r.ascentM, r.points).text
        assertNotNull("difficulty badge \"$badge\" shown", findFresh(By.text(badge), 10_000))
        val hint = read { it.planRoute.warningLineText() }
        assertNotNull("this route has a hint (pushing / steps)", hint)
        assertNotNull("hint line \"$hint\" shown", findFresh(By.text(hint!!), 10_000))
        shot("2-difficulty-and-hint")
    }

    /** 2 · Start the tour at the start → a junction cue on the way → "You have arrived." → Tour beenden → the start screen. */
    @Test fun flow02_tourAtTheStartJunctionCueThenArrival() {
        planned(THEATRE, STATION)
        val tourId = startTour()
        shot("1-navigate")
        rideRoute(factor = 5)
        waitUntil("a junction cue on the way", 180_000) { cues().isNotEmpty() }
        shot("2-after-junction-cue")
        waitUntil("the arrival question", 180_000) { read { it.tour.arrivalAsk } }
        assertNotNull("\"You have arrived\" shown", findFresh(By.text(Txt.s(Res.string.nav_arrived_title)), 10_000))
        shot("3-arrived")
        pause(com.onpath.app.domain.tour.EndSheetGuard.GUARD_MS, "the sheet ignores a press in its first half second")
        assertNotNull("Weiter aufzeichnen", findFresh(By.text(Txt.s(Res.string.nav_keep_recording)), 5_000))
        clickText(Txt.s(Res.string.nav_end_tour))
        waitUntil("tour saved", 30_000) { RecordingServiceState.idle() && db.getTour(tourId)?.state == "done" }
        waitUntil("back at the start (owner 2026-11-07)", 10_000) { read { it.plan.points.isEmpty() } }
        shot("4-saved")
    }

    /** 3a · Leave the route → the off-route question (FRAGE) → New route: the new line is followed. */
    @Test fun flow03a_offRouteQuestionNewRoute() {
        planned(THEATRE, STATION)
        startTour()
        val original = nav()!!.line
        leaveTheRoute(original)
        val q = waitQuestion()
        shot("1-off-route-question")
        clickText(NavText.TAKE)
        waitUntil("new route followed", 30_000) { nav()?.let { it.prompt == null && it.original != null && it.line != original } == true }
        shot("2-new-route")
        assertTrue("the new line starts near me", Geo.distance(nav()!!.line.first(), position()) < 150 + q.startOffM)
    }

    /** 3b · Leave the route → the off-route question → Keep original: the original stays, nothing re-routed. */
    @Test fun flow03b_offRouteQuestionKeepOriginal() {
        planned(THEATRE, STATION)
        startTour()
        val original = nav()!!.line
        leaveTheRoute(original)
        waitQuestion()
        shot("1-off-route-question")
        clickText(NavText.KEEP)
        waitUntil("original kept", 30_000) { nav()?.prompt == NavPrompt.Kept }
        assertEquals("the original line is still followed", original, nav()!!.line)
        shot("2-kept")
    }

    /**
     * 4 · Bug 02 (field 2026-10-31): start far from the route → Guide me → in Plan a hold near me becomes the new start
     * and the lead is redone → Undo → the lead is back exactly; no junction cue while far away.
     * Unit tests: FarStartTest.bug02*, WaypointInsertionTest.bug02*, FollowHistoryTest.bug02*, RoutingSpotTest.bug02*;
     * here the wiring: loadFollow → leadAgain, followAgain, wayThereFrom.
     */
    @Test fun flow04_farStartGuideMePlanEditUndoKeepsTheLead() {
        planned(THEATRE, STATION, at = FAR)
        startTour()
        waitUntil("far-start question", 60_000) { nav()?.prompt is NavPrompt.FarStart }
        shot("1-far-start")
        clickText(NavText.LEAD)
        waitUntil("led there (Guide me)", 90_000) { nav()?.let { it.session?.let { s -> s.lead && s.rerouted } == true && it.prompt == null } == true }
        val lead = nav()!!.line
        assertTrue("the lead starts here", Geo.distance(lead.first(), FAR) < 200)
        shot("2-led")
        requireUnlocked(LOCKED_PLAN)
        // Plan: a hold between here and the start → the new point 1, the lead redone to it
        scenario.onActivity { vm(it).tourSession.switchToPlan() }
        waitUntil("Plan during the tour", 10_000) { mode() == AppMode.PLAN }
        pause(2_000, "Plan's own camera move first")
        val near = GeoPoint(FAR.lat + (THEATRE.lat - FAR.lat) * 0.25, FAR.lon + (THEATRE.lon - FAR.lon) * 0.25)
        showOnMap(FAR, near)
        holdAt(near)
        waitUntil("hold → a point", 15_000) { waypointCount() == 3 }
        assertTrue("the held point is the new start", Geo.distance(read { it.plan.points[0] }, near) < 100)
        assertTrue("traced as the new start", traced("New point on the way there"))
        waitRouted()
        shot("3-new-start")
        scenario.onActivity { vm(it).tourSession.continueNavigation(force = true) }
        waitUntil("the lead is redone to the edited plan", 90_000) {
            traced("Plan edited on the way there") && nav()?.let { it.session?.rerouted == true && it.line != lead } == true
        }
        shot("4-lead-redone")
        // Undo → the led route exactly as before
        scenario.onActivity { vm(it).tourSession.switchToPlan() }
        waitUntil("Plan again", 10_000) { mode() == AppMode.PLAN }
        undo()
        waitUntil("Undo: two points", 10_000) { waypointCount() == 2 }
        scenario.onActivity { vm(it).tourSession.continueNavigation(force = true) }
        waitUntil("Undo: the lead is back", 60_000) { nav()?.line?.let { sameLine(it, lead) } == true }
        shot("5-lead-back")
        pause(20_000, "standing far away: never a junction cue")
        assertTrue("no junction cue while far away: ${cues()}", cues().isEmpty())
    }

    /** 5 · Round trip: delete its start from the map menu → the loop stays closed. */
    @Test fun flow05_roundTripDeleteStartFromMapMenuStaysClosed() {
        planned(THEATRE, STATION, NORTH)
        scenario.onActivity { vm(it).planEdit.roundTrip() }
        waitUntil("round trip: 4 points", 10_000) { waypointCount() == 4 }
        waitRouted()
        shot("1-round-trip")
        holdOnWaypoint(0)
        shot("2-menu")
        clickText(Txt.s(Res.string.common_delete))
        waitUntil("start deleted", 15_000) { waypointCount() == 3 }
        val pts = read { it.plan.points.toList() }
        assertEquals("the loop stays closed: $pts", pts.first(), pts.last())
        assertTrue(read { it.isRoundTrip() })
        waitRouted()
        shot("3-still-closed")
    }

    /**
     * 6 · During a tour, tap a saved route in My routes → followed at once, no question (owner 2026-11-06; was "Load route
     * …? You are on the way."): the same tour records on, it follows the loaded route, back in Navigate with "Neuer Plan –
     * deine Aufnahme läuft weiter".
     */
    @Test fun flow06_savedRouteDuringATourIsFollowedAtOnce() {
        planned(THEATRE, STATION)
        val tourId = startTour()
        val before = read { it.plan.points.toList() }
        val lineBefore = nav()!!.line
        val pts = listOf(GpxWaypoint(NORTH.lat, NORTH.lon, "Rundgang A"), GpxWaypoint(NORTH.lat + 0.004, NORTH.lon, "Rundgang B"))
        val name = "Rundgang saved route"
        val savedId = db.insertTour(TourKind.PLANNED, name, Activity.HIKE.name, 2, 450.0, 0.0, 0.0, 90.0,
            listOf(pts.map { TrackPoint(it.lat, it.lon) }), pts)
        try {
            requireUnlocked(LOCKED_PLAN)
            scenario.onActivity { vm(it).tourSession.switchToPlan() }
            waitUntil("Plan during the tour", 10_000) { mode() == AppMode.PLAN }
            scenario.onActivity { vm(it).routes.tab = RoutesTab.PLANNED; vm(it).routesGo.openRoutes() }
            // My routes opens on the planning activity (owner 2026-11-13) – during the tour the tour's (bike); the route is
            // a hike: "Alle" in the activity chip's menu shows it
            device.wait(Until.findObject(By.desc(Txt.s(Res.string.routes_act_chip_desc, Activity.BIKE_TOURING.chip))), 5_000)!!.click()
            clickText(Txt.s(Res.string.routes_act_all))
            clickText(name)
            // a row opens its overview first (owner 2026-11-07); during the tour its primary is "Folgen"
            clickText(Txt.s(Res.string.routes_overview_follow))
            waitUntil("the loaded route is the plan", 15_000) { read { it.plan.points.size == 2 && it.plan.points.first().lat == pts.first().lat } }
            waitUntil("back in Navigate", 10_000) { mode() == AppMode.NAVIGATE }
            assertNotNull("\"Neuer Plan\" line", findFresh(By.text(Txt.s(Res.string.plan_new_during_tour)), 5_000))
            shot("1-new-plan-line")
            assertTrue("the plan from before differs", before != read { it.plan.points.toList() })
            waitUntil("the tour follows the loaded route", 60_000) { nav()?.line?.let { it != lineBefore } == true }
            shot("2-following-the-loaded-route")
            assertEquals("the activity stays the tour's", Activity.BIKE_TOURING, read { it.planRoute.activity })
            assertEquals("the same tour records on", tourId, com.onpath.app.recording.RecordingService.state.value?.tourId)
        } finally {
            scenario.onActivity { vm(it).routes.open = false }
            db.deleteTour(savedId)
        }
    }

    /**
     * 7 · End the recording the Navigate way (owner 2026-11-01; 2026-11-06 one bottom bar, hold lock; 2026-11-07 one hold opens the bar): hold "Pause" → tap "Beenden"
     * (ending only out of a pause) → "Tour beenden?" → Tour speichern → it is listed in My routes → Touren.
     */
    @Test fun flow07_endTourSaveListedInDone() {
        planned(THEATRE, STATION)
        val tourId = startTour()
        rideRoute(factor = 5)
        waitUntil("some metres recorded", 60_000) { (com.onpath.app.recording.RecordingService.state.value?.distanceM ?: 0.0) > 100 }
        // locked (owner 2026-11-06, the hold lock): hold Pause – that one hold opens the bar for 20 s (owner 2026-11-07),
        // so Beenden is then a plain tap
        shot("0-bar-locked")
        requireUnlocked("the box „Tour gespeichert“ after the tour (the app leaves the lock screen when the tour ends)")
        holdButton(Txt.s(Res.string.nav_action_pause))
        assertNotNull("stopped: Tour beenden at the bottom, open", findFresh(By.text(Txt.s(Res.string.nav_end_tour)), 5_000))
        clickText(Txt.s(Res.string.nav_end_tour))
        assertNotNull("\"End recording?\"", findFresh(By.text(Txt.s(Res.string.nav_end_tour_title)), 10_000))
        shot("1-end-tour")
        // the sheet ignores a press in its first half second (field bug 2026-11-06 22:30, EndSheetGuard): a person looks first
        pause(com.onpath.app.domain.tour.EndSheetGuard.GUARD_MS, "the sheet ignores a press in its first half second (EndSheetGuard)")
        clickText(Txt.s(Res.string.nav_save_recording))
        waitUntil("tour saved", 30_000) { RecordingServiceState.idle() && db.getTour(tourId)?.state == "done" }
        assertNotNull("the box \"Tour gespeichert\"", findFresh(By.text(Txt.s(Res.string.routes_track_saved)), 10_000))
        // the automatic place name ("Demo · In Meran", RouteNamer since 3bb6ba43) comes in the background after the date
        // name: wait until it settled, and look for the name the tour has when the list shows it
        var name = db.getTour(tourId)!!.name
        val until = System.currentTimeMillis() + 15_000
        while (System.currentTimeMillis() < until) {
            pause(1_000, "poll interval while the tour name settles")
            val now = db.getTour(tourId)!!.name
            if (now == name && !now.removePrefix(DemoLocation.TOUR_PREFIX).startsWith("Tour ")) break
            name = now
        }
        // "In Meine Touren ›" opens My routes on Gemacht with the tour marked – not the tour on the map (field bug
        // 2026-11-06 22:30: a 0 m tour opened with "Als Plan übernehmen")
        scenario.onActivity { vm(it).routes.tab = RoutesTab.PLANNED } // the tab it must switch away from
        clickText(Txt.s(Res.string.routes_saved_open))
        waitUntil("My routes open on Gemacht", 10_000) { read { it.routes.open && it.routes.tab == RoutesTab.DONE && it.routesFlow.shown == null } }
        var listed = findFresh(By.text(name), 10_000)
        if (listed == null) { name = db.getTour(tourId)!!.name; listed = findFresh(By.text(name), 10_000) }
        assertNotNull("\"$name\" listed in Done", listed)
        assertNotNull("marked as just saved", findFresh(By.text(Txt.s(Res.string.routes_just_saved)), 5_000))
        shot("2-listed-in-done")
        scenario.onActivity { vm(it).routes.open = false }
    }

    /** 8 · Sync: paired with the "browser", a plan saved there arrives in My routes → Planned with the tag "New". */
    @Test fun flow08_browserPlanArrivesTaggedNew() {
        val mailbox = RundgangMailbox()
        PlanSync.mailboxForTests = { mailbox.box(it) }
        java.io.File(ctx.filesDir, com.onpath.app.plansync.SyncFiles.DIR).deleteRecursively()
        val secret = ByteArray(PairCode.SECRET_BYTES).also { java.security.SecureRandom().nextBytes(it) }
        val keys = SyncKeys(secret)
        val title = "Rundgang from the browser ${started % 10_000}"
        try {
            launch { demoAt(THEATRE) }
            // the phone's camera reads the browser's QR code: a pairing link opened in OnPath
            scenario.onActivity { a ->
                a.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(PairCode.link(com.onpath.app.routing.PlanLinks.LINK_BASE, secret))).setPackage(a.packageName)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
            assertNotNull("check digits ${keys.check} shown", findFresh(By.textContains(keys.check.take(3)), 10_000))
            shot("1-pair")
            clickText(Txt.s(Res.string.sync_pair))
            waitUntil("paired", 20_000) { read { it.sync.state.value.paired } }
            shot("2-paired")
            // the browser (the web planner runs the same Kotlin): saves a plan and syncs
            val browser = SyncLedger.empty()
            val web = SyncFormat.newDevice(ByteArray(8) { 7 })
            browser.save(SyncFormat.newId(ByteArray(16).also { java.security.SecureRandom().nextBytes(it) }),
                PlanCode.encode(SharedPlan(listOf(THEATRE, NORTH), Activity.HIKE, 2)), title, System.currentTimeMillis(), web)
            val n = java.util.concurrent.atomic.AtomicInteger()
            val out = SyncRound(keys, mailbox.box(keys), { ByteArray(12) { (n.incrementAndGet() and 0x7f).toByte() } }).run(browser)
            assertTrue("browser round: $out", out is SyncRound.Outcome.Done)
            pause(11_000, "My routes passes at once when opened, not within 10 s of the pairing pass")
            scenario.onActivity { vm(it).routes.tab = RoutesTab.PLANNED; vm(it).routesGo.openRoutes() }
            assertNotNull("\"$title\" arrived", findFresh(By.text(title), 90_000))
            assertNotNull("tag \"New\"", findFresh(By.text(Txt.s(Res.string.routes_tag_new)), 10_000))
            shot("3-arrived-new")
        } finally {
            if (launched) {
                scenario.onActivity { vm(it).routes.open = false }
                val done = CountDownLatch(1)
                scenario.onActivity { vm(it).sync.unpair { done.countDown() } }
                done.await(10, TimeUnit.SECONDS)
            }
            db.listTours().filter { it.name == title }.forEach { db.deleteTour(it.id) }
            PlanSync.mailboxForTests = null
        }
    }

    /**
     * 9 · Search stays stable (field bug 2026-10-31): a POI name, then a partial town, typed word by word – the exact hit
     * stays on top and the list does not jump to another one while the offline index and the online results come in
     * (fix e6b9c31, unit tests SearchStableListTest).
     */
    @Test fun flow09_searchStaysStable() {
        launch(extraData = { dir -> java.io.File(dir, "pois.geojson").writeText(SEARCH_POIS) }) { demoAt(THEATRE) }
        scenario.onActivity { vm(it).searchFlow.openSearch() }
        val field = device.wait(androidx.test.uiautomator.Until.findObject(By.clazz("android.widget.EditText")), 10_000)
        assertNotNull("search field", field)
        field!!.click()
        device.executeShellCommand("input text sissi")
        pause(1_500, "typing speed: the debounce passes between the two inputs")
        device.executeShellCommand("input text %smer")
        // the list of "sissi" stays until "sissi mer" is searched (debounce + offline index): read the list of the full
        // text, not the one before it (donald 2026-11-07: captured the 13 "sissi" rows, then failed on the right list)
        pause(1_500, "the list of the full text, not the one before it (debounce + offline index)")
        waitUntil("the exact hit on top", 15_000) { top()?.contains("Sissi") == true }
        val first = results()
        shot("1-results")
        val end = System.currentTimeMillis() + 5_000
        while (System.currentTimeMillis() < end) {
            val now = results()
            assertEquals("the exact hit stays on top (was $first, now $now)", first.first(), now.firstOrNull())
            // rows shown stay in place; online rows only go below
            val shownStill = now.take(first.size)
            assertEquals("the list does not jump (was $first, now $now)", first, shownStill.take(first.size))
            pause(250, "sampling the list over time")
        }
        shot("2-after-5s")
        // picking the hit (owner 2026-11-13, "A mit Ausweich B"): the pin, and once the map is there the pin's own hold
        // menu opens by itself – no "Hierhin" card
        val hit = read { vm -> vm.search.ui.results.first().place }
        scenario.onActivity { vm(it).searchFlow.pickSearchResult(hit) }
        waitUntil("the pick's pin", 10_000) { read { it.searchFlow.searchMark } != null }
        waitUntil("the pin's menu opens by itself", 30_000) { read { vm -> vm.placeMenus.poiMenu?.let(vm.searchFlow::isCandidate) == true } }
        assertNotNull("its menu ends with „Abbrechen“", findFresh(By.text(Txt.s(Res.string.common_cancel)), 5_000))
        shot("3-picked-menu-open")
    }

    /**
     * 10 · Share a place from Google Maps (field bug 2026-10-31, "Olive Hilden" → Düsseldorf; fix c4f5e99,
     * SharedPlaceLookupTest): the marker is at the shared place, never at a namesake in another town.
     * a) name + address + a `?q=lat,lon` link (no network needed) → the ring and its menu at that coordinate;
     * b) name + address only, a namesake in Bozen in the offline data → never Bozen (Meran found online, or "Place not
     *    clear"). The `maps.app.goo.gl` short-link variant needs the network and Google – left to SharedPlaceLookupTest.
     */
    @Test fun flow10_sharedPlaceIsTheSharedOneNeverANamesake() {
        // no search history (an earlier share of the same place would be found there – right, but not this check)
        ctx.getSharedPreferences("onpath-search", 0).edit().clear().commit()
        launch(extraData = { dir -> java.io.File(dir, "pois.geojson").writeText(SHARE_POIS) }) { demoAt(THEATRE) }
        // b) first, with no history: name + address only
        share("Restaurant Sissi\nGalileistraße 44, 39012 Meran")
        waitUntil("b) the shared place decided (found or \"not clear\")", 45_000) {
            read { vm -> !vm.searchFlow.sharedLookup && (vm.searchFlow.sharedUnsure != null || vm.searchFlow.searchMark != null) }
        }
        val mark = read { it.searchFlow.searchMark }
        shot("1-shared-without-coordinate")
        if (mark != null) {
            val at = GeoPoint(mark.lat, mark.lon)
            assertTrue("b) never the namesake in Bozen (${mark.name} at $at)", Geo.distance(at, BOZEN_NAMESAKE) > 5_000)
            assertTrue("b) in Meran (${mark.name} at $at)", Geo.distance(at, THEATRE) < 5_000)
            waitUntil("b) its menu opens", 30_000) { read { it.placeMenus.poiMenu } != null }
            device.pressBack()
            waitUntil("b) Back is „Abbrechen“: menu and pin gone", 5_000) { read { it.searchFlow.searchMark } == null && read { it.placeMenus.poiMenu } == null }
        }
        // a) with a ?q=lat,lon link: exactly there (a pin 200 m off the restaurant – the link wins; another spot than b,
        // whose menu already opened once: the menu opens once per shared place)
        share("Restaurant Sissi\nGalileistraße 44, 39012 Meran\nhttps://maps.google.com/?q=${PIN.lat},${PIN.lon}")
        waitUntil("a) the ring at the shared coordinate", 30_000) {
            read { vm -> !vm.searchFlow.sharedLookup && vm.searchFlow.searchMark?.let { Geo.distance(GeoPoint(it.lat, it.lon), PIN) < 30 } == true }
        }
        waitUntil("a) its menu opens there", 30_000) { read { it.placeMenus.poiMenu }?.let { Geo.distance(GeoPoint(it.lat, it.lon), PIN) < 30 } == true }
        shot("2-shared-with-coordinate")
        // c) the pin + name chip (owner 2026-11-02): closing the menu keeps the pin; its chip opens the menu again;
        // „Abbrechen“ removes it, the plan and the map stay
        val name = read { it.searchFlow.searchMark }!!.title()
        assertNotNull("„Abbrechen“ in the pin's menu", findFresh(By.text(Txt.s(Res.string.common_cancel)), 5_000))
        scenario.onActivity { vm(it).placeMenus.closeMapOverlays("rundgang: tap elsewhere") }
        waitUntil("c) the menu closed", 5_000) { read { it.placeMenus.poiMenu } == null }
        assertNotNull("c) the pin stays when its menu closes", read { it.searchFlow.searchMark })
        // 30 s like a) and b): the chip is drawn only once the pin stands inside the visible map; on a loaded emulator
        // the camera may still be on its way after the share (flaky 2026-11-19: red / green on the same commit with 10 s)
        val chip = findFresh(By.desc(Txt.s(Res.string.plan_pin_chip_desc, name)), 30_000)
        assertNotNull("c) the name chip \"$name ›\" under the pin – ${seenDescriptions()}", chip)
        shot("3-pin-and-chip")
        chip!!.click()
        waitUntil("c) the chip opens the pin's menu", 5_000) { read { it.placeMenus.poiMenu } != null }
        val planned = GeoPoint(PIN.lat + 0.05, PIN.lon) // ~5.5 km away: the map is not there yet
        scenario.onActivity { vm(it).planEdit.set(listOf(planned)) }
        waitUntil("c) its menu with a plan of one point", 5_000) { read { it.plan.points.toList() } == listOf(planned) }
        var centre: GeoPoint? = null
        fun look() { onMap { m -> centre = m.cameraPosition.target?.let { GeoPoint(it.latitude, it.longitude) } } }
        pause(1_000, "the menu has moved the map, if it had to")
        look()
        val before = centre!!
        clickText(Txt.s(Res.string.common_cancel))
        waitUntil("c) „Abbrechen“ removes it", 5_000) { read { it.searchFlow.searchMark } == null && read { it.placeMenus.poiMenu } == null }
        assertEquals("c) the plan is as it was", listOf(planned), read { it.plan.points.toList() })
        pause(2_000, "the map stays where it is")
        look()
        assertTrue("c) the map stays: $before → $centre", Geo.distance(before, centre!!) < 20)
        shot("4-pin-removed")
    }

    /** What Google Maps' share sheet sends: ACTION_SEND text/plain to OnPath. */
    /**
     * 11 · Field bug Hilden (owner 2026-10-31, docs/design/tour-edit-position.md): during a tour a point AHEAD is deleted
     * → the tour follows position → the rest at once, no question, the passed start stays in the plan.
     */
    @Test fun flow11_tourDeletePointAheadFollowsPositionToTheRest() {
        planned(THEATRE, NORTH, STATION)
        startTour()
        waitUntil("the start counts as passed", 30_000) { 0 in read { it.tourEdits.tourPassed() } }
        shot("1-tour")
        scenario.onActivity { vm(it).planEdit.removePoint(1) }
        waitUntil("position → station followed", 60_000) {
            nav()?.line?.let { Geo.distance(it.last(), STATION) < 80 && Geo.distance(it.first(), position()) < 150 } == true
        }
        assertFalse("no question", read { it.planEdit.routeBackAsk })
        val pts = read { it.plan.points.toList() }
        assertTrue("the passed start stays, the point ahead is gone: $pts", samePoints(pts, listOf(THEATRE, STATION)))
        shot("2-follows-the-rest")
    }

    /**
     * 12 · Field bug Hilden: ridden past points 1 and 2, the destination deleted → "No destination ahead any more." →
     * Back to the start: the tour follows position → start; Undo brings the destination back.
     */
    @Test fun flow12_tourNothingAheadAsksThenBackToTheStart() {
        planned(THEATRE, NORTH, STATION)
        startTour()
        rideRoute(factor = 5)
        waitUntil("point 2 counts as passed", 180_000) { 1 in read { it.tourEdits.tourPassed() } }
        // the phone stands where the demo left it: the test GPS holds that place (on the real Pixel 7 the real GPS came back –
        // Germany, no routing data there, „position → start“ never came; the emulator's own GPS stood in Meran)
        val stand = position()
        standAt(stand)
        onMain { DemoLocation.stop("Rundgang: stand after point 2") }
        shot("1-past-point-2")
        scenario.onActivity { vm(it).planEdit.removePoint(2) }
        waitUntil("the question", 15_000) { read { it.planEdit.routeBackAsk } }
        assertNotNull("\"No destination ahead\" shown", findFresh(By.text(Txt.s(Res.string.nav_route_back_title)), 10_000))
        shot("2-no-destination-ahead")
        clickText(Txt.s(Res.string.nav_route_back))
        waitUntil("position → start followed", 60_000) {
            nav()?.line?.let { Geo.distance(it.last(), THEATRE) < 80 && Geo.distance(it.first(), position()) < 150 } == true
        }
        shot("3-back-to-the-start")
        undo()
        waitUntil("Undo: the destination is back", 15_000) { samePoints(read { it.plan.points.toList() }, listOf(THEATRE, NORTH, STATION)) }
        assertFalse(read { it.planEdit.routeBackAsk })
        shot("4-undo")
    }

    /**
     * 13 · Pair during a tour (field bug 2026-10-31: "the phone says paired and the planner says nothing"): the browser
     * shows its code (its hello waits in the mailbox), the phone scans it while a tour records → the phone's hello reaches
     * the browser at once, the phone sees the browser (connected); with Browser sync open the sync runs during the tour
     * too (Chriss 2026-12-13) – nothing says „after the tour“ any more, the recording goes on. In-memory mailbox as in flow 8.
     */
    @Test fun flow13_pairDuringATourTheBrowserSeesThePhone() {
        val mailbox = RundgangMailbox()
        PlanSync.mailboxForTests = { mailbox.box(it) }
        java.io.File(ctx.filesDir, com.onpath.app.plansync.SyncFiles.DIR).deleteRecursively()
        val secret = ByteArray(PairCode.SECRET_BYTES).also { java.security.SecureRandom().nextBytes(it) }
        val keys = SyncKeys(secret)
        val n = java.util.concurrent.atomic.AtomicInteger()
        fun browserRound(l: SyncLedger) = SyncRound(keys, mailbox.box(keys), { ByteArray(12) { (n.incrementAndGet() and 0x7f).toByte() } }).run(l)
        try {
            planned(THEATRE, STATION)
            startTour()
            // the browser shows its code: the mailbox claimed, its hello in it (web sync.ts pendingRound)
            val browser = SyncLedger.empty()
            val web = SyncFormat.newDevice(ByteArray(8) { 8 })
            browser.hello(web, "Chrome on Linux", System.currentTimeMillis(), com.onpath.app.sync.SyncItem.ROLE_BROWSER)
            assertTrue("browser waits", browserRound(browser) is SyncRound.Outcome.Done)
            scenario.onActivity { a ->
                a.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(PairCode.link(com.onpath.app.routing.PlanLinks.LINK_BASE, secret))).setPackage(a.packageName)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
            assertNotNull("check digits ${keys.check} shown", findFresh(By.textContains(keys.check.take(3)), 10_000))
            shot("1-pair-during-tour")
            clickText(Txt.s(Res.string.sync_pair))
            waitUntil("paired", 20_000) { read { it.sync.state.value.paired } }
            waitUntil("the phone sees the browser", 20_000) {
                read { it.sync.state.value.browser } == com.onpath.app.plansync.BrowserLink.CONNECTED
            }
            // the browser's next look: the phone's hello is there
            assertTrue(browserRound(browser) is SyncRound.Outcome.Done)
            assertEquals("Phone hello in the browser", 1, browser.devices(web).count { it.role == com.onpath.app.sync.SyncItem.ROLE_PHONE })
            assertNotNull("still recording", com.onpath.app.recording.RecordingService.state.value)
            scenario.onActivity { vm(it).settingsSlice.openSettings(com.onpath.app.ui.SettingsPage.SYNC) }
            waitUntil("the poll on this page syncs during the tour", 30_000) {
                read { vm -> vm.sync.state.value.let { !it.afterTour && it.lastOkMs > 0 } }
            }
            assertNull("no \"Routes sync after the tour\"", device.findObject(By.text(Txt.s(Res.string.sync_during_tour))))
            assertNotNull("still recording", com.onpath.app.recording.RecordingService.state.value)
            shot("2-synced-during-the-tour")
        } finally {
            if (launched) {
                scenario.onActivity { vm(it).settingsSlice.showSettings = false }
                val done = CountDownLatch(1)
                scenario.onActivity { vm(it).sync.unpair { done.countDown() } }
                done.await(10, TimeUnit.SECONDS)
            }
            PlanSync.mailboxForTests = null
        }
    }

    /**
     * 14 · Field bug 2026-11-06 (owner: Bike → Hike during a tour, the question came, "New route" – the navigation stayed
     * as it was): the activity check → Hike → "New route" → the tour is navigated as Hike on the new line, and stays so.
     * Unit test: ActivityCheckTest.aTakenSwitchKeepsTheRunningSessionsTokenSoTheServiceSavesIt.
     * Chriss 2026-12-28: a tap on the activity in Navigate changes nothing, only Plan (Planen held) changes it.
     */
    @Test fun flow14_activitySwitchDuringATourIsTaken() {
        planned(THEATRE, STATION)
        startTour()
        waitUntil("on the route", 30_000) { nav()?.shownAlongM != null }
        val before = nav()!!.line
        // Navigate only shows the activity: a tap on it opens no sheet and the tour stays a bike tour
        val shown = findFresh(By.desc(Txt.s(Res.string.nav_activity_cd, NavText.activityName(Activity.BIKE_TOURING, nav()!!.session!!.sac))), 10_000)
        assertNotNull("the activity on the status card – ${seenDescriptions()}", shown)
        shown!!.visibleBounds.let { device.click(it.centerX(), it.centerY()) }
        pause(1_500, "a sheet the tap opened would be there")
        shot("0-tap-in-navigate")
        assertNull("no activity sheet in Navigate", read { it.activityCheckSlice.activityCheck })
        assertEquals("still in Navigate", AppMode.NAVIGATE, mode())
        assertEquals("the activity stays", Activity.BIKE_TOURING, nav()?.session?.activity)
        // Planen held → Plan: the same tap opens the sheet
        holdButton(Txt.s(Res.string.nav_change_plan))
        waitUntil("Plan during the tour", 10_000) { mode() == AppMode.PLAN }
        val chip = findFresh(By.desc(Txt.s(Res.string.plan_activity_chip_desc, com.onpath.app.data.LastActivity.chipText(Activity.BIKE_TOURING, read { it.planRoute.sac }))), 10_000)
        assertNotNull("the activity in Plan – ${seenDescriptions()}", chip)
        chip!!.click()
        // owner 2026-11-07: nothing is routed before a row is chosen – every row plain
        waitUntil("the sheet with plain rows", 10_000) {
            read { vm -> vm.activityCheckSlice.activityCheck?.rows?.all { it.state == com.onpath.app.ui.ActivityRowState.Idle } } == true
        }
        shot("1-check-sheet")
        // a tap routes Hike alone and, found, asks the switch question – in Navigate
        scenario.onActivity { vm(it).activityCheckSlice.chooseActivity(Activity.HIKE) }
        waitUntil("the switch question", 60_000) { (nav()?.prompt as? NavPrompt.Question)?.switch?.activity == Activity.HIKE }
        assertEquals("asked in Navigate", AppMode.NAVIGATE, mode())
        assertNotNull("\"${NavText.TAKE}\" in the box", findFresh(By.text(NavText.TAKE), 10_000))
        waitUntil("the map shows where the ways differ (Chriss 2026-12-27)", 10_000) { !read { it.map.followMe } }
        shot("2-switch-question")
        clickText(NavText.TAKE)
        waitUntil("navigated as Hike", 20_000) { nav()?.let { it.prompt == null && it.session?.activity == Activity.HIKE } == true }
        waitUntil("after the answer the map follows again", 10_000) { read { it.map.followMe } }
        pause(3_000, "the service must not load the old session back (the bug did at once)")
        assertEquals("still Hike in the service", Activity.HIKE, nav()?.session?.activity)
        assertEquals("the app follows", Activity.HIKE, read { it.planRoute.activity })
        assertFalse("the Bike line is not followed any more", sameLine(before, nav()!!.line))
        assertFalse("no older-line drop", traced("Re-route result of an older line dropped"))
        shot("3-hike")
    }

    /**
     * 15 · Field bug 2026-11-06 23:26 (owner, round trip, tour started in its middle: "dauernd die Meldung 'Du stehst
     * mitten auf der Route – zu ① führen' … das darf nur einmal kommen"): the mid-route question → "Zu ① führen" → the
     * way to ① is followed and stays, although the user stands beside the plan's own line; no second question.
     * "Zu ① führen" takes two steps since 2026-12-06 ([com.onpath.app.navigation.WholeLead]): the short way to ① first
     * (one line version), then the whole tour from here through all points (the next version) – the expected step. The
     * flow waits for that whole tour, then nothing may change for 20 s. Unit tests: MidRouteOnceTest, LeadShortWayFirstTest.
     */
    @Test fun flow15_midRouteQuestionOnceAndTheWayToOneHolds() {
        planned(THEATRE, STATION, THEATRE)
        val line = read { it.route!!.points }
        val cum = Geo.cumulative(line)
        val mid = line[cum.indexOfFirst { it >= cum.last() * 0.4 }]
        demoAt(mid)
        startTour()
        waitUntil("the mid-route question", 60_000) { nav()?.prompt is NavPrompt.MidStart }
        assertNotNull("\"Zu ① führen\" in the box", findFresh(By.text(Txt.s(Res.string.nav_mid_lead)), 10_000))
        shot("1-mid-route-question")
        clickText(Txt.s(Res.string.nav_mid_lead))
        waitUntil("the way to ① followed", 90_000) { nav()?.let { it.session?.let { s -> s.lead && s.rerouted } == true && it.prompt == null } == true }
        // the short way first, then the whole tour from here replaces it once (WholeLead) – only then is the line final
        // the trace comes from the service at once, the published state a moment later (GitHub run 48450315792: 0.7 s):
        // wait for the state that shows the whole tour followed, not only for the trace
        waitUntil("the whole tour taken (state ${nav()?.version})", 120_000) {
            traced("Guide me: the whole tour taken") && nav()?.wholeLead == true
        }
        val led = nav()!!.version
        val taken = nav()!!.line
        assertTrue("the whole tour ends at the plan's end: ${Geo.distance(taken.last(), line.last()).toInt()} m off",
            Geo.distance(taken.last(), line.last()) < 50.0)
        // the whole round trip is in it: the plan's own line (via the station) lies on the taken line
        val covered = line.count { Geo.distanceToLine(it, taken) < 30.0 }.toDouble() / line.size
        assertTrue("…and covers the round trip (taken ${Geo.length(taken).toInt()} m, plan ${cum.last().toInt()} m, " +
            "${(covered * 100).toInt()} % of the plan on it)", Geo.length(taken) >= cum.last() * 0.95 && covered >= 0.9)
        shot("2-led-to-one")
        pause(20_000, "standing beside the plan's own line: the field flipped back after ~2 s, four times")
        assertFalse("never the question again: ${nav()?.prompt}", nav()?.prompt is NavPrompt.MidStart)
        assertTrue("the way to ① is still followed", nav()?.session?.rerouted == true)
        assertEquals("the followed line did not change", led, nav()!!.version)
        shot("3-still-led")
    }

    /**
     * 16 · "Pause heißt Ruhe" (owner 2026-11-07, Pixel: paused, yet "Route beginnt 58 km entfernt – Hinführen" on top):
     * a far start asks; Pause hides the question (not answered, not dropped) and shows the pause band; Weiter brings the
     * same question back.
     */
    @Test fun flow16_pauseHidesTheFarStartQuestionWeiterBringsItBack() {
        planned(THEATRE, STATION, at = FAR)
        startTour()
        waitUntil("far-start question", 60_000) { nav()?.prompt is NavPrompt.FarStart }
        assertNotNull("\"Hinführen\" in the box", findFresh(By.text(NavText.LEAD), 10_000))
        val asked = (nav()!!.prompt as NavPrompt.FarStart).id
        shot("1-far-start")
        scenario.onActivity { vm(it).tourEnd.pauseRecording(true) }
        waitUntil("paused", 10_000) { com.onpath.app.recording.RecordingService.state.value?.paused == true }
        assertNotNull("the stopped head", findFresh(By.textStartsWith(Txt.s(Res.string.nav_status_paused)), 10_000))
        assertTrue("paused: the question is hidden", goneFresh(By.text(NavText.LEAD), 5_000))
        assertTrue("…but not answered or dropped", (nav()?.prompt as? NavPrompt.FarStart)?.id == asked)
        shot("2-paused-calm")
        scenario.onActivity { vm(it).tourEnd.pauseRecording(false) }
        waitUntil("recording again", 10_000) { com.onpath.app.recording.RecordingService.state.value?.paused == false }
        assertNotNull("Weiter: the question is back", findFresh(By.text(NavText.LEAD), 10_000))
        assertTrue("the stopped head is gone", goneFresh(By.textStartsWith(Txt.s(Res.string.nav_status_paused)), 5_000))
        shot("3-asked-again")
    }

    /**
     * 17 · Tap / hold a POI drawn on the map (field bug 2026-11-16 23:35, owner's Pixel in Hilden: a tap on a restaurant
     * showed nothing, a hold set no point; fix 43091d6b – core feature C19, `CorePoiTapE2ETest` in both map formats):
     * with the map cells' POI tiles (format 2, like the owner's phone) a real tap on the restaurant's drawn symbol shows
     * its details, a real hold on it in Plan opens its menu. The same POI file as `CorePoiTapE2ETest`: MapLibre keeps a
     * PMTiles archive's directory per URL for the whole process, and a different `pois.pmtiles` written at the same path
     * by an earlier test in the run was read with the old directory ("unknown pbf field type", donald 2026-11-16).
     */
    @Test fun flow17_tapAndHoldADrawnPoiSymbol() {
        val poi = CorePoiTapE2ETest
        launch(extraData = { dir -> writeCellPois(dir, java.io.File(dir, "pois.geojson").apply { writeText(poi.POIS) }) }) { demoAt(THEATRE) }
        val at = drawnPoiSymbol(poi.POI_ID, poi.POI_LAT, poi.POI_LON, poi.ICON_LAYER)
        press(at.first, at.second, 60)
        waitUntil("the details after a tap on the symbol", 8_000) { read { it.selectedPoi?.id } == poi.POI_ID }
        assertNotNull("the details sheet with its name", findFresh(By.text(poi.POI_NAME), 5_000))
        shot("1-details")
        scenario.onActivity { vm(it).selectedPoi = null }
        assertTrue("the details closed", goneFresh(By.text(poi.POI_NAME), 5_000))
        hold(at.first, at.second)
        waitUntil("the POI menu after a hold on the symbol", 8_000) { read { it.placeMenus.poiMenu?.id } == poi.POI_ID }
        assertNotNull("the menu with its name", findFresh(By.text(poi.POI_NAME), 5_000))
        shot("2-menu")
    }

    private fun share(text: String) {
        scenario.onActivity { a ->
            a.startActivity(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
                .setPackage(a.packageName).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
        pause(1_000, "the shared text arrives")
    }

    // ------------------------------------------------------------------------------------------------ steps

    private fun <T> read(f: (AppViewModel) -> T): T {
        var r: Any? = null
        scenario.onActivity { r = f(vm(it)) }
        @Suppress("UNCHECKED_CAST") return r as T
    }

    private fun mode(): AppMode = read { it.tourSession.mode }

    /** The same line point by point (within 1 m – the session file keeps coordinates, not every extra). */
    private fun sameLine(a: List<GeoPoint>, b: List<GeoPoint>) = a.size == b.size && a.indices.all { Geo.distance(a[it], b[it]) < 1.0 }
    /** The same plan points within [tolM] – the app snaps free points onto the way ([AppViewModel] snapToRoute). */
    private fun samePoints(a: List<GeoPoint>, b: List<GeoPoint>, tolM: Double = 30.0) =
        a.size == b.size && a.indices.all { Geo.distance(a[it], b[it]) < tolM }
    private fun nav(): NavState? = com.onpath.app.recording.RecordingService.state.value?.nav
    private fun position(): GeoPoint = read { vm -> vm.tracker.location.value!!.let { GeoPoint(it.latitude, it.longitude) } }

    private fun onMain(block: () -> Unit) = InstrumentationRegistry.getInstrumentation().runOnMainSync(block)
    private fun demoAt(p: GeoPoint) = onMain { DemoLocation.jumpTo(p.lat, p.lon, null, "Rundgang place") }

    /** Junction cues of this flow (the service traces every one, vibrated or not). */
    private fun cues() = Problems.events().filter { it.time >= started && it.message.startsWith("Junction cue:") }
    private fun traced(prefix: String) = Problems.events().any { it.time >= started && it.message.startsWith(prefix) }

    private fun requireRealRouting() =
        assertTrue("real routing data needed: push E10_N45.rd5 to /data/local/tmp (tools/ci/release_rundgang.sh does)", realRouting)

    /** A plan of [points] (bike), the demo position at [at]; waits for the routed line. */
    private fun planned(vararg points: GeoPoint, at: GeoPoint = points.first()) {
        launch {
            Prefs(ctx).activity = Activity.BIKE_TOURING
            Prefs(ctx).planWaypoints = points.toList()
            demoAt(at)
        }
        requireRealRouting()
        waitRouted()
    }

    private fun waitRouted() {
        waitUntil("route calculated – ${state()}", 60_000) { read { !it.planRun.routing && it.route != null } }
        pause(1_000, "snapping + camera settle")
    }

    /** Start navigation as the plan's button does (the phone setup check is its own test); returns the tour id. */
    private fun startTour(): Long {
        scenario.onActivity { vm(it).tourSession.startNavigation(force = true) }
        waitUntil("Navigate (recording)", 20_000) { mode() == AppMode.NAVIGATE }
        waitUntil("the route is followed", 20_000) { nav() != null && read { it.tourFollow.followLine != null } }
        return com.onpath.app.recording.RecordingService.state.value!!.tourId
    }

    /** The demo rides the followed line from its start at the time model's speed × [factor]. */
    private fun rideRoute(factor: Int) {
        val line = nav()!!.line
        onMain { DemoLocation.startRide(DemoPath.timed(line, Activity.BIKE_TOURING)!!, "Rundgang route", factor) }
    }

    /** Rides the first ~250 m of [line], then 220 m away from it to the north, and stands there. */
    private fun leaveTheRoute(line: List<GeoPoint>) {
        waitUntil("on the route", 30_000) { nav()?.shownAlongM != null }
        val cum = Geo.cumulative(line)
        val part = line.filterIndexed { i, _ -> cum[i] <= 250.0 }
        val last = part.last()
        val away = part + GeoPoint(last.lat + 0.002, last.lon)
        onMain { DemoLocation.startRide(DemoPath.constant(away, 5.0)!!, "Rundgang off the route", 5) }
    }

    private fun waitQuestion(): NavPrompt.Question {
        waitUntil("the off-route question", 120_000) { (nav()?.prompt as? NavPrompt.Question)?.switch == null && nav()?.prompt is NavPrompt.Question }
        val q = nav()!!.prompt as NavPrompt.Question
        assertNotNull("\"${NavText.TAKE}\" in the box", findFresh(By.text(NavText.TAKE), 10_000))
        return q
    }

    private fun undo() {
        val o = findFresh(By.desc(Txt.s(Res.string.plan_undo)), 5_000)
        if (o != null) o.click() else scenario.onActivity { vm(it).planEdit.undoStep() }
        pause(500, "the undo lands")
    }

    private fun results(): List<String> = read { vm -> vm.search.ui.results.map { "${it.place.name}@${"%.4f".format(java.util.Locale.ROOT, it.place.lat)}" } }
    private fun top(): String? = results().firstOrNull()

    /**
     * Plan during a tour: a person unlocks first (MainActivity.leaveNavigate); the app shows only Navigate over the lock
     * screen, so on a PIN-locked phone Plan lies behind the lock (the test Pixel 7, 2026-12-11: flows 4, 6, 7 red).
     */
    private val LOCKED_PLAN = "Plan during a tour (only Navigate shows over the lock screen)"

    @Volatile private var standing = false

    /** A fix at [p] from the test GPS every second until the flow ends (the phone stands there). */
    private fun standAt(p: GeoPoint) {
        gpsAt(p.lat, p.lon)
        standing = true
        kotlin.concurrent.thread(isDaemon = true, name = "rundgang-stand") {
            while (standing) {
                device.executeShellCommand("cmd location providers set-test-provider-location gps --location ${p.lat},${p.lon} --accuracy 4")
                pause(1_000, "one test GPS fix a second, like a receiver")
            }
        }
    }

    @After fun endRundgangFlow() {
        standing = false
        try { onMain { DemoLocation.stop("Rundgang flow ended") } } catch (_: Exception) {} // expected: nothing running
        if (launched && com.onpath.app.recording.RecordingService.state.value != null) {
            try { scenario.onActivity { vm(it).tourEnd.endTourAndDelete() } } catch (_: Exception) {} // expected: app already closed
            val end = System.currentTimeMillis() + 10_000
            while (com.onpath.app.recording.RecordingService.state.value != null && System.currentTimeMillis() < end) pause(200, "poll interval of the cleanup")
        }
    }

    private object RecordingServiceState { fun idle() = com.onpath.app.recording.RecordingService.state.value == null }

    companion object {
        /** Meran: Theatre square → the station (bike ~1.4 km: 5 junction cues, "pushing · steps"); north of the old town. */
        val THEATRE = GeoPoint(46.6702, 11.1600)
        val STATION = GeoPoint(46.6725, 11.1495)
        val NORTH = GeoPoint(46.6760, 11.1560)
        /** ~1.5 km south of the Theatre (Untermais): far from the route's start. */
        val FAR = GeoPoint(46.6570, 11.1600)

        /** Flow 10: a namesake of the shared restaurant in Bozen (offline data only). */
        /** A dropped pin in Meran (flow 10 a). */
        val PIN = GeoPoint(46.67120, 11.16380)
        val BOZEN_NAMESAKE = GeoPoint(46.49830, 11.35480)
        val SHARE_POIS = """{"type":"FeatureCollection","features":[
            {"type":"Feature","geometry":{"type":"Point","coordinates":[11.35480,46.49830]},"properties":{"kind":"restaurant","name":"Restaurant Sissi","id":"rundgang-bz"}}
        ]}"""

        /** Flow 9's offline POIs: the exact hit and two decoys with the same word. */
        val SEARCH_POIS = """{"type":"FeatureCollection","features":[
            {"type":"Feature","geometry":{"type":"Point","coordinates":[11.1655,46.6700]},"properties":{"kind":"restaurant","name":"Restaurant Sissi","id":"rundgang-1"}},
            {"type":"Feature","geometry":{"type":"Point","coordinates":[11.1570,46.6690]},"properties":{"kind":"cafe","name":"Café Sissi","id":"rundgang-2"}},
            {"type":"Feature","geometry":{"type":"Point","coordinates":[11.1350,46.6780]},"properties":{"kind":"viewpoint","name":"Sissi-Blick","id":"rundgang-3"}}
        ]}"""
    }
}
