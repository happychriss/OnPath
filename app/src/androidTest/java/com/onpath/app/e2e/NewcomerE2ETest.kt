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
import com.onpath.strings.nav_end_tour
import com.onpath.strings.nav_end_tour_title
import com.onpath.strings.nav_save_recording
import com.onpath.strings.plan_bar_go
import com.onpath.strings.plan_go_here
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

    private fun sh(c: String) = device.executeShellCommand(c)
    private fun film(name: String, scale: Int, seconds: Int, act: () -> Unit) {
        sh("settings put global animator_duration_scale $scale"); pause(1_500, "the scale is read")
        val t = thread { InstrumentationRegistry.getInstrumentation().uiAutomation.executeShellCommand(
            "screenrecord --size 720x1600 --bit-rate 5000000 --time-limit $seconds /sdcard/e2e/film-$name.mp4").use { java.io.FileInputStream(it.fileDescriptor).readBytes() } }
        pause(2_500, "the film runs")
        val t0 = System.currentTimeMillis()
        runCatching(act).onFailure { android.util.Log.i("SURVEY", "$name FAILED $it") }
        android.util.Log.i("SURVEY", "$name acted ${System.currentTimeMillis() - t0} ms ${state()}")
        t.join((seconds + 10) * 1_000L)
        sh("settings put global animator_duration_scale 1")
    }

    fun newcomerFilm() {
        sh("cmd locale set-app-locales ${ctx.packageName} --user 0 --locales de-DE"); java.util.Locale.setDefault(java.util.Locale.GERMANY)
        sh("mkdir -p /sdcard/e2e"); sh("settings put global animator_duration_scale 1")
        n.freshStart()
        var ok = runCatching { n.firstStartLocationAllowed() }.onFailure { android.util.Log.i("SURVEY", "first start $it") }.isSuccess
        for (i in 1..4) if (!ok) { pause(1_500, "again"); ok = runCatching { n.closeGuide() }.onFailure { android.util.Log.i("SURVEY", "guide $it") }.isSuccess }
        runCatching { n.firstMapLoads() }.onFailure { android.util.Log.i("SURVEY", "first map $it"); pause(20_000, "loads") }
        n.holdOnMapAt(GeoPoint(46.6680, 11.1610))
        (findFresh(By.text(Pattern.compile(Pattern.quote(Txt.s(Res.string.plan_go_here)) + "|" +
            Pattern.quote(Txt.s(Res.string.search_card_set_destination)))), 10_000) ?: error("no menu ${state()}")).click()
        waitUntil("plan", 10_000) { waypointCount() == 2 }
        waitUntil("a route along the ways", 6 * 60_000L) { n.read { v -> !v.planRun.routing && v.route?.legs?.let { l -> l.isNotEmpty() && l.none { it.straight } } == true } }
        pause(3_000, "rest")
        val goWord = Pattern.compile(Pattern.quote(Txt.s(Res.string.plan_bar_go)) + ".*")
        fun go() = (findFresh(By.text(goWord), 3_000) ?: findFresh(By.desc(goWord), 5_000) ?: error("no go ${state()}")).click()
        fun box() = n.read { it.tourSession.startBox != null }
        // the setup's own pages before a tour once, off the film
        n.mapsOfTheRouteMissing(); go()
        val end = System.currentTimeMillis() + 60_000
        while (!box() && System.currentTimeMillis() < end) { if (n.read { it.setup.setupOpen }) n.answerGuideBeforeTour() else pause(300, "box") }
        pause(1_500, "stands"); shot("bau-start-ohne-netz")
        clickText(Txt.s(Res.string.common_cancel)); pause(1_500, "gone")
        for ((name, scale) in listOf("start" to 1, "start4" to 4, "start8off" to 8)) {
            n.mapsOfTheRouteMissing(); if (!name.endsWith("off")) n.network(true)
            film(name, scale, if (scale == 1) 9 else 22) {
                go()
                val e = System.currentTimeMillis() + 5_000; while (!box() && System.currentTimeMillis() < e) Thread.sleep(20)
                pause(250L * scale + 1_000, "stands"); if (scale == 1) shot("bau-start"); pause(300L * scale, "looks")
                clickText(Txt.s(Res.string.common_cancel)); pause(250L * scale + 600, "gone")
            }
            n.network(true); pause(1_000, "rest")
        }
        for ((name, scale, p) in listOf(Triple("ort", 1, com.onpath.app.search.Place("s:1", "Bozen", "city", 46.4983, 11.3548)),
            Triple("ort4", 4, com.onpath.app.search.Place("s:2", "Innsbruck", "city", 47.2692, 11.4041)), Triple("ort8", 8, com.onpath.app.search.Place("s:3", "Salzburg", "city", 47.7994, 13.0440)))) {
            film(name, scale, if (scale == 1) 12 else 24) {
                scenario.onActivity { vm(it).searchFlow.flyToPlace(p) }
                val ok = findFresh(By.text(Txt.s(Res.string.maps_to_background)), 8_000)
                pause(250L * scale + 500, "stands"); shot("bau-ort-$name")
                if (scale == 1) { device.findObject(By.text(Txt.s(Res.string.maps_first_ask_why)))?.click(); pause(600, "folds"); shot("bau-ort-warum") }
                pause(200L * scale, "looks"); device.findObject(By.text(Txt.s(Res.string.maps_to_background)))?.click() ?: android.util.Log.i("SURVEY", "no ok, first $ok")
                pause(250L * scale + 800, "gone")
            }
            pause(4_000, "rest")
        }
    }

    @Test fun newcomerPath() {
        n.freshStart()
        if (n.locationGranted()) fail("location is already allowed in this process: NewcomerE2ETest must run first on a fresh install " +
            "(before any other class – E2EBase grants location; a revoke would kill the test process)")

        // 1 · the first page: the location, with Android's dialog behind Continue
        n.firstStartLocationDeniedThenGranted()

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

        // 5 · „Los geht's“ while maps are missing → (setup steps before a tour, answered as a person would) → the phone in the
        // pocket, the maps come later: the app starts the tour by itself (owner 2026-12-26)
        n.mapsOfTheRouteMissing()
        // the button carries TalkBack's words „Let’s go · <goal>“ (primaryLabel), its shown word is „Let’s go“
        val goWord = Pattern.quote(Txt.s(Res.string.plan_bar_go)) + ".*"
        val go = findFresh(By.text(Pattern.compile(goWord)), 3_000) ?: findFresh(By.desc(Pattern.compile(goWord)), 10_000)
        if (go == null) { n.pic("no-go-button"); fail("no „${Txt.s(Res.string.plan_bar_go)}“ button – ${state()}") }
        go!!.click()
        n.theTourStartsInThePocket()
        val tourId = com.onpath.app.recording.RecordingService.state.value!!.tourId
        n.pic("navigate")

        // 6 · a short walk along the route (~150 m at 2 m/s): a real tour, not a 0 m start by mistake
        n.walkAlongRoute(150.0)
        waitUntil("metres recorded", 60_000, onTimeout = { n.pic("nothing-recorded"); state() }) {
            (com.onpath.app.recording.RecordingService.state.value?.distanceM ?: 0.0) > 80
        }
        n.pic("walked")

        // 7 · end: hold Stop (the hold lock) → End tour → Save tour
        holdButton(Txt.s(Res.string.nav_action_pause))
        val end = findFresh(By.text(Txt.s(Res.string.nav_end_tour)), 10_000)
        if (end == null) { n.pic("no-end-button"); fail("no „End tour“ after holding Stop – ${state()}") }
        n.pic("stopped")
        end!!.click()
        assertNotNull("„End tour?“ sheet", findFresh(By.text(Txt.s(Res.string.nav_end_tour_title)), 10_000))
        n.pic("end-sheet")
        pause(com.onpath.app.domain.tour.EndSheetGuard.GUARD_MS, "the sheet ignores a press in its first half second (a person looks first)")
        clickText(Txt.s(Res.string.nav_save_recording))
        val db = TourDb.get(ctx)
        waitUntil("tour saved", 30_000, onTimeout = { n.pic("not-saved"); state() }) {
            com.onpath.app.recording.RecordingService.state.value == null && db.getTour(tourId)?.state == "done"
        }
        assertNotNull("the box „Tour saved“", findFresh(By.text(Txt.s(Res.string.routes_track_saved)), 10_000))
        n.pic("tour-saved")

        // 8 · „In Meine Touren ›“ → the tour is listed, marked as just saved
        clickText(Txt.s(Res.string.routes_saved_open))
        waitUntil("Meine Touren open on Done", 10_000, onTimeout = { n.pic("no-my-tours"); state() }) {
            n.read { it.routes.open && it.routes.tab == RoutesTab.DONE }
        }
        val name = n.settledName(db, tourId)
        var listed = findFresh(By.text(name), 10_000)
        if (listed == null) listed = findFresh(By.text(db.getTour(tourId)!!.name), 5_000)
        if (listed == null) { n.pic("tour-not-listed"); fail("the tour „$name“ is not listed in Meine Touren – ${state()}") }
        assertNotNull("marked as just saved", findFresh(By.text(Txt.s(Res.string.routes_just_saved)), 5_000))
        n.pic("my-tours")

        assertTrue("the update check asked the stand-in, not GitHub", updateAsked)
        n.assertNoProblems()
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
        n.pic("after-ok")

        // the map without a network: an honest word that the map needs a connection, no wait window standing, no crash
        val offlineSign = By.text(Pattern.compile(Pattern.quote(Txt.s(Res.string.maps_first_offline)) + "|" +
            Pattern.quote(Txt.s(Res.string.maps_offline_text)) + "|" + Pattern.quote(Txt.s(Res.string.maps_sign_offline)) + ".*|" + Pattern.quote(Txt.s(Res.string.maps_card_offline))))
        val sign = findFresh(offlineSign, 60_000) ?: findFresh(By.descContains(Txt.s(Res.string.maps_first_offline)), 5_000)
        android.util.Log.i("SURVEY", "sign ${sign?.text} own ${n.ownState(own)} ui ${n.loadUi()} floats ${com.onpath.app.ui.common.Floats.blocks} top ${n.read { it.mapData.topBoxShown }} strip ${n.read { it.mapData.backgroundStripShown }} areas ${n.read { v -> v.cells.states.value.toString().take(900) }}")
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
        n.pic("map-online")
        n.assertNoProblems()
    }

    @After fun restore() = n.restore()
}
