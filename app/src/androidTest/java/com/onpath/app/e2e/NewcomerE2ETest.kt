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
import com.onpath.strings.maps_offline_text
import com.onpath.strings.nav_action_pause
import com.onpath.strings.nav_end_tour
import com.onpath.strings.nav_end_tour_title
import com.onpath.strings.nav_save_recording
import com.onpath.strings.plan_bar_go
import com.onpath.strings.plan_go_here
import com.onpath.strings.plan_maps_all_here
import com.onpath.strings.plan_maps_not_all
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
 * visible texts, Android's real permission dialog), against the real TEST map server and brouter.de. One picture per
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
 *   com.onpath.app.test/androidx.test.runner.AndroidJUnitRunner` (after `assembleDebug assembleDebugAndroidTest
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
    private var picNo = 0

    @Volatile private var feeding = true
    @Volatile private var fix = meran

    // ------------------------------------------------------------------------------------------------ tests

    @Test fun newcomerPath() {
        freshStart()
        if (locationGranted()) fail("location is already allowed in this process: NewcomerE2ETest must run first on a fresh install " +
            "(before any other class – E2EBase grants location; a revoke would kill the test process)")

        // 1 · the first page: the location, with Android's dialog behind Continue
        firstStartLocationDeniedThenGranted()

        // 2 · the first map: its honest wait window (title + bar), then the map for here
        firstMapLoads()

        // 2b · world → region → detail (onboarding scenario H1, captain 2026-12-09): each level draws, never blank
        zoomLevelsDraw()

        // 3 · the first goal: hold the map ~700 m away → „Als Ziel“
        val goal = GeoPoint(46.6680, 11.1610)
        holdOnMapAt(goal)
        val asGoal = findFresh(By.text(Pattern.compile(Pattern.quote(Txt.s(Res.string.plan_go_here)) + "|" +
            Pattern.quote(Txt.s(Res.string.search_card_set_destination)))), 10_000)
        if (asGoal == null) { pic("no-goal-menu"); fail("the hold on the map shows no „Als Ziel“ – ${state()}") }
        pic("hold-menu")
        asGoal!!.click()
        waitUntil("„Als Ziel“: the plan from my position to the goal", 10_000, onTimeout = { pic("no-plan"); state() }) { waypointCount() == 2 }

        // 4 · the route appears – along the ways once the routing data for here is there (loads by itself, brouter.de)
        waitUntil("a route along the ways", 6 * 60_000L, onTimeout = { pic("no-route"); state() }) {
            read { v -> !v.planRun.routing && v.route?.legs?.let { l -> l.isNotEmpty() && l.none { it.straight } } == true }
        }
        pause(1_500, "camera fits the new route: no observable idle signal")
        pic("route")

        // 5 · „Los geht's“ → (setup steps before a tour, answered as a person would) → Navigate
        // the button carries TalkBack's words „Let’s go · <goal>“ (primaryLabel), its shown word is „Let’s go“
        val goWord = Pattern.quote(Txt.s(Res.string.plan_bar_go)) + ".*"
        val go = findFresh(By.text(Pattern.compile(goWord)), 3_000) ?: findFresh(By.desc(Pattern.compile(goWord)), 10_000)
        if (go == null) { pic("no-go-button"); fail("no „${Txt.s(Res.string.plan_bar_go)}“ button – ${state()}") }
        go!!.click()
        startTourAsAPerson()
        val tourId = com.onpath.app.recording.RecordingService.state.value!!.tourId
        pic("navigate")

        // 6 · a short walk along the route (~150 m at 2 m/s): a real tour, not a 0 m start by mistake
        walkAlongRoute(150.0)
        waitUntil("metres recorded", 60_000, onTimeout = { pic("nothing-recorded"); state() }) {
            (com.onpath.app.recording.RecordingService.state.value?.distanceM ?: 0.0) > 80
        }
        pic("walked")

        // 7 · end: hold Stop (the hold lock) → End tour → Save tour
        holdButton(Txt.s(Res.string.nav_action_pause))
        val end = findFresh(By.text(Txt.s(Res.string.nav_end_tour)), 10_000)
        if (end == null) { pic("no-end-button"); fail("no „End tour“ after holding Stop – ${state()}") }
        pic("stopped")
        end!!.click()
        assertNotNull("„End tour?“ sheet", findFresh(By.text(Txt.s(Res.string.nav_end_tour_title)), 10_000))
        pic("end-sheet")
        pause(com.onpath.app.domain.tour.EndSheetGuard.GUARD_MS, "the sheet ignores a press in its first half second (a person looks first)")
        clickText(Txt.s(Res.string.nav_save_recording))
        val db = TourDb.get(ctx)
        waitUntil("tour saved", 30_000, onTimeout = { pic("not-saved"); state() }) {
            com.onpath.app.recording.RecordingService.state.value == null && db.getTour(tourId)?.state == "done"
        }
        assertNotNull("the box „Tour saved“", findFresh(By.text(Txt.s(Res.string.routes_track_saved)), 10_000))
        pic("tour-saved")

        // 8 · „In Meine Touren ›“ → the tour is listed, marked as just saved
        clickText(Txt.s(Res.string.routes_saved_open))
        waitUntil("Meine Touren open on Done", 10_000, onTimeout = { pic("no-my-tours"); state() }) {
            read { it.routes.open && it.routes.tab == RoutesTab.DONE }
        }
        val name = settledName(db, tourId)
        var listed = findFresh(By.text(name), 10_000)
        if (listed == null) listed = findFresh(By.text(db.getTour(tourId)!!.name), 5_000)
        if (listed == null) { pic("tour-not-listed"); fail("the tour „$name“ is not listed in Meine Touren – ${state()}") }
        assertNotNull("marked as just saved", findFresh(By.text(Txt.s(Res.string.routes_just_saved)), 5_000))
        pic("my-tours")

        assertNoProblems()
    }

    @Test fun newcomerStartOffline() {
        freshStart(online = false)

        // the first page works without a network: Continue → Android's dialog → allow. After newcomerPath in the same
        // run location is allowed already (Android's grant survives the wipe): then no location page comes – as in the app
        if (!locationGranted()) {
            assertNotNull("the location page", findFresh(By.text(Txt.s(Res.string.setup_loc_title)), 20_000))
            pic("location-page-offline")
            clickText(Txt.s(Res.string.setup_continue))
            permissionDialog("permission_allow_foreground_only_button", "allow-dialog")
        }
        closeGuide()

        // the map without a network: an honest word that the map needs a connection, no wait window standing, no crash
        val own = CellId.at(meran) ?: error("no map area at Meran")
        val offlineSign = By.text(Pattern.compile(Pattern.quote(Txt.s(Res.string.maps_first_offline)) + "|" +
            Pattern.quote(Txt.s(Res.string.maps_offline_text))))
        val sign = findFresh(offlineSign, 60_000) ?: findFresh(By.descContains(Txt.s(Res.string.maps_first_offline)), 5_000)
        if (sign == null) { pic("no-offline-word"); fail("offline first start: no word that the map needs a connection – ${state()}") }
        pic("map-offline")
        pause(10_000, "proving nothing changes by itself while offline: no spinner forever, no error, no crash")
        val ui = loadUi()
        assertTrue("offline: no loading window that stands (${ui?.kind} ${ui?.percent}%)", ui == null || ui.kind == MapLoadUi.Kind.OFFLINE)
        assertTrue("the app still runs", read { it.tourSession.mode == AppMode.PLAN })
        pic("still-offline")

        // the network is back → it carries on by itself: the map for here loads and the offline word goes
        network(true)
        waitUntil("the map for here loads after the network is back", 6 * 60_000L, onTimeout = { pic("online-not-loaded"); "own ${ownState(own).label()}; ${state()}" }) {
            val st = ownState(own)
            if (st is CellState.Failed) { pic("online-failed"); fail("the map for here failed after the network came back – ${state()}") }
            st is CellState.Ready && loadUi() == null
        }
        assertTrue("the offline word is gone", goneFresh(offlineSign, 15_000))
        pause(2_000, "the joined map is drawn: no observable idle signal")
        pic("map-online")
        assertNoProblems()
    }

    // ------------------------------------------------------------------------------------------------ steps

    /**
     * A fresh app as after an install, done by the test itself (no pm clear between methods): empty prefs, no map data,
     * no tours, no backup folder (no restore offer), an empty problem list. Location is not touched (see the class doc).
     * [online] = false: airplane mode before the start.
     */
    private fun freshStart(online: Boolean = true) {
        val emulator = device.executeShellCommand("getprop ro.kernel.qemu").trim() == "1" ||
            device.executeShellCommand("getprop ro.boot.qemu").trim() == "1"
        if (!emulator) fail("NewcomerE2ETest wipes the app's data: emulator only")
        if (BuildConfig.MAP_SERVER_KEY.isEmpty()) fail("needs a build with the TEST map key (onpath.mapKey.test) – the first map loads from the real server")
        ctx.getSharedPreferences("onpath", 0).edit().clear().commit()
        ctx.getSharedPreferences("onpath-search", 0).edit().clear().commit()
        ctx.getSharedPreferences("backup", 0).edit().clear().commit()
        TourDb.get(ctx).let { db -> (db.listTours() + db.listDeleted()).forEach { db.deleteTour(it.id) } }
        dataDir.deleteRecursively(); dataDir.mkdirs()
        forgetProcessMaps()
        device.executeShellCommand("rm -rf /sdcard/Documents/OnPath")
        Problems.clear()
        network(online)
        gpsAt(meran.lat, meran.lon)
        thread(isDaemon = true, name = "newcomer-gps") {
            while (feeding) {
                val p = fix
                device.executeShellCommand("cmd location providers set-test-provider-location gps --location ${p.lat},${p.lon} --accuracy 4")
                pause(1_000, "feeder thread: one GPS fix a second, like a receiver")
            }
        }
        wakeScreen()
        dismissSystemDialogs()
        scenario = ActivityScenario.launch(MainActivity::class.java)
        showOverLockScreen()
        var blocking = true
        scenario.onActivity { blocking = vm(it).blockingMissing.isNotEmpty() }
        if (blocking) { pic("missing-data"); fail("the missing-data screen shows: this build has no world overview (onpath.overviewAssets) – ${state()}") }
    }

    /** Location page → Continue → „Don't allow“ → the calm „No problem“ + Try again → „While using the app“ → end page → Close. */
    private fun firstStartLocationDeniedThenGranted() {
        assertNotNull("the first page is the location", findFresh(By.text(Txt.s(Res.string.setup_loc_title)), 20_000))
        pic("location-page")
        clickText(Txt.s(Res.string.setup_continue))
        permissionDialog("permission_deny_button", "dialog-deny")
        assertNotNull("after „Don't allow“: the calm word", findFresh(By.text(Txt.s(Res.string.setup_loc_denied)), 10_000))
        pic("location-denied")
        clickText(Txt.s(Res.string.setup_try_again))
        permissionDialog("permission_allow_foreground_only_button", "dialog-allow")
        waitUntil("location allowed", 10_000) { locationGranted() }
        closeGuide()
    }

    private fun locationGranted() =
        ctx.checkSelfPermission(android.Manifest.permission.ACCESS_FINE_LOCATION) == android.content.pm.PackageManager.PERMISSION_GRANTED

    /**
     * Android's own permission dialog (permission controller): [button] = its resource id, after a picture [screen].
     * Fails when it does not come.
     */
    private fun permissionDialog(button: String, screen: String) {
        val sel = By.res(Pattern.compile("com\\.(google\\.)?android\\.permissioncontroller:id/$button"))
        val b = findFresh(sel, 15_000)
        if (b == null) { pic("no-$screen"); fail("Android's permission dialog did not show ($button) – ${state()}") }
        pic(screen)
        b!!.click()
        assertTrue("the permission dialog closes", goneFresh(sel, 10_000))
    }

    /** The guide's remaining pages (e.g. the voice step) answered with „Later“, its end page closed; then the map. */
    private fun closeGuide() {
        val end = System.currentTimeMillis() + 30_000
        while (read { it.setup.setupOpen }) {
            if (System.currentTimeMillis() > end) { pic("guide-stuck"); fail("the setup guide does not close – ${state()}") }
            val close = device.findObject(By.text(Txt.s(Res.string.setup_close)))
            if (close != null) {
                val title = device.findObject(By.text(Pattern.compile(Pattern.quote(Txt.s(Res.string.setup_all_set_title)) + "|" +
                    Pattern.quote(Txt.s(Res.string.setup_some_later_title)))))
                pic(if (title != null) "guide-end" else "guide-close")
                close.click()
            } else device.findObject(By.text(Txt.s(Res.string.setup_later)))?.let { pic("guide-step"); it.click() }
            pause(700, "the next guide page comes")
        }
        waitForMap()
    }

    /**
     * After „Los geht's“ until Navigate records: the setup guide before a tour ([answerGuideBeforeTour]) and the box before
     * the start (maps of the route's margin still loading → wait; „All maps for the route are loaded“ → its „Los geht's“) –
     * the tour never starts by itself from that box (Chriss 2026-12-03), so a person taps once more.
     */
    private fun startTourAsAPerson() {
        val allHere = Txt.s(Res.string.plan_maps_all_here)
        val notAll = Txt.s(Res.string.plan_maps_not_all)
        val end = System.currentTimeMillis() + 4 * 60_000L
        var sawNotAll = false
        var tapsInBox = 0
        pause(1_500, "the guide, the box or Navigate comes after the tap")
        while (!(read { it.tourSession.mode == AppMode.NAVIGATE } && com.onpath.app.recording.RecordingService.state.value != null)) {
            if (System.currentTimeMillis() > end) { pic("no-navigate"); fail("no tour after „Los geht's“ – ${state()}") }
            when {
                read { it.setup.setupOpen } -> answerGuideBeforeTour()
                device.findObject(By.text(allHere)) != null -> {
                    if (tapsInBox++ > 3) { pic("box-go-does-nothing"); fail("„Los geht's“ in the box „$allHere“ starts nothing – ${state()}") }
                    pic("start-box-all-here")
                    // the box's own button (the top one; the sheet's button carries TalkBack's longer words)
                    device.findObjects(By.text(Txt.s(Res.string.plan_bar_go))).minByOrNull { it.visibleBounds.top }?.click()
                    pause(1_500, "the tour starts after the tap")
                }
                device.findObject(By.text(notAll)) != null -> { if (!sawNotAll) { sawNotAll = true; pic("start-box-maps-loading") }; pause(1_000, "the maps of the route load") }
                else -> pause(500, "poll interval until Navigate")
            }
        }
        android.util.Log.i("NewcomerE2E", "tour started; box seen: maps loading $sawNotAll, all here taps $tapsInBox; events: " +
            Problems.events().filter { it.area == "tour" || it.area == "setup" }.take(12).joinToString(" | ") { it.message })
    }

    /** Before a tour: notifications allowed in Android's dialog, every other step put off („Later“), as a newcomer would. */
    private fun answerGuideBeforeTour() {
        val end = System.currentTimeMillis() + 60_000
        while (read { it.setup.setupOpen }) {
            if (System.currentTimeMillis() > end) { pic("tour-guide-stuck"); fail("the setup guide before the tour does not close – ${state()}") }
            if (read { it.setup.setupGuide?.current } == CheckId.NOTIFICATIONS && device.findObject(By.text(Txt.s(Res.string.setup_continue))) != null) {
                pic("tour-guide-notifications")
                clickText(Txt.s(Res.string.setup_continue))
                val allow = findFresh(By.res(Pattern.compile("com\\.(google\\.)?android\\.permissioncontroller:id/permission_allow_button")), 10_000)
                if (allow != null) { pic("notifications-dialog"); allow.click() }
            } else {
                val later = device.findObject(By.text(Txt.s(Res.string.setup_later)))
                val close = device.findObject(By.text(Txt.s(Res.string.setup_close)))
                when {
                    later != null -> { pic("tour-guide-step"); later.click() }
                    close != null -> { pic("tour-guide-end"); close.click() }
                }
            }
            pause(800, "the next guide page comes")
        }
    }

    /** The first map's wait window: sampled until the map for here is there; title and bar seen on the screen. */
    private fun firstMapLoads() {
        val own = CellId.at(meran) ?: error("no map area at Meran")
        val t0 = SystemClock.uptimeMillis()
        var windowSeen = false
        var titleSeen = false
        var barSeen = false
        var half = false
        var shownTitle: String? = null
        var last = -1
        while (true) {
            val ui = loadUi()
            if (ui != null) {
                if (ui.kind == MapLoadUi.Kind.FAILED) { pic("map-failed"); fail("the first map failed: ${ui.reason} – ${state()}") }
                windowSeen = true
                if (ui.percent < last) fail("the wait window's percent went back: $last → ${ui.percent}")
                last = ui.percent
                if (!titleSeen && device.findObject(By.text(ui.title)) != null) { titleSeen = true; shownTitle = ui.title }
                if (!barSeen && device.findObject(By.clazz("android.widget.ProgressBar")) != null) barSeen = true
                if (titleSeen && barSeen && !half) { half = true; pic("first-map-window-${ui.percent}") }
            }
            if (ownState(own) is CellState.Ready && ui == null) break
            if (SystemClock.uptimeMillis() - t0 > 6 * 60_000L) { pic("first-map-timeout"); fail("the map for here not there within 6 min – own ${ownState(own).label()}; ${state()}") }
            pause(250, "sampling interval of the wait window")
        }
        android.util.Log.i("NewcomerE2E", "first map after ${(SystemClock.uptimeMillis() - t0) / 1000.0} s; window $windowSeen, title $titleSeen, bar $barSeen")
        assertTrue("the first map's wait window never showed", windowSeen)
        assertTrue("the wait window's title was not on the screen", titleSeen)
        assertTrue("the wait window's bar was not on the screen", barSeen)
        // the window leaves the screen too, not only the app's state (a person sees the map, not a full bar standing)
        if (!goneFresh(By.text(shownTitle!!), 15_000)) { pic("first-map-window-stays"); fail("the map for here is there but its window „$shownTitle“ stays on the screen – ${state()}") }
        pause(2_000, "the joined map is drawn: no observable idle signal")
        pic("first-map")
    }

    /**
     * The newcomer zooms out to the world and back in (onboarding scenario H1): at the world (z4), the region (z8) and the
     * detail (z15) at Meran the map draws features – never a blank map at any level. The camera is set as a person's
     * pinch would leave it; afterwards it goes back where it was, so the next step meets the map as before.
     */
    private fun zoomLevelsDraw() {
        var before: org.maplibre.android.camera.CameraPosition? = null
        onMap { m -> before = m.cameraPosition }
        for ((zoom, level) in listOf(4.0 to "world", 8.0 to "region", 15.0 to "detail")) {
            onMap { m -> m.moveCamera(org.maplibre.android.camera.CameraUpdateFactory.newLatLngZoom(org.maplibre.android.geometry.LatLng(meran.lat, meran.lon), zoom)) }
            var drawn = 0
            val (w, h) = mapSize()
            waitUntil("the $level level (z${zoom.toInt()}) draws", 30_000, onTimeout = { pic("blank-$level"); "nothing drawn at z$zoom – ${state()}" }) {
                onMap { m ->
                    drawn = try {
                        m.queryRenderedFeatures(android.graphics.RectF(0f, 0f, w, h)).size
                    } catch (e: Exception) {
                        android.util.Log.i("NewcomerE2E", "features not readable yet: $e"); 0 // expected: the style is still loading – asked again
                    }
                }
                drawn > 0
            }
            pic("zoom-$level")
        }
        before?.let { b -> onMap { m -> m.moveCamera(org.maplibre.android.camera.CameraUpdateFactory.newCameraPosition(b)) } }
        pause(1_000, "the camera back where it was: no observable idle signal")
    }

    /**
     * A finger held on the map where [p] shows. Not in the open map (above the sheet, clear of the buttons): the map is
     * dragged there first by a real slow swipe, as a person pans.
     */
    private fun holdOnMapAt(p: GeoPoint) {
        val (w, h) = mapSize()
        fun open(s: Pair<Float, Float>) = s.first in w * 0.15f..w * 0.75f && s.second in h * 0.22f..h * 0.45f
        var xy = onScreen(p)
        repeat(4) {
            if (open(xy)) return@repeat
            val tx = w * 0.45f; val ty = h * 0.33f
            // a drag from a free spot by the wanted offset; limited to the screen so the finger stays on the map
            val fx = (w / 2f).coerceIn(w * 0.2f, w * 0.8f); val fy = h * 0.35f
            val dx = (tx - xy.first).coerceIn(-w * 0.35f, w * 0.35f); val dy = (ty - xy.second).coerceIn(-h * 0.25f, h * 0.25f)
            device.swipe(fx.toInt(), fy.toInt(), (fx + dx).toInt(), (fy + dy).toInt(), 60)
            pause(1_200, "the drag settles (no fling)")
            xy = onScreen(p)
        }
        if (!open(xy)) { pic("goal-not-on-map"); fail("the goal $p is not in the open map after dragging (screen $xy) – ${state()}") }
        hold(xy.first, xy.second, takeAddMenu = false)
    }

    /** Screen position of [p] as MapLibre shows it now. */
    private fun onScreen(p: GeoPoint): Pair<Float, Float> {
        var r = 0f to 0f
        val done = java.util.concurrent.CountDownLatch(1)
        scenario.onActivity { a ->
            val mv = mapView(a)!!
            val loc = IntArray(2).also { mv.getLocationOnScreen(it) }
            mv.getMapAsync { m -> m.projection.toScreenLocation(org.maplibre.android.geometry.LatLng(p.lat, p.lon)).let { r = (loc[0] + it.x) to (loc[1] + it.y) }; done.countDown() }
        }
        done.await(5, java.util.concurrent.TimeUnit.SECONDS)
        return r
    }

    /** Moves the GPS fix along the followed route for [metres], ~2 m a second (a brisk walk). */
    private fun walkAlongRoute(metres: Double) {
        val line = read { v -> v.route?.legs?.flatMap { it.points } }.orEmpty()
        assertTrue("a route to walk", line.size >= 2)
        val cum = Geo.cumulative(line)
        var d = 0.0
        while (d <= metres.coerceAtMost(cum.last())) {
            val i = cum.indexOfLast { it <= d }.coerceAtMost(line.size - 2)
            val f = if (cum[i + 1] > cum[i]) (d - cum[i]) / (cum[i + 1] - cum[i]) else 0.0
            fix = GeoPoint(line[i].lat + (line[i + 1].lat - line[i].lat) * f, line[i].lon + (line[i + 1].lon - line[i].lon) * f)
            d += 2.0
            pause(1_000, "walking pace: 2 m a second")
        }
    }

    /** The tour's name once the place name (in the background, after the date name) settled. */
    private fun settledName(db: TourDb, tourId: Long): String {
        var name = db.getTour(tourId)!!.name
        val until = System.currentTimeMillis() + 15_000
        while (System.currentTimeMillis() < until) {
            pause(1_000, "poll interval while the tour name settles")
            val now = db.getTour(tourId)!!.name
            if (now == name && !now.startsWith("Tour ")) break
            name = now
        }
        return name
    }

    /**
     * The map store and the routing data loader are one per app process ([AppCells], [AppRouting]) and keep what they read
     * at their start: after a wiped data folder they would still list the map areas of the test before. Without a pm clear
     * between tests (connectedDebugAndroidTest runs all in one process) they are dropped here – the old map store's worker
     * stopped – so the next start reads the empty folder like a fresh install (as MapBackgroundE2ETest swaps AppCells).
     */
    private fun forgetProcessMaps() {
        val cellsField = AppCells::class.java.getDeclaredField("instance").apply { isAccessible = true }
        (cellsField.get(AppCells) as? MapCells)?.let { old ->
            (MapCells::class.java.getDeclaredField("scope").apply { isAccessible = true }.get(old) as CoroutineScope).cancel()
        }
        cellsField.set(AppCells, null)
        AppRouting::class.java.getDeclaredField("instance").apply { isAccessible = true }.set(AppRouting, null)
    }

    /** Wi-Fi + mobile data on/off (airplane mode, emulator). */
    private fun network(on: Boolean) {
        device.executeShellCommand("cmd connectivity airplane-mode ${if (on) "disable" else "enable"}")
        if (on) { device.executeShellCommand("svc wifi enable"); device.executeShellCommand("svc data enable") }
        pause(3_000, "the phone's network change reaches the app")
    }

    /** Nothing in the problem list but perf (the emulator's speed) and plain info. */
    private fun assertNoProblems() {
        val bad = Problems.snapshot().filter { it.level != Problems.Level.INFO && it.area != "perf" }
        assertTrue("problems on the newcomer path: ${bad.joinToString(" | ") { "${it.level} ${it.area}: ${it.message}" }}", bad.isEmpty())
    }

    // ------------------------------------------------------------------------------------------------ reading (wait / check only)

    private fun <T> read(f: (com.onpath.app.ui.AppViewModel) -> T): T {
        var r: T? = null
        scenario.onActivity { r = f(vm(it)) }
        @Suppress("UNCHECKED_CAST") return r as T
    }

    private fun loadUi(): MapLoadUi? = read { v -> v.mapData.mapLoadUi(v.cells.states.value, SystemClock.uptimeMillis()) }

    private fun ownState(own: CellId): CellState = read { v ->
        v.cells.states.value[own]?.takeIf { it != CellState.None } ?: if (v.cells.installed.value.any { it.id == own }) CellState.Ready("") else CellState.None
    }

    /** One picture of the screen: /sdcard/e2e/neuanfang-<test>-<nn>-<screen>.png. */
    private fun pic(screen: String) {
        picNo++
        device.waitForIdle(1_000)
        device.executeShellCommand("mkdir -p /sdcard/e2e")
        device.executeShellCommand("screencap -p /sdcard/e2e/neuanfang-${testName.methodName}-${"%02d".format(picNo)}-$screen.png")
    }

    @After fun restore() {
        feeding = false
        try { if (launched) scenario.onActivity { if (vm(it).recState.value != null) vm(it).tourEnd.stopRecording() } } catch (_: Exception) {} // expected: app already closed
        network(true) // never leave the emulator offline
        // the next class in the same run (FirstMapDownloadE2ETest) starts without this test's map areas and routing data
        dataDir.deleteRecursively(); dataDir.mkdirs()
        forgetProcessMaps()
    }

}
