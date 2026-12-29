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
import com.onpath.strings.common_ok
import com.onpath.strings.maps_first_offline
import com.onpath.strings.maps_first_goes_on
import com.onpath.strings.maps_offline_text
import com.onpath.strings.nav_action_pause
import com.onpath.strings.nav_end_tour
import com.onpath.strings.nav_end_tour_title
import com.onpath.strings.nav_save_recording
import com.onpath.strings.plan_back_to_plan
import com.onpath.strings.plan_bar_go
import com.onpath.strings.plan_go_with_gaps
import com.onpath.strings.plan_go_here
import com.onpath.strings.plan_maps_complete
import com.onpath.strings.plan_wait_maps
import com.onpath.strings.routes_just_saved
import com.onpath.strings.routes_saved_open
import com.onpath.strings.routes_track_saved
import com.onpath.strings.search_card_set_destination
import com.onpath.strings.setup_all_set_title
import com.onpath.strings.setup_close
import com.onpath.strings.setup_continue
import com.onpath.strings.setup_later
import com.onpath.strings.setup_notif_none
import com.onpath.strings.setup_loc_denied
import com.onpath.strings.setup_loc_title
import com.onpath.strings.setup_some_later_title
import com.onpath.strings.setup_try_again
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.cancel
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
 * The newcomer's steps (NewcomerE2ETest, the full suite's flow 1): a fresh app as after an install, Android's location
 * dialog, the setup guide, the first map from the TEST map server, the zoom levels, the start of a tour as a person, a walk
 * by the test GPS provider, the end. [here] = where the phone is (the first map's area). Real taps; the view model is read
 * only to wait and to check.
 */
class NewcomerSteps(private val h: E2EBase.Hands, private val here: GeoPoint) {
    private val ctx get() = InstrumentationRegistry.getInstrumentation().targetContext
    private val meran get() = here
    private var picNo = 0

    @Volatile private var feeding = false
    /** The test GPS fix the feeder sends once a second ([feedGps]); a walk moves it. */
    @Volatile var fix = here

    // E2EBase's helpers, through [h]
    private val device get() = h.device
    private val dataDir get() = h.dataDir
    private val launched get() = h.launched
    private fun findFresh(s: androidx.test.uiautomator.BySelector, timeoutMs: Long) = h.findFresh(s, timeoutMs)
    private fun goneFresh(s: androidx.test.uiautomator.BySelector, timeoutMs: Long) = h.goneFresh(s, timeoutMs)
    private fun waitUntil(what: String, timeoutMs: Long = 10_000, onTimeout: () -> String = { "" }, cond: () -> Boolean) = h.waitUntil(what, timeoutMs, onTimeout, cond)
    private fun pause(ms: Long, why: String) = h.pause(ms, why)
    private fun state() = h.state()
    private fun clickText(t: String) = h.clickText(t)
    private fun hold(x: Float, y: Float, takeAddMenu: Boolean) = h.hold(x, y, takeAddMenu = takeAddMenu)
    private fun onMap(block: (org.maplibre.android.maps.MapLibreMap) -> Unit) = h.onMap(block)
    private fun mapSize() = h.mapSize()
    private fun waitForMap() { h.waitForMap(); h.watchFrames() }

    /** The test GPS provider at [here], then one fix a second from [fix] (a feeder thread; idempotent). */
    fun feedGps() {
        h.gpsAt(fix.lat, fix.lon)
        if (feeding) return
        feeding = true
        thread(isDaemon = true, name = "newcomer-gps") {
            while (feeding) {
                val p = fix
                device.executeShellCommand("cmd location providers set-test-provider-location gps --location ${p.lat},${p.lon} --accuracy 4")
                pause(1_000, "feeder thread: one GPS fix a second, like a receiver")
            }
        }
    }

    /** The feeder stops. */
    fun stopGps() { feeding = false }

    // ------------------------------------------------------------------------------------------------ steps

    /**
     * A fresh app as after an install, done by the test itself (no pm clear between methods): empty prefs, no map data,
     * no tours, no backup folder (no restore offer), an empty problem list. Location is not touched (see the class doc).
     * [online] = false: airplane mode before the start.
     */
    fun freshStart(online: Boolean = true) {
        val emulator = device.executeShellCommand("getprop ro.kernel.qemu").trim() == "1" ||
            device.executeShellCommand("getprop ro.boot.qemu").trim() == "1"
        // a real phone only when the runner says it is a pure test phone (full-suite.sh --device pixel: the Pixel 7, Chriss 2026-12-11)
        val testPhone = InstrumentationRegistry.getArguments().getString("suite_wipe") == "1"
        if (!emulator && !testPhone) fail("${h.testClass} wipes the app's data: emulator or the test Pixel (-e suite_wipe 1) only")
        WipeGuard.check()
        if (BuildConfig.MAP_SERVER_KEY.isEmpty()) fail("needs a build with the TEST map key (onpath.mapKey.test) – the first map loads from the real server")
        ctx.getSharedPreferences("onpath", 0).edit().clear().commit()
        ctx.getSharedPreferences("onpath-search", 0).edit().clear().commit()
        ctx.getSharedPreferences("backup", 0).edit().clear().commit()
        TourDb.get(ctx).let { db -> (db.listTours() + db.listDeleted()).forEach { db.deleteTour(it.id) } }
        dataDir.deleteRecursively(); dataDir.mkdirs()
        forgetProcessMaps()
        // this build's backup folder: no shell here, so find matches the name – a space as "?" – and removes it
        device.executeShellCommand("find /sdcard/Documents -maxdepth 1 -name ${com.onpath.app.backup.BackupFolder.NAME.replace(' ', '?')} -exec rm -rf {} +")
        Problems.clear()
        network(online)
        fix = meran
        feedGps()
        h.networkPositionAt(meran.lat, meran.lon)
        h.voiceQuietButOn()
        // a phone asked before: after one "Don't allow" Android's dialog has another button (…deny_and_dont_ask_again_button) and
        // a second refusal is final – a fresh app was never asked (Pixel 7, 2026-12-26). The grant itself stays as it is.
        for (p in listOf("ACCESS_FINE_LOCATION", "ACCESS_COARSE_LOCATION"))
            device.executeShellCommand("pm clear-permission-flags ${ctx.packageName} android.permission.$p user-set user-fixed")
        h.wakeScreen()
        h.dismissSystemDialogs()
        h.startActivity()
        var blocking = true
        h.onActivity { blocking = h.vm(it).blockingMissing.isNotEmpty() }
        if (blocking) { pic("missing-data"); fail("the missing-data screen shows: this build has no world overview (onpath.overviewAssets) – ${state()}") }
    }

    /** The welcome page, the very first screen of a fresh app → „Los geht's“. */
    fun welcomePage() {
        val go = findFresh(By.text(Txt.s(Res.string.plan_bar_go)), 20_000)
        if (go == null || !read { it.setup.welcomeOpen }) { pic("no-welcome-page"); fail("a fresh app does not start with the welcome page – ${state()}") }
        pic("welcome-page")
        go!!.click()
        waitUntil("„Los geht's“ closes the welcome page", 10_000) { !read { it.setup.welcomeOpen } }
    }

    /** Location page → Continue → „Don't allow“ → the calm „No problem“ + Try again → „While using the app“ → end page → Close. */
    fun firstStartLocationDeniedThenGranted() {
        welcomePage()
        assertNotNull("the page after the welcome is the location", findFresh(By.text(Txt.s(Res.string.setup_loc_title)), 20_000))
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

    /** Location page → Continue → „While using the app“ → the guide closed; nothing when location is allowed already. */
    fun firstStartLocationAllowed() {
        if (!locationGranted()) {
            welcomePage()
            assertNotNull("the page after the welcome is the location", findFresh(By.text(Txt.s(Res.string.setup_loc_title)), 20_000))
            pic("location-page")
            clickText(Txt.s(Res.string.setup_continue))
            permissionDialog("permission_allow_foreground_only_button", "dialog-allow")
            waitUntil("location allowed", 10_000) { locationGranted() }
        }
        closeGuide()
    }

    fun locationGranted() =
        ctx.checkSelfPermission(android.Manifest.permission.ACCESS_FINE_LOCATION) == android.content.pm.PackageManager.PERMISSION_GRANTED

    /**
     * Android's own permission dialog (permission controller): [button] = its resource id, after a picture [screen].
     * Fails when it does not come.
     */
    fun permissionDialog(button: String, screen: String) {
        h.requireUnlocked("Android's permission dialog")
        val sel = By.res(Pattern.compile("com\\.(google\\.)?android\\.permissioncontroller:id/$button"))
        val b = findFresh(sel, 15_000)
        if (b == null) { pic("no-$screen"); fail("Android's permission dialog did not show ($button) – ${state()}") }
        pic(screen)
        b!!.click()
        assertTrue("the permission dialog closes", goneFresh(sel, 10_000))
    }

    /** The guide's remaining pages (e.g. the voice step) answered with „Later“, its end page closed; then the map. */
    fun closeGuide() {
        if (read { it.setup.welcomeOpen }) welcomePage()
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
     * the start (maps of the route's margin still loading): „Auf Karten warten“ closes it, Plan says „Karten vollständig“ once all
     * are here, and its „Los geht's“ starts the tour (Chriss 2026-12-27). The box left open: [theTourStartsInThePocket].
     */
    fun startTourAsAPerson() {
        val end = System.currentTimeMillis() + 4 * 60_000L
        var sawNotAll = false
        var waited = false
        pause(1_500, "the guide, the box or Navigate comes after the tap")
        while (!(read { it.tourSession.mode == AppMode.NAVIGATE } && com.onpath.app.recording.RecordingService.state.value != null)) {
            if (System.currentTimeMillis() > end) { pic("no-navigate"); fail("no tour after „Los geht's“ – ${state()}") }
            when {
                read { it.setup.setupOpen } -> answerGuideBeforeTour()
                read { it.tourSession.startBox != null } -> {
                    if (!sawNotAll) { sawNotAll = true; pic("start-box-maps-loading") }
                    pause(1_000, "the box takes no tap in its first half second; the maps of the route load")
                    device.findObject(By.text(Txt.s(Res.string.plan_wait_maps)))?.let { it.click(); waited = true; pause(500, "the box goes") }
                }
                read { it.tourSession.mapsComplete } && device.findObject(By.text(Txt.s(Res.string.plan_maps_complete))) != null -> {
                    pic("maps-complete")
                    assertTrue("no tour by itself, nothing recorded while waiting", com.onpath.app.recording.RecordingService.state.value == null && !com.onpath.app.recording.RecordingService.waiting)
                    pause(700, "the window takes no tap in its first half second")
                    // the plan sheet's own „Los geht's“ lies covered below: the window's is the one with the bare word beside „Später“
                    val later = device.findObject(By.text(Txt.s(Res.string.setup_later))).visibleBounds
                    device.findObjects(By.text(Txt.s(Res.string.plan_bar_go))).minByOrNull { kotlin.math.abs(it.visibleBounds.centerY() - later.centerY()) }!!.click()
                    pause(1_500, "the tour starts after the tap")
                }
                else -> pause(500, "poll interval until Navigate")
            }
        }
        android.util.Log.i("NewcomerE2E", "tour started; box seen: maps loading $sawNotAll, waited in Plan $waited; events: " +
            Problems.events().filter { it.area == "tour" || it.area == "setup" }.take(12).joinToString(" | ") { it.message })
    }

    /** Maps of the route are missing and no network is there (all areas but the one the phone is in are taken off the phone again). */
    fun mapsOfTheRouteMissing() {
        network(false)
        val own = CellId.at(meran)
        val gone = read { v -> v.cells.installed.value.map { it.id }.filter { it != own }.also { v.cells.delete(it, "test: maps of the route missing") } }
        waitUntil("Plan knows that maps of the route are missing", 60_000, onTimeout = { pic("maps-not-missing"); "removed $gone; ${state()}" }) {
            read { v -> v.offlineReady?.state.let { it != null && it != com.onpath.app.domain.OfflineReady.State.READY } && v.cells.installed.value.none { it.id in gone } }
        }
        android.util.Log.i("NewcomerE2E", "taken off the phone: $gone")
    }

    /**
     * After „Los geht's“ with maps missing: the box, then the phone goes into the pocket (screen off, locked) and the network comes
     * back later. The APP starts the tour once the maps are here – nobody touches the phone – and the track begins with the tap.
     */
    fun theTourStartsInThePocket() {
        val service = com.onpath.app.recording.RecordingService
        val end = System.currentTimeMillis() + 90_000
        while (!service.waiting) {
            if (System.currentTimeMillis() > end || service.state.value != null) { pic("no-start-box"); fail("„Los geht's“ with maps missing: no waiting start – ${state()}") }
            if (read { it.setup.setupOpen }) answerGuideBeforeTour() else pause(300, "poll interval until the start waits")
        }
        waitForTheMapsInPlan()
        moreTapsOnLosGehtsChangeNothing()
        val tap = System.currentTimeMillis()
        assertTrue("the box shows that maps are missing", read { it.tourSession.startBox?.mapsMissing } == true)
        pic("start-box-maps-missing")
        device.sleep()
        waitUntil("the app is behind the lock screen", 15_000) { !com.onpath.app.recording.AppVisibility.visible }
        pause(20_000, "in the pocket without a network, longer than Android counts the app as just seen")
        assertTrue("it waits and records", service.waiting && service.state.value == null)
        network(true)
        waitUntil("the app starts the tour by itself once the maps are here", 4 * 60_000L, onTimeout = { trail() }) { service.state.value != null }
        assertTrue("nobody woke the phone", !device.isScreenOn && !com.onpath.app.recording.AppVisibility.visible)
        assertTrue("it started because the maps came, not without them: ${trail()}", Problems.events().any { it.area == "tour" && "all maps are here" in it.message })
        val id = service.state.value!!.tourId
        val first = TourDb.get(ctx).loadSegments(id).first().first().timeMs!!
        assertTrue("the track begins with the tap (${first - tap} ms after it)", first - tap < 15_000)
        android.util.Log.i("NewcomerE2E", "started in the pocket ${(System.currentTimeMillis() - tap) / 1000} s after the tap, first point ${first - tap} ms after it; ${trail()}")
        h.wakeScreen()
        waitUntil("Navigate when the phone is taken out", 15_000, onTimeout = { pic("no-navigate"); state() }) { read { it.tourSession.mode == AppMode.NAVIGATE } }
    }

    /**
     * Chriss 2026-12-27: the network is back while the box is open, so the maps load and its way out reads „Auf Karten warten“. Tapped: the
     * box goes, nothing is recorded, and once all maps are here Plan says „Karten vollständig“ – no tour begins by itself. „Später“
     * closes it. Then the maps are taken away again and „Los geht's“ opens the box anew, for the steps after this one.
     */
    private fun waitForTheMapsInPlan() {
        val service = com.onpath.app.recording.RecordingService
        network(true)
        waitUntil("„Auf Karten warten“ once the maps load", 60_000, onTimeout = { pic("no-wait-button"); "${state()}; ${trail()}" }) {
            device.findObject(By.text(Txt.s(Res.string.plan_wait_maps))) != null
        }
        pic("start-box-maps-loading")
        clickText(Txt.s(Res.string.plan_wait_maps))
        waitUntil("the box goes, nothing is recorded", 5_000, onTimeout = { pic("box-stays"); "${state()}; ${trail()}" }) {
            read { it.tourSession.startBox == null } && !service.waiting
        }
        pic("waiting-in-plan")
        waitUntil("„Karten vollständig“ in Plan", 3 * 60_000L, onTimeout = { pic("no-maps-complete"); "${state()}; ${trail()}" }) {
            device.findObject(By.text(Txt.s(Res.string.plan_maps_complete))) != null
        }
        pause(3_000, "proving that no tour begins by itself")
        assertTrue("the start is the user's: ${trail()}", service.state.value == null && !service.waiting && read { it.tourSession.mode == AppMode.PLAN })
        pic("maps-complete")
        clickText(Txt.s(Res.string.setup_later))
        waitUntil("„Später“ closes it", 5_000, onTimeout = { state() }) { read { !it.tourSession.mapsComplete } }
        mapsOfTheRouteMissing()
        val word = Pattern.quote(Txt.s(Res.string.plan_bar_go)) + ".*"
        val go = findFresh(By.text(Pattern.compile(word)), 3_000) ?: findFresh(By.desc(Pattern.compile(word)), 10_000)
        if (go == null) { pic("no-go-button"); fail("after „Später“: no „Los geht's“ on the plan – ${state()}") }
        go!!.click()
        waitUntil("the box again", 15_000, onTimeout = { pic("no-second-box"); "${state()}; ${trail()}" }) { service.waiting }
    }

    /**
     * Chriss 2026-12-26: the box before the start takes the place of the card „Los geht’s“ was tapped on. A double tap there must
     * neither cancel nor confirm it: the box stays, no tour starts. The finger goes on tapping until the box has been there for
     * 400 ms, so some taps meet its button however slow the emulator is.
     */
    private fun moreTapsOnLosGehtsChangeNothing() {
        val service = com.onpath.app.recording.RecordingService
        fun box() = read { it.tourSession.startBox != null }
        val before = read { it.plan.points.toList() }
        pause(1_000, "the box takes no tap in its first half second")
        clickText(Txt.s(Res.string.plan_back_to_plan)) // no network: nothing loads to wait for
        waitUntil("„Zurück zum Plan“ closes the box", 5_000, onTimeout = { state() }) { !box() && !service.waiting }
        pause(500, "the plan's card is back")
        val word = Pattern.quote(Txt.s(Res.string.plan_bar_go)) + ".*" // the plan's button carries TalkBack's „Let’s go · <goal>“
        val button = findFresh(By.text(Pattern.compile(word)), 3_000) ?: findFresh(By.desc(Pattern.compile(word)), 10_000)
        if (button == null) { pic("no-go-button"); fail("„Zurück zum Plan“ in the box: no „Los geht's“ on the plan – ${state()}") }
        val go = button!!.visibleCenter
        val hands = InstrumentationRegistry.getInstrumentation().uiAutomation
        fun tap() {
            val down = SystemClock.uptimeMillis()
            for ((action, at) in listOf(android.view.MotionEvent.ACTION_DOWN to down, android.view.MotionEvent.ACTION_UP to down + 40)) {
                pause((at - SystemClock.uptimeMillis()).coerceAtLeast(0), "a finger's tap")
                val e = android.view.MotionEvent.obtain(down, at, action, go.x.toFloat(), go.y.toFloat(), 0)
                e.source = android.view.InputDevice.SOURCE_TOUCHSCREEN
                hands.injectInputEvent(e, false); e.recycle()
            }
        }
        var seen = false
        var end = SystemClock.uptimeMillis() + 15_000
        while (SystemClock.uptimeMillis() <= end) {
            tap()
            pause(60, "a double tap's pause")
            if (!seen && (box() || service.state.value != null)) { seen = true; end = SystemClock.uptimeMillis() + 360 }
        }
        busyPhoneHandsTapsOnLate(::tap)
        pause(1_000, "proving the taps did nothing to the box")
        if (!box() || !service.waiting || service.state.value != null) { pic("double-tap"); fail("more taps on „Los geht's“ changed the box: there ${box()}, waiting ${service.waiting}, tour started ${service.state.value != null} – ${trail()}") }
        assertTrue("the plan stays", read { it.plan.points.toList() } == before)
        // the case is real: the box's own „Los geht’s“ (the one beside „Zurück zum Plan“) is where that finger was
        val back = findFresh(By.text(Txt.s(Res.string.plan_back_to_plan)), 5_000)!!.visibleBounds
        val under = device.findObjects(By.text(Txt.s(Res.string.plan_go_with_gaps))).map { it.visibleBounds }.minByOrNull { kotlin.math.abs(it.centerY() - back.centerY()) }!!
        assertTrue("under the finger lies the box's own „Los geht’s“, never „Zurück zum Plan“ (finger $go, Los geht's $under, Zurück $back)",
            go.y in under.top - 60..under.bottom + 60 && go.x > back.right)
        android.util.Log.i("NewcomerE2E", "double tap: finger $go, Los geht's $under, Zurück $back; ${trail()}")
    }

    /**
     * GitHub 2026-12-28: the phone was busy just when the box stood still, and the taps from before came in after the guard's half
     * second – the tour started. Here the app is held up on purpose: a tap within that half second, handed on after it.
     */
    private fun busyPhoneHandsTapsOnLate(tap: () -> Unit) {
        val still = java.util.concurrent.atomic.AtomicLong(0)
        val held = java.util.concurrent.CountDownLatch(1)
        val end = SystemClock.uptimeMillis() + 5_000
        val main = android.os.Handler(android.os.Looper.getMainLooper())
        fun look() {
            val since = com.onpath.app.ui.common.Floats.drawn?.stillSinceMs ?: Long.MAX_VALUE
            if (since == Long.MAX_VALUE && SystemClock.uptimeMillis() < end) { main.postDelayed(::look, 10); return }
            still.set(since); held.countDown()
            if (since != Long.MAX_VALUE) SystemClock.sleep(900) // the app is busy
        }
        main.post(::look)
        assertTrue("the box stands still", held.await(10, java.util.concurrent.TimeUnit.SECONDS) && still.get() != Long.MAX_VALUE)
        val after = SystemClock.uptimeMillis() - still.get()
        // later than that a tap may be meant: nothing to prove then
        if (after < 350) tap()
        android.util.Log.i("NewcomerE2E", "busy phone: the box stood still $after ms before the late tap" + if (after < 350) "" else " – too late, not tapped")
    }

    private fun trail() = Problems.events().filter { it.area == "tour" || it.area == "recording" || it.area == "cells" }.take(25).joinToString(" | ") { it.message }

    /** Before a tour: notifications allowed in Android's dialog, every other step put off („Later“), as a newcomer would. */
    fun answerGuideBeforeTour() {
        val end = System.currentTimeMillis() + 60_000
        while (read { it.setup.setupOpen }) {
            if (System.currentTimeMillis() > end) { pic("tour-guide-stuck"); fail("the setup guide before the tour does not close – ${state()}") }
            val guide = read { it.setup.setupGuide }
            if (guide?.current == CheckId.NOTIFICATIONS && guide.note == null) {
                // the guide's state is there before its page is drawn: „Weiter“ is waited for – a look too early once took „Später“
                if (findFresh(By.text(Txt.s(Res.string.setup_continue)), 5_000) == null) continue
                pic("tour-guide-notifications")
                clickText(Txt.s(Res.string.setup_continue))
                val allow = findFresh(By.res(Pattern.compile("com\\.(google\\.)?android\\.permissioncontroller:id/permission_allow_button")), 10_000)
                if (allow != null) { pic("notifications-dialog"); allow.click() }
            } else if (guide?.note == CheckId.NOTIFICATIONS) {
                // put off: the page says once what that means, its one button OK goes on
                assertNotNull("notifications put off: the page says what that means", findFresh(By.text(Txt.s(Res.string.setup_notif_none)), 5_000))
                pic("tour-guide-put-off")
                clickText(Txt.s(Res.string.common_ok))
                waitUntil("OK goes on from the put-off notifications", 10_000, onTimeout = { pic("tour-guide-ok-stuck"); state() }) { read { it.setup.setupGuide?.note } == null }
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

    /**
     * The first map's wait window: sampled until the map for here is there; title and bar seen on the screen. [timeoutMs]:
     * the hard limit. [stallMs] (the full suite): red already when the loading shows no progress that long – an area the
     * TEST server has not built yet takes minutes, no error; [expectedMs]: only a log line when passed (an area built).
     */
    fun firstMapLoads(timeoutMs: Long = 6 * 60_000L, stallMs: Long? = null, expectedMs: Long? = null) {
        val own = CellId.at(meran) ?: error("no map area at Meran")
        val t0 = SystemClock.uptimeMillis()
        var windowSeen = false
        var titleSeen = false
        var barSeen = false
        var whySeen = false
        var half = false
        var shownTitle: String? = null
        var last = -1
        var progress: Any? = null
        var changed = t0
        var over = false
        while (true) {
            val ui = loadUi()
            val p = ui to read { v -> v.cells.states.value.toMap() }
            if (p != progress) { progress = p; changed = SystemClock.uptimeMillis() }
            if (expectedMs != null && !over && SystemClock.uptimeMillis() - t0 > expectedMs) {
                over = true
                android.util.Log.i(WAIT_TAG, "over the expectation for an area already built (${expectedMs / 1000} s), still loading: the first map – ${ownState(own).label()}")
            }
            if (stallMs != null && SystemClock.uptimeMillis() - changed > stallMs) {
                pic("first-map-stalled")
                fail("the map for here shows no progress for ${stallMs / 1000} s – own ${ownState(own).label()}, window $ui; ${state()}")
            }
            if (ui != null) {
                if (ui.kind == MapLoadUi.Kind.FAILED) { pic("map-failed"); fail("the first map failed: ${ui.reason} – ${state()}") }
                windowSeen = true
                if (ui.percent < last) fail("the wait window's percent went back: $last → ${ui.percent}")
                last = ui.percent
                if (!titleSeen && device.findObject(By.text(ui.title)) != null) { titleSeen = true; shownTitle = ui.title }
                if (!barSeen && device.findObject(By.clazz("android.widget.ProgressBar")) != null) barSeen = true
                if (!whySeen && device.findObject(By.text(Txt.s(Res.string.maps_first_goes_on))) != null) whySeen = true
                if (titleSeen && barSeen && !half) { half = true; pic("first-map-window-${ui.percent}") }
            }
            if (ownState(own) is CellState.Ready && ui == null) break
            if (SystemClock.uptimeMillis() - t0 > timeoutMs) { pic("first-map-timeout"); fail("the map for here not there within ${timeoutMs / 1000} s – own ${ownState(own).label()}; ${state()}") }
            pause(250, "sampling interval of the wait window")
        }
        android.util.Log.i("NewcomerE2E", "first map after ${(SystemClock.uptimeMillis() - t0) / 1000.0} s; window $windowSeen, title $titleSeen, bar $barSeen")
        android.util.Log.i(WAIT_TAG, "took ${SystemClock.uptimeMillis() - t0} ms: the first map")
        assertTrue("the first map's wait window never showed", windowSeen)
        assertTrue("the wait window's title was not on the screen", titleSeen)
        assertTrue("the wait window's bar was not on the screen", barSeen)
        assertTrue("the first map's wait was not its own sheet (it goes on with „OK“)", whySeen)
        // the window leaves the screen too, not only the app's state (a person sees the map, not a full bar standing)
        if (!goneFresh(By.text(shownTitle!!), 15_000)) { pic("first-map-window-stays"); fail("the map for here is there but its window „$shownTitle“ stays on the screen – ${state()}") }
        pause(2_000, "the joined map is drawn: no observable idle signal")
        h.assertMapDrawn()
        pic("first-map")
    }

    /**
     * The newcomer zooms out to the world and back in (onboarding scenario H1): at the world (z4), the region (z8) and the
     * detail (z15) at Meran the map draws features – never a blank map at any level. The camera is set as a person's
     * pinch would leave it; afterwards it goes back where it was, so the next step meets the map as before.
     */
    fun zoomLevelsDraw() {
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
    fun holdOnMapAt(p: GeoPoint) {
        val (w, h) = mapSize()
        fun open(s: Pair<Float, Float>) = s.first in w * 0.15f..w * 0.75f && s.second in h * 0.22f..h * 0.45f
        var xy = onScreen(p)
        repeat(4) {
            if (open(xy)) return@repeat
            val tx = w * 0.45f; val ty = h * 0.33f
            // a drag from a free spot by the wanted offset; limited to the screen so the finger stays on the map
            val fx = (w / 2f).coerceIn(w * 0.2f, w * 0.8f); val fy = h * 0.35f
            val dx = (tx - xy.first).coerceIn(-w * 0.35f, w * 0.35f); val dy = (ty - xy.second).coerceIn(-h * 0.25f, h * 0.25f)
            val to = android.graphics.Point((fx + dx).toInt(), (fy + dy).toInt())
            // the finger stops before it leaves: the map stays where it was dragged, no glide
            device.swipe(arrayOf(android.graphics.Point(fx.toInt(), fy.toInt()), to, to, to, to), 25)
            pause(1_200, "the drag settles")
            // a slow device takes the drag's first moment for a hold: its menu goes with Back, as a person closes it, then the drag again
            if (read { it.placeMenus.mapOverlayOpen }) {
                android.util.Log.i("E2E", "the drag opened a map menu – Back")
                device.pressBack()
                waitUntil("the menu the drag opened is closed", 5_000, onTimeout = { pic("drag-menu"); state() }) { read { !it.placeMenus.mapOverlayOpen } }
            }
            xy = onScreen(p)
        }
        if (!open(xy)) { pic("goal-not-on-map"); fail("the goal $p is not in the open map after dragging (screen $xy) – ${state()}") }
        hold(xy.first, xy.second, takeAddMenu = false)
    }

    /** Screen position of [p] as MapLibre shows it now. */
    fun onScreen(p: GeoPoint): Pair<Float, Float> {
        var r = 0f to 0f
        val done = java.util.concurrent.CountDownLatch(1)
        h.onActivity { a ->
            val mv = h.mapView(a)!!
            val loc = IntArray(2).also { mv.getLocationOnScreen(it) }
            mv.getMapAsync { m -> m.projection.toScreenLocation(org.maplibre.android.geometry.LatLng(p.lat, p.lon)).let { r = (loc[0] + it.x) to (loc[1] + it.y) }; done.countDown() }
        }
        done.await(5, java.util.concurrent.TimeUnit.SECONDS)
        return r
    }

    /** Moves the GPS fix along the followed route for [metres], ~2 m a second (a brisk walk). */
    fun walkAlongRoute(metres: Double) {
        feedGps()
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
    fun settledName(db: TourDb, tourId: Long): String {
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
    fun forgetProcessMaps() {
        val cellsField = AppCells::class.java.getDeclaredField("instance").apply { isAccessible = true }
        (cellsField.get(AppCells) as? MapCells)?.let { old ->
            (MapCells::class.java.getDeclaredField("scope").apply { isAccessible = true }.get(old) as CoroutineScope).cancel()
        }
        cellsField.set(AppCells, null)
        AppRouting::class.java.getDeclaredField("instance").apply { isAccessible = true }.set(AppRouting, null)
    }

    /** Wi-Fi + mobile data on/off (airplane mode, emulator). Off is off: Android may keep a Wi-Fi switched on by hand in airplane mode. */
    fun network(on: Boolean) {
        device.executeShellCommand("cmd connectivity airplane-mode ${if (on) "disable" else "enable"}")
        for (s in listOf("wifi", "data")) device.executeShellCommand("svc $s ${if (on) "enable" else "disable"}")
        val cm = ctx.getSystemService(android.net.ConnectivityManager::class.java)
        if (!on) waitUntil("the phone is offline", 30_000) { cm.activeNetwork == null }
        pause(3_000, "the phone's network change reaches the app")
    }

    /** Nothing in the problem list but perf (the emulator's speed) and plain info. */
    fun assertNoProblems() {
        val bad = h.mapProblems()
        assertTrue("problems on the newcomer path: ${bad.joinToString(" | ") { "${it.level} ${it.area}: ${it.message}" }}", bad.isEmpty())
    }

    // ------------------------------------------------------------------------------------------------ reading (wait / check only)

    fun <T> read(f: (com.onpath.app.ui.AppViewModel) -> T): T = h.read(f)

    fun loadUi(): MapLoadUi? = read { v -> v.mapData.mapLoadUi(v.cells.states.value, SystemClock.uptimeMillis()) }

    fun ownState(own: CellId): CellState = read { v ->
        v.cells.states.value[own]?.takeIf { it != CellState.None } ?: if (v.cells.installed.value.any { it.id == own }) CellState.Ready("") else CellState.None
    }

    /** One picture of the screen: /sdcard/e2e/neuanfang-<test>-<nn>-<screen>.png. */
    fun pic(screen: String) {
        picNo++
        device.waitForIdle(1_000)
        device.executeShellCommand("mkdir -p /sdcard/e2e")
        device.executeShellCommand("screencap -p /sdcard/e2e/neuanfang-${h.testName}-${"%02d".format(picNo)}-$screen.png")
    }

    fun restore() {
        feeding = false
        try { if (launched) h.onActivity { if (h.vm(it).recState.value != null) h.vm(it).tourEnd.stopRecording() } } catch (_: Exception) {} // expected: app already closed
        network(true) // never leave the emulator offline
        // the next class in the same run (FirstMapDownloadE2ETest) starts without this test's map areas and routing data
        dataDir.deleteRecursively(); dataDir.mkdirs()
        forgetProcessMaps()
    }

}
