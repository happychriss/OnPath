package com.onpath.app.e2e

import android.os.SystemClock
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import com.onpath.app.BuildConfig
import com.onpath.app.MainActivity
import com.onpath.app.cells.AppCells
import com.onpath.app.cells.CellId
import com.onpath.app.cells.MapCells
import com.onpath.app.cells.CellState
import com.onpath.app.cells.label
import com.onpath.app.data.AppRouting
import com.onpath.app.data.Geo
import com.onpath.app.data.TourDb
import com.onpath.app.debug.Problems
import com.onpath.app.domain.AppMode
import com.onpath.app.domain.RoutesTab
import com.onpath.app.routing.GeoPoint
import com.onpath.app.setup.CheckId
import com.onpath.app.ui.MapLoadUi
import com.onpath.strings.Res
import com.onpath.strings.Txt
import com.onpath.strings.maps_first_offline
import com.onpath.strings.maps_first_why_offline
import com.onpath.strings.maps_first_ask_why
import com.onpath.strings.maps_offline_text
import com.onpath.strings.maps_overview_load
import com.onpath.strings.maps_sign_offline
import com.onpath.strings.maps_to_background
import com.onpath.strings.common_cancel
import com.onpath.strings.maps_card_offline
import com.onpath.strings.nav_action_pause
import com.onpath.strings.nav_change_plan
import com.onpath.strings.nav_end_tour
import com.onpath.strings.nav_end_tour_title
import com.onpath.strings.nav_save_recording
import com.onpath.strings.plan_bar_go
import com.onpath.strings.plan_go_here
import com.onpath.strings.plan_go_with_gaps
import com.onpath.strings.routes_just_saved
import com.onpath.strings.routes_saved_open
import com.onpath.strings.routes_track_saved
import com.onpath.strings.search_card_set_destination
import com.onpath.strings.setup_all_set_title
import com.onpath.strings.setup_close
import com.onpath.strings.setup_continue
import com.onpath.strings.setup_later
import com.onpath.strings.setup_loc_denied
import com.onpath.strings.setup_loc_title
import com.onpath.strings.setup_some_later_title
import com.onpath.strings.setup_try_again
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.FixMethodOrder
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.rules.TestRule
import org.junit.runner.RunWith
import org.junit.runners.MethodSorters
import java.util.regex.Pattern
import kotlin.concurrent.thread

/**
 * The NEWCOMER path (Chriss 2026-12-05: „vor allem neu-anfang, mit leeren karten, neue installation – dass bei den
 * einsteigern alles klappt, sonst verliert man vertrauen“): a fresh app – no map area, no routing data, no plan, no
 * tour, location NOT allowed – walked the way a person does it, with real taps on what the screen shows (UiAutomator on
 * visible texts, Android's real permission dialog), against the real TEST servers. One picture per
 * screen: /sdcard/e2e/neuanfang-<test>-<nn>-<screen>.png.
 *
 * What is not a person: the position comes from a test GPS provider (`cmd location`, one fix a second, Meran; the walk
 * in [newcomerPath] moves it along the route at ~2 m/s); the map is moved by a real drag but the test reads where the
 * goal lies on the screen from MapLibre; the app state is read from the view model only to WAIT and to CHECK, never to act.
 *
 * Needs (or it fails, never skips – a skipped newcomer test is not green):
 * - an EMULATOR (it wipes the app's data and the Documents/OnPath backup folder),
 * - a build with the TEST map key and the world overview (`onpath.mapKey.test`, `onpath.overviewAssets` – donald has
 *   both in ~/.gradle/gradle.properties) and internet,
 * - a fresh install (CI installs fresh): each method wipes the app's own state itself ([freshStart]: prefs, map data,
 *   tours, Documents/OnPath). Android's location grant is the one thing a test cannot undo (a revoke kills the test's own
 *   process), so the order is fixed: [newcomerPath] (meets the dialog: deny, then allow) runs first, in a process where
 *   no test granted location yet – by hand it runs BEFORE any other class in the same `am instrument` run (e2e.yml's
 *   job "first-map" gives it a test run of its own, before FirstMapDownloadE2ETest's); [newcomerStartOffline] then starts with location already allowed (no location
 *   page) and meets the dialog only when it runs alone on a fresh install.
 *   By hand: `adb -s emulator-… shell am instrument -w -r -e class com.onpath.app.e2e.NewcomerE2ETest
 *   com.onpath.app.test.test/androidx.test.runner.AndroidJUnitRunner` (after `assembleDebug assembleDebugAndroidTest
 *   -Ponpath.e2e=true` and installing both APKs fresh; never connectedDebugAndroidTest while a phone is on USB – it would
 *   run there too).
 * On GitHub: e2e.yml, job "first-map" (the only build with the TEST map key), before FirstMapDownloadE2ETest.
 */
@OwnJob
@RunWith(AndroidJUnit4::class)
@FixMethodOrder(MethodSorters.NAME_ASCENDING) // newcomerPath before newcomerStartOffline: only the first meets an ungranted location
class NewcomerE2ETest : E2EBase() {
    /** No permission granted before the test: the newcomer meets Android's own dialog. */
    override val permissions: TestRule = RuleChain.emptyRuleChain()

    private val ctx get() = InstrumentationRegistry.getInstrumentation().targetContext
    private val meran = GeoPoint(MERAN_LAT, MERAN_LON)
    private val n by lazy { NewcomerSteps(hands, meran) }

    // ------------------------------------------------------------------------------------------------ tests

    @Test fun newcomerPath() {
        n.freshStart()
        n.firstStartLocationAllowed()

        // 2 · the first map: its honest wait window (title + bar), then the map for here
        n.firstMapLoads()

        // 2b · world → region → detail (onboarding scenario H1, captain 2026-12-09): each level draws, never blank
        n.zoomLevelsDraw()

        // 3 · the first goal: hold the map ~700 m away → „Als Ziel“
        val goal = GeoPoint(46.6680, 11.1610)
        n.holdOnMapAt(goal)
        val asGoal = findFresh(By.text(Pattern.compile(Pattern.quote(Txt.s(Res.string.plan_go_here)) + "|" +
            Pattern.quote(Txt.s(Res.string.search_card_set_destination)))), 10_000)
        if (asGoal == null) { n.pic("no-goal-menu"); fail("the hold on the map shows no „Als Ziel“ – ${state()}") }
        n.pic("hold-menu")
        asGoal!!.click()
        waitUntil("„Als Ziel“: the plan from my position to the goal", 10_000, onTimeout = { n.pic("no-plan"); state() }) { waypointCount() == 2 }

        // 4 · the route appears – along the ways once the routing data for here is there (loads by itself)
        waitUntil("a route along the ways", 6 * 60_000L, onTimeout = { n.pic("no-route"); state() }) {
            n.read { v -> !v.planRun.routing && v.route?.legs?.let { l -> l.isNotEmpty() && l.none { it.straight } } == true }
        }
        pause(1_500, "camera fits the new route: no observable idle signal")
        n.pic("route")

        // PROOF (throwaway branch, never merged): what the map shows on a route without its map and without a network
        waitUntil("everything of the route is here", 6 * 60_000L, onTimeout = { state() }) { n.read { v -> v.offlineReady?.state == com.onpath.app.domain.OfflineReady.State.READY } && n.loadUi() == null }
        n.pic("proof-before-with-map")
        n.network(false)
        n.read { v ->
            val line = v.route?.legs?.flatMap { it.points }.orEmpty()
            val gone = v.cells.installed.value.map { it.id }.filter { id -> line.any { CellId.at(it) == id } }
            android.util.Log.i("NewcomerE2E", "PROOF delete $gone of ${v.cells.installed.value.map { it.id }}, packages ${v.cells.packages.value.map { it.id }}")
            v.cells.delete(gone, "proof: no map on the route, the region package stays")
        }
        waitUntil("Plan knows", 60_000, onTimeout = { state() }) {
            n.read { v -> v.offlineReady?.let { it.state == com.onpath.app.domain.OfflineReady.State.MISSING && it.missingMapM > 100 } == true }
        }
        pause(4_000, "the map redraws without the areas")
        device.findObject(By.text(Txt.s(Res.string.maps_to_background)))?.click(); pause(1_500, "a window goes")
        n.pic("proof-plan-without-map")
        n.read { v -> android.util.Log.i("NewcomerE2E", "PROOF left ${v.cells.installed.value.map { it.id }}, packages ${v.cells.packages.value.map { it.id }}") }
        val goWord = Pattern.quote(Txt.s(Res.string.plan_bar_go)) + ".*"
        (findFresh(By.text(Pattern.compile(goWord)), 3_000) ?: findFresh(By.desc(Pattern.compile(goWord)), 10_000) ?: error("no go – ${state()}")).click()
        val stop = System.currentTimeMillis() + 90_000
        while (!com.onpath.app.recording.RecordingService.waiting) {
            if (System.currentTimeMillis() > stop) { n.pic("proof-no-box"); fail("no box – ${state()}") }
            if (n.read { it.setup.setupOpen }) n.answerGuideBeforeTour() else pause(300, "poll")
        }
        pause(3_000, "the box stands")
        n.pic("proof-box")
        assertTrue("no wait window over the box", device.findObject(By.text(Txt.s(Res.string.maps_to_background))) == null)
        clickText(Txt.s(Res.string.common_cancel))
        pause(4_000, "nothing comes up after „Abbrechen“")
        n.pic("proof-after-cancel")
        assertTrue("no wait window after the box", device.findObject(By.text(Txt.s(Res.string.maps_to_background))) == null)
        (findFresh(By.text(Pattern.compile(goWord)), 3_000) ?: findFresh(By.desc(Pattern.compile(goWord)), 10_000) ?: error("no go – ${state()}")).click()
        waitUntil("the box again", 15_000) { n.read { it.tourSession.startBox != null } }
        pause(3_000, "the box stands")
        n.pic("proof-box-again")
        clickText(Txt.s(com.onpath.strings.Res.string.plan_go_with_gaps))
        waitUntil("Navigate", 30_000, onTimeout = { n.pic("proof-no-nav"); state() }) { com.onpath.app.recording.RecordingService.state.value != null && n.read { it.tourSession.mode == AppMode.NAVIGATE } }
        pause(6_000, "Navigate's map settles")
        n.pic("proof-navigate")
        n.walkAlongRoute(60.0)
        n.pic("proof-navigate-walked")
        for (z in listOf(16.0, 14.0, 13.0, 12.0, 10.5)) {
            onMap { m -> m.moveCamera(org.maplibre.android.camera.CameraUpdateFactory.newLatLngZoom(org.maplibre.android.geometry.LatLng(46.6690, 11.1600), z)) }
            pause(3_000, "draws")
            var ids = ""
            onMap { m -> ids = m.queryRenderedFeatures(android.graphics.RectF(0f, 0f, 1080f, 1800f)).size.toString() }
            android.util.Log.i("NewcomerE2E", "PROOF z$z features $ids")
            n.pic("proof-zoom-$z")
        }
        // the network comes back on the way: does Navigate's map get the area?
        n.network(true)
        val own = CellId.at(meran)!!
        waitUntil("the own area is downloaded on the way", 6 * 60_000L, onTimeout = { n.pic("proof-not-downloaded"); "own ${n.ownState(own).label()}; ${state()}" }) {
            n.ownState(own).let { it == CellState.Downloaded || it is CellState.Ready }
        }
        onMap { m -> m.moveCamera(org.maplibre.android.camera.CameraUpdateFactory.newLatLngZoom(org.maplibre.android.geometry.LatLng(46.6690, 11.1600), 14.0)) }
        pause(20_000, "time to join, if it did")
        android.util.Log.i("NewcomerE2E", "PROOF own area in Navigate after the network came back: ${n.ownState(own).label()}")
        n.pic("proof-online-navigate")
        holdButton(Txt.s(Res.string.nav_change_plan))
        waitUntil("Plan during the tour", 15_000, onTimeout = { n.pic("proof-no-plan"); state() }) { n.read { it.tourSession.mode == AppMode.PLAN } }
        waitUntil("the area joins in Plan", 60_000, onTimeout = { n.pic("proof-not-joined"); state() }) { n.ownState(own) is CellState.Ready }
        pause(4_000, "draws")
        n.pic("proof-online-plan")
    }

    @Test fun newcomerStartOffline() {
        n.freshStart(online = false)

        // the first page works without a network: Continue → Android's dialog → allow. After newcomerPath in the same
        // run location is allowed already (Android's grant survives the wipe): then no location page comes – as in the app
        if (!n.locationGranted()) {
            n.welcomePage()
            assertNotNull("the location page", findFresh(By.text(Txt.s(Res.string.setup_loc_title)), 20_000))
            n.pic("location-page-offline")
            clickText(Txt.s(Res.string.setup_continue))
            n.permissionDialog("permission_allow_foreground_only_button", "allow-dialog")
        }
        n.closeGuide()

        // the first map's sheet says when it comes and folds out why it loads; „Abbrechen“ really stops it
        val question = By.text(Txt.s(Res.string.maps_first_ask_why))
        val why = By.textContains(Txt.s(Res.string.maps_first_why_offline))
        if (findFresh(question, 60_000) == null) { n.pic("no-first-map-sheet"); fail("offline first start: the first map's sheet does not show – ${state()}") }
        clickText(Txt.s(Res.string.maps_first_ask_why))
        if (findFresh(why, 5_000) == null) { n.pic("no-first-map-why"); fail("the first map's sheet does not fold out why it loads – ${state()}") }
        n.pic("first-map-why-offline")
        clickText(Txt.s(Res.string.common_cancel))
        assertTrue("„Abbrechen“ closes the first map's sheet", goneFresh(question, 15_000))
        val own = CellId.at(meran) ?: error("no map area at Meran")
        val pill = By.textStartsWith(Txt.s(Res.string.maps_overview_load))
        assertNotNull("after „Abbrechen“: „Detailkarte laden“ offers the map – ${state()}", findFresh(pill, 20_000))
        n.pic("first-map-stopped")

        // the second start with a network: neither the sheet nor the map comes by itself, the offer stays
        scenario.close()
        n.network(true)
        hands.startActivity()
        n.closeGuide()
        assertNotNull("second start: „Detailkarte laden“ still offers the map – ${state()}", findFresh(pill, 30_000))
        pause(15_000, "proving nothing loads by itself after „Abbrechen“")
        if (findFresh(question, 1_000) != null) { n.pic("first-map-sheet-again"); fail("the first map's sheet came again at the second start – ${state()}") }
        assertTrue("after „Abbrechen“ the map loads by itself: ${n.ownState(own).label()}", n.ownState(own) == CellState.None)
        n.network(false)

        // the offer taken without a network: the window says it waits for it, „OK“ closes it
        (findFresh(pill, 10_000) ?: error("the pill is gone – ${state()}")).click()
        val goOn = By.text(Txt.s(Res.string.maps_to_background))
        if (findFresh(goOn, 60_000) == null) { n.pic("no-window-offline"); fail("„Detailkarte laden“ offline: no window – ${state()}") }
        clickText(Txt.s(Res.string.maps_to_background))
        assertTrue("„OK“ closes the window", goneFresh(goOn, 15_000))

        // the map without a network: an honest word that the map needs a connection, no wait window standing, no crash
        val offlineSign = By.text(Pattern.compile(Pattern.quote(Txt.s(Res.string.maps_first_offline)) + "|" +
            Pattern.quote(Txt.s(Res.string.maps_offline_text)) + "|" + Pattern.quote(Txt.s(Res.string.maps_sign_offline)) + ".*|" + Pattern.quote(Txt.s(Res.string.maps_card_offline))))
        val sign = findFresh(offlineSign, 60_000) ?: findFresh(By.descContains(Txt.s(Res.string.maps_first_offline)), 5_000)
        if (sign == null) { n.pic("no-offline-word"); fail("offline first start: no word that the map needs a connection – ${state()}") }
        n.pic("map-offline")

        pause(10_000, "proving nothing changes by itself while offline: no spinner forever, no error, no crash")
        val ui = n.loadUi()
        assertTrue("offline: no loading window that stands (${ui?.kind} ${ui?.percent}%)", ui == null || ui.kind == MapLoadUi.Kind.OFFLINE)
        assertTrue("the app still runs", n.read { it.tourSession.mode == AppMode.PLAN })
        n.pic("still-offline")

        // the network is back → it carries on by itself: the map for here loads and the offline word goes
        n.network(true)
        waitUntil("the map for here loads after the network is back", 6 * 60_000L, onTimeout = { n.pic("online-not-loaded"); "own ${n.ownState(own).label()}; ${state()}" }) {
            val st = n.ownState(own)
            if (st is CellState.Failed) { n.pic("online-failed"); fail("the map for here failed after the network came back – ${state()}") }
            st is CellState.Ready && n.loadUi() == null
        }
        assertTrue("the offline word is gone", goneFresh(offlineSign, 15_000))
        pause(2_000, "the joined map is drawn: no observable idle signal")
        hands.assertMapDrawn()
        n.pic("map-online")
        n.assertNoProblems()
    }

    @After fun restore() = n.restore()
}
