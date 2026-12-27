package com.onpath.app.e2e

import com.onpath.strings.Res
import com.onpath.strings.Txt
import com.onpath.strings.common_delete
import com.onpath.strings.plan_start_here
import android.Manifest
import android.graphics.Bitmap
import android.graphics.Color
import android.os.Build
import android.view.View
import android.view.ViewGroup
import androidx.lifecycle.ViewModelProvider
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.rule.GrantPermissionRule
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import com.onpath.app.MainActivity
import com.onpath.app.cells.PmTiles
import com.onpath.app.ui.AppViewModel
import org.junit.After
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Rule
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.maps.MapView
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** The one place a test sleeps (besides [E2EBase.waitUntil]'s poll); [why] documents it. Also for tests that do not extend E2EBase. */
@Suppress("UNUSED_PARAMETER")
fun e2ePause(ms: Long, why: String) { Thread.sleep(ms) }

/** Logcat tag of [E2EBase.waitUntil]: how long each wait took, or that it timed out. */
const val WAIT_TAG = "ONPATH_WAIT"

/** Shared steps of the emulator tests (finger holds, app state, generated map data). */
abstract class E2EBase {
    /** Location (+ notifications) granted before every test; a test of the first start overrides it with no grant. */
    @get:Rule open val permissions: org.junit.rules.TestRule = if (Build.VERSION.SDK_INT >= 33)
        GrantPermissionRule.grant(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION,
            Manifest.permission.POST_NOTIFICATIONS)
    else GrantPermissionRule.grant(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)

    @get:Rule val testName = org.junit.rules.TestName()
    protected val device: UiDevice = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
    protected lateinit var scenario: ActivityScenario<MainActivity>
    /** The app was started in this test ([launch]). */
    protected val launched: Boolean get() = ::scenario.isInitialized
    protected open val dataDir: File get() = InstrumentationRegistry.getInstrumentation().targetContext.let { File(it.getExternalFilesDir(null) ?: it.filesDir, "onpath") }

    /**
     * Clean app state + the tiny map package; [extraData] adds files to it (e.g. pois.geojson); [beforeLaunch] runs
     * before the app starts (e.g. a GPS fix).
     */
    protected fun launch(extraData: (File) -> Unit = {}, beforeLaunch: () -> Unit = {}) {
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        // empty plan, default camera (Meran)
        ctx.getSharedPreferences("onpath", 0).edit().clear().commit()
        // phone setup done like on a set-up phone: no welcome, vibration felt (the guide has its own test)
        com.onpath.app.data.Prefs(ctx).apply { setupWelcomeSeen = true; vibrationFelt = com.onpath.app.setup.Felt.YES }
        // the one-time restore offer on an empty tour list (backup) would cover the map too
        ctx.getSharedPreferences("backup", 0).edit().putBoolean("restoreOffered", true).commit()
        val dir = dataDir
        dir.deleteRecursively(); dir.mkdirs()
        writeTinyMapPackage(dir)
        extraData(dir)
        gpsAt(MERAN_LAT, MERAN_LON) // the CI emulator sits in California: the app would load that area first (modal)
        beforeLaunch()
        wakeScreen()
        dismissSystemDialogs()
        scenario = ActivityScenario.launch(MainActivity::class.java)
        showOverLockScreen()
        waitForMap()
        dismissSystemDialogs()
        waitNoLoadModal()
    }

    /** A GPS fix from a test provider (shell `cmd location`, Android 12+). */
    protected fun gpsAt(lat: Double, lon: Double) {
        device.executeShellCommand("appops set com.android.shell android:mock_location allow")
        device.executeShellCommand("cmd location providers add-test-provider gps")
        device.executeShellCommand("cmd location providers set-test-provider-enabled gps true")
        device.executeShellCommand("cmd location providers set-test-provider-location gps --location $lat,$lon --accuracy 4")
    }

    /**
     * The network position is the test's too: on a real phone the real one came first and the first map was loaded for where the
     * phone lies, not for the test's place (Pixel 7, 2026-12-26). An emulator has none. Taken away again at the end of the test.
     */
    protected fun networkPositionAt(lat: Double, lon: Double) {
        networkFaked = true
        device.executeShellCommand("cmd location providers add-test-provider network")
        device.executeShellCommand("cmd location providers set-test-provider-enabled network true")
        device.executeShellCommand("cmd location providers set-test-provider-location network --location $lat,$lon --accuracy 30")
    }
    private var networkFaked = false

    /**
     * The media volume on its lowest step for this test, back to what it was at the end: at 0 the app says „the voice does not speak“
     * (a problem in the list), and a test phone left loud talks to the room (Pixel 7, 2026-12-26).
     */
    protected fun voiceQuietButOn() {
        val audio = InstrumentationRegistry.getInstrumentation().targetContext.getSystemService(android.media.AudioManager::class.java) ?: return
        if (volumeBefore == null) volumeBefore = audio.getStreamVolume(android.media.AudioManager.STREAM_MUSIC)
        audio.setStreamVolume(android.media.AudioManager.STREAM_MUSIC, 1, 0)
    }
    private var volumeBefore: Int? = null

    /**
     * The loading modal ("Loading the map for your area") lies over the map and takes every touch – on a fresh app it
     * opens for the own position (correct in the field). Tests that are not about loading wait until it is gone.
     */
    protected fun waitNoLoadModal(timeoutMs: Long = 90_000) {
        waitUntil("no loading window over the map", timeoutMs) {
            var none = false
            scenario.onActivity { a -> val vm = vm(a); none = vm.mapData.mapLoadUi(vm.cells.states.value, android.os.SystemClock.uptimeMillis()) == null }
            none
        }
    }

    /**
     * A real phone dozes and keeps a PIN/fingerprint lock: every injected touch then goes to a black, locked screen
     * ("Start here" never shown, no hold event at all). Wake it and keep it awake for the run.
     * A secure lock cannot be dismissed from adb, so the activity is shown over it instead (see [showOverLockScreen]).
     */
    protected fun wakeScreen() {
        if (!device.isScreenOn) device.wakeUp()
        device.executeShellCommand("svc power stayon true")
        // Swipe-only lock: dismiss it. Never with a PIN/fingerprint lock: there "dismiss" opens the fingerprint bouncer,
        // which lies over our (shown-when-locked) window and swallows every touch.
        val km = InstrumentationRegistry.getInstrumentation().targetContext.getSystemService(android.app.KeyguardManager::class.java)
        if (km?.isDeviceSecure == false) device.executeShellCommand("wm dismiss-keyguard")
        pause(300, "the screen wake / keyguard dismissal takes effect")
    }

    /**
     * A step a person can only take on an unlocked phone (Android's permission dialog; Planen during a tour asks to unlock
     * first, MainActivity.leaveNavigate): a PIN / fingerprint lock is said plainly – a test cannot unlock it (the test
     * Pixel 7, 2026-12-11: its fingerprint bouncer took the touches, the steps timed out).
     */
    protected fun requireUnlocked(why: String) {
        val km = InstrumentationRegistry.getInstrumentation().targetContext.getSystemService(android.app.KeyguardManager::class.java)
        if (km != null && km.isDeviceSecure && km.isKeyguardLocked) {
            shot("phone-locked")
            fail("the phone is locked (PIN / fingerprint): $why wants it unlocked – unlock the test phone before the run, or remove its screen lock")
        }
    }

    /** The app's window over the (secure) lock screen, screen kept on – test only, the app itself does not do this. */
    protected fun showOverLockScreen() {
        scenario.onActivity { a ->
            if (Build.VERSION.SDK_INT >= 27) { a.setShowWhenLocked(true); a.setTurnScreenOn(true) }
            else @Suppress("DEPRECATION") a.window.addFlags(android.view.WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or
                android.view.WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON)
            a.window.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
        if (!device.isScreenOn) device.wakeUp()
        device.waitForIdle(2_000)
    }

    /** True when the real BRouter data is on the emulator (routes follow ways, points are snapped). */
    protected var realRouting = false

    /**
     * The fake GPS stays after the test (a suite flow whose next group goes on where this one stopped – the phone keeps
     * its position between two runs of the instrumentation, the tour records on).
     */
    protected open val keepTestGps: Boolean = false

    /** The placeholder map stays after the run: only a tool that prepares the emulator for something else (CrashHuntSetup). */
    protected open val keepTinyMap: Boolean = false

    /** A run that was killed left its placeholder map: gone before anything reads it. */
    @Before fun clearOldTinyMap() = clearTinyMapPackage(dataDir)

    /** The app's update check asks a stand-in, never the real GitHub (its 504 made the newcomer path red, run 51914242546). */
    @Before fun updateServerStandIn() { com.onpath.app.update.AppUpdater.connectForTests = { updateAsked = true; NoNewerRelease(it) } }
    /** The app asked the stand-in in this test. */
    @Volatile protected var updateAsked = false

    @After fun closeApp() {
        com.onpath.app.update.AppUpdater.connectForTests = null
        try { if (::scenario.isInitialized) scenario.close() }
        finally { if (!keepTinyMap) clearTinyMapPackage(dataDir) } // also after a red test
        if (!keepTestGps) device.executeShellCommand("cmd location providers remove-test-provider gps")
        if (networkFaked && !keepTestGps) device.executeShellCommand("cmd location providers remove-test-provider network")
        volumeBefore?.let { v -> InstrumentationRegistry.getInstrumentation().targetContext.getSystemService(android.media.AudioManager::class.java)
            ?.setStreamVolume(android.media.AudioManager.STREAM_MUSIC, v, 0) }
        device.executeShellCommand("svc power stayon false") // the phone's normal screen timeout again
    }

    // ------------------------------------------------------------------------------------------------ steps

    protected fun startPlanWithTwoPoints() {
        val (w, h) = mapSize()
        hold(w * 0.35f, h * 0.40f)
        clickText(Txt.s(Res.string.plan_start_here)) // the app language, not English: the Pixel 7 runs German
        waitUntil("first point") { waypointCount() == 1 }
        hold(w * 0.65f, h * 0.45f)
        waitUntil("second point by a hold") { waypointCount() == 2 }
        pause(800, "route (straight line) + camera settle: no observable idle signal")
    }

    protected fun holdOnWaypoint(index: Int) {
        ensureOnOpenMap(index)
        val p = waypointOnScreen(index)
        shot("before-hold-${index + 1}")
        hold(p.first, p.second)
        if (device.wait(Until.findObject(By.text(Txt.s(Res.string.common_delete))), 5_000) == null) {
            shot("after-hold-${index + 1}")
            fail("hold on point ${index + 1} at (${p.first.toInt()}, ${p.second.toInt()}) did not open its menu – ${state()}")
        }
    }

    /**
     * Points snapped onto ways can end up under the search pill (top) or the plan sheet (bottom) – a finger there never
     * reaches the map, or under the map buttons on the right (e.g. back in Plan after Navigate zoomed in). Move the map
     * so the point sits in the upper open map, like a user would. Not the map's centre: in Plan during a tour the sheet
     * used to reach above the middle of the screen (CI 2026-10-31: the point centred at y 0.50 h lay under the sheet top
     * at 0.475 h); since the one-row tour sheet (owner 2026-10-31) the open map is larger – 0.22–0.40 h lies in it at
     * every sheet step that opens by itself (a plan opens at the summary step, lower than the profile step was; the
     * rolled-up row is lower still).
     */
    protected fun ensureOnOpenMap(index: Int) {
        val (w, h) = mapSize()
        fun open(s: Pair<Float, Float>) = s.second in h * 0.22f..h * 0.40f && s.first in w * 0.15f..w * 0.75f
        if (open(waypointOnScreen(index))) return
        var p: LatLng? = null
        scenario.onActivity { a -> vm(a).map.followMe = false; vm(a).plan.points[index].let { p = LatLng(it.lat, it.lon) } }
        onMap { m -> m.moveCamera(org.maplibre.android.camera.CameraUpdateFactory.newLatLng(p!!)) }
        pause(600, "the camera move lands")
        // the point is now at the centre (h/2): shift the map by pixels until it sits at (w/2, 0.32 h), measured each time
        repeat(3) {
            val (x, y) = waypointOnScreen(index)
            if (open(x to y)) return
            onMap { m -> m.scrollBy(w / 2f - x, h * 0.32f - y) }
            pause(600, "the camera move lands")
        }
    }

    /** Screenshot into /sdcard/e2e (pulled by the workflow as an artifact). */
    protected fun shot(name: String) {
        device.executeShellCommand("mkdir -p /sdcard/e2e")
        device.executeShellCommand("screencap -p /sdcard/e2e/${javaClass.simpleName}-${testName.methodName}-$name.png")
        // what UiAutomator sees (accessibility tree) – a text on screen it cannot find shows up here
        try { device.dumpWindowHierarchy(java.io.File(InstrumentationRegistry.getInstrumentation().targetContext.getExternalFilesDir(null),
            "${javaClass.simpleName}-${testName.methodName}-$name.xml")) } catch (_: Exception) {} // expected: diagnostics only
        device.executeShellCommand("sh -c 'cp /sdcard/Android/data/${InstrumentationRegistry.getInstrumentation().targetContext.packageName}/files/*.xml /sdcard/e2e/ 2>/dev/null'")
    }

    /**
     * Waits until nothing matches [selector], looking afresh each time: UiAutomator may keep serving a cached node that
     * Compose already removed (`Until.gone` can still see "Delete point" after the list is gone).
     */
    protected fun goneFresh(selector: androidx.test.uiautomator.BySelector, timeoutMs: Long): Boolean {
        val end = System.currentTimeMillis() + timeoutMs
        while (true) {
            if (Build.VERSION.SDK_INT >= 34) InstrumentationRegistry.getInstrumentation().uiAutomation.clearCache()
            device.waitForIdle(500)
            if (device.findObject(selector) == null) return true
            if (System.currentTimeMillis() > end) return false
            pause(250, "poll interval of goneFresh")
        }
    }

    /**
     * The other half of [goneFresh]: waits until [selector] matches, looking afresh each time. Content that appears in
     * place inside the same window (the plan sheet's points list when it reaches the full step) can stay invisible to
     * UiAutomator: on Android 14 its node cache keeps the old tree and `device.wait(Until.findObject…)` asks that cache
     * again and again (rows with ✕ on screen, "Delete point" not found).
     */
    protected fun findFresh(selector: androidx.test.uiautomator.BySelector, timeoutMs: Long): androidx.test.uiautomator.UiObject2? {
        val end = System.currentTimeMillis() + timeoutMs
        while (true) {
            if (Build.VERSION.SDK_INT >= 34) InstrumentationRegistry.getInstrumentation().uiAutomation.clearCache()
            device.waitForIdle(500)
            device.findObject(selector)?.let { return it }
            if (System.currentTimeMillis() > end) return null
            pause(250, "poll interval of findFresh")
        }
    }

    /** Content descriptions UiAutomator sees right now, after a fresh look (failure messages: missing vs. not seen). */
    protected fun seenDescriptions(max: Int = 40): String {
        if (Build.VERSION.SDK_INT >= 34) InstrumentationRegistry.getInstrumentation().uiAutomation.clearCache()
        return try {
            device.findObjects(By.desc(java.util.regex.Pattern.compile(".+", java.util.regex.Pattern.DOTALL)))
                .mapNotNull { it.contentDescription }.take(max).joinToString(" | ")
        } catch (e: Exception) { "(hierarchy not readable: ${e.javaClass.simpleName})" } // expected: diagnostics only
    }

    /**
     * The "I am here" dot is the top of the map: every layer above its first layer is one of its own (owner).
     * [where] names the moment for the message.
     */
    protected fun assertPositionDotOnTop(where: String) {
        var ids = emptyList<String>()
        onMap { m -> ids = m.style?.layers?.map { it.id } ?: emptyList() }
        val prefix = com.onpath.app.map.MapController.POSITION_LAYER_PREFIX
        val dot = ids.indexOfFirst { it.startsWith(prefix) }
        if (dot < 0) { shot("no-position-$where"); throw AssertionError("$where: no position layers – $ids") }
        // the plan points' copy over the dot is the one exception (owner 2026-11-26, shown in Plan only)
        val above = ids.drop(dot).filterNot { it.startsWith(prefix) || it == com.onpath.app.map.PointsOverDot.LAYER }
        if (above.isNotEmpty()) { shot("dot-covered-$where"); throw AssertionError("$where: above the position dot: $above") }
    }

    /** Numbered plan points drawn on the map (features in the waypoints source). */
    protected fun drawnMarkers(): Int {
        var n = -1
        onMap { m ->
            n = m.style?.getSourceAs<org.maplibre.android.style.sources.GeoJsonSource>(com.onpath.app.map.MapController.SRC_WPT)
                ?.querySourceFeatures(null)?.size ?: -1
        }
        return n
    }

    /** What the app thinks right now (failure messages). */
    protected fun state(): String {
        var s = ""
        scenario.onActivity { a ->
            val vm = vm(a)
            val mv = mapView(a)
            s = "points ${vm.plan.points.size}, mode ${vm.tourSession.mode}, menu ${vm.placeMenus.pointMenu}, overlayOpen ${vm.placeMenus.mapOverlayOpen}, " +
                "canEdit ${vm.canEditMap}, peek ${vm.routePeek}, map ${mv?.width}x${mv?.height}"
        }
        val problems = com.onpath.app.debug.Problems.snapshot().take(8).joinToString(" | ") { "${it.level} ${it.area}: ${it.message}" }
        val events = com.onpath.app.debug.Problems.events().take(8).joinToString(" | ") { "${it.area}: ${it.message}" }
        return "$s; events (newest first): $events; problems: $problems"
    }

    /**
     * Navigate locked (owner 2026-11-06, the hold lock): hold the bar's button named [word] (its TalkBack name) for [ms]
     * – longer than HoldRule.HOLD_MS, so the band fills and it fires.
     */
    protected fun holdButton(word: String, ms: Int = 1_600) {
        val b = findFresh(By.desc(word), 5_000)
        org.junit.Assert.assertNotNull("no button \"$word\" to hold – ${seenDescriptions()}", b)
        val r = b!!.visibleBounds
        dismissSystemDialogs()
        press(r.exactCenterX(), r.exactCenterY(), ms)
    }

    /**
     * A finger down for [ms] by the clock: DOWN, wait, UP injected directly. [hold]'s device.swipe moves in steps that
     * took ~22 ms each instead of 5 on a loaded GitHub emulator – a "3 s" hold lasted 13 s (run 42363890364) and ate
     * most of the bar's unlock window before the test went on.
     */
    protected fun press(x: Float, y: Float, ms: Int) {
        val ua = InstrumentationRegistry.getInstrumentation().uiAutomation
        fun send(action: Int, downAt: Long, at: Long) {
            val e = android.view.MotionEvent.obtain(downAt, at, action, x, y, 0)
            e.source = android.view.InputDevice.SOURCE_TOUCHSCREEN
            ua.injectInputEvent(e, true)
            e.recycle()
        }
        val down = android.os.SystemClock.uptimeMillis()
        send(android.view.MotionEvent.ACTION_DOWN, down, down)
        pause(ms.toLong(), "the finger rests for the hold's duration")
        send(android.view.MotionEvent.ACTION_UP, down, android.os.SystemClock.uptimeMillis())
        pause(400, "gap so the next tap is not a double tap")
    }

    /**
     * A really short tap on [o]'s centre: down and up injected together with one timestamp, so a busy main thread cannot
     * stretch it into a hold. UiObject2.click() sends the up after a pause – on a loaded GitHub emulator it arrived > 2 s
     * late and a "short tap" fired the hold lock's 2 s hold (runs 2026-11-07 04:14, 08:49, 09:19 – the main cause there
     * was the app's: its band was a tween, full on the first frame with CI's animations off; `HoldFillTest`). Null [o]: nothing.
     */
    protected fun quickTap(o: androidx.test.uiautomator.UiObject2?) {
        val r = runCatching { o?.visibleBounds }.getOrNull() ?: return // expected: a stale node – the caller finds it again
        val ua = InstrumentationRegistry.getInstrumentation().uiAutomation
        val t = android.os.SystemClock.uptimeMillis()
        for (action in listOf(android.view.MotionEvent.ACTION_DOWN, android.view.MotionEvent.ACTION_UP)) {
            val e = android.view.MotionEvent.obtain(t, t, action, r.exactCenterX(), r.exactCenterY(), 0)
            e.source = android.view.InputDevice.SOURCE_TOUCHSCREEN
            ua.injectInputEvent(e, false)
            e.recycle()
        }
        pause(300, "the injected tap gets through")
    }

    /** A finger resting [ms] at a screen point (the app's hold is 0.3 s; MapLibre's long press ~0.5 s). */
    protected fun hold(x: Float, y: Float, ms: Int = 900, takeAddMenu: Boolean = true) {
        dismissSystemDialogs()
        device.swipe(x.toInt(), y.toInt(), x.toInt(), y.toInt(), ms / 5) // one step ≈ 5 ms
        pause(400, "gap after the swipe hold")
        // a hold beside a plan is measured on the paths first (owner 2026-11-17, HoldPaths – at most its time limit): wait
        // for its decision
        if (launched) waitHoldMeasured()
        // a hold on the empty map in doubt asks „Als Stopp“ / „Als Ziel“ (owner 2026-11-15): the tests that set points by
        // a hold take the likelier row, as a user following the suggestion does
        if (takeAddMenu && launched) scenario.onActivity { a ->
            val v = vm(a)
            val m = v.placeAdd.holdAddMenu ?: return@onActivity
            if (m.menu.emphasised == com.onpath.app.domain.PlaceAddMenu.Item.NEW_DESTINATION) v.placeAdd.holdAsNewDestination() else v.placeAdd.holdAsStop()
        }
    }

    /** Waits (≤ [ms]) until no hold is measured on the paths any more ([com.onpath.app.ui.AppViewModel.holdMeasuring]); its ms. */
    protected fun waitHoldMeasured(ms: Long = 4_000): Long {
        val t0 = android.os.SystemClock.elapsedRealtime()
        while (android.os.SystemClock.elapsedRealtime() - t0 < ms) {
            var busy = false
            scenario.onActivity { a -> busy = vm(a).placeAdd.holdMeasuring != null }
            if (!busy) break
            pause(50, "poll interval of waitHoldMeasured")
        }
        return android.os.SystemClock.elapsedRealtime() - t0
    }

    /**
     * CI emulators under load show "… isn't responding" / system dialogs over the app; they swallow every touch.
     * Close them (Wait), so a test fails only for the app's own reasons.
     */
    protected fun dismissSystemDialogs() {
        device.executeShellCommand("am broadcast -a android.intent.action.CLOSE_SYSTEM_DIALOGS")
        for (label in listOf("Wait", "Close app", "OK")) {
            val anr = device.findObject(By.textContains("isn't responding")) ?: break
            device.findObject(By.text(label))?.click(); pause(500, "the dialog closes")
            if (anr.let { device.findObject(By.textContains("isn't responding")) } == null) break
        }
    }

    protected fun clickText(text: String) {
        var o = device.wait(Until.findObject(By.text(text)), 5_000)
        if (o == null) { dismissSystemDialogs(); o = device.wait(Until.findObject(By.text(text)), 2_000) }
        if (o == null) { shot("missing-${text.filter { it.isLetter() }}"); fail("\"$text\" not shown – ${state()}"); return }
        o.click()
        pause(300, "the click gets through")
    }

    /** The camera shows [a] and [b] in the open middle of the map (following stopped first – map camera rule). */
    protected fun showOnMap(a: com.onpath.app.routing.GeoPoint, b: com.onpath.app.routing.GeoPoint) {
        scenario.onActivity { vm(it).map.followMe = false }
        pause(300, "following stops")
        val mid = LatLng((a.lat + b.lat) / 2, (a.lon + b.lon) / 2)
        // both points within ±100 dp of the centre: MapLibre's world is 512 dp wide at zoom 0
        val d = com.onpath.app.data.Geo.distance(a, b).coerceAtLeast(100.0)
        val cosLat = kotlin.math.cos(Math.toRadians(mid.latitude))
        val zoom = kotlin.math.floor(kotlin.math.log2(40_075_016.0 * cosLat / (512.0 * (d / 200.0)))).coerceIn(10.0, 17.0)
        // the app's own start camera (fly to the position) may still move the map: set it until it stays
        // [mid] at 45 % across, 30 % down: in the open map above the plan sheet
        val (w, h) = mapSize()
        repeat(5) {
            var target: LatLng? = null
            onMap { m ->
                m.moveCamera(org.maplibre.android.camera.CameraUpdateFactory.newLatLngZoom(mid, zoom))
                // shift by where [mid] really shows – the camera target is not the view's centre when the app sets a
                // camera padding (Plan keeps the sheet out of the map's centre since the plan/tour split)
                val now = m.projection.toScreenLocation(mid)
                val centre = m.projection.toScreenLocation(m.cameraPosition.target!!)
                target = m.projection.fromScreenLocation(android.graphics.PointF(
                    centre.x + now.x - w * 0.45f, centre.y + now.y - h * 0.30f))
                m.moveCamera(org.maplibre.android.camera.CameraUpdateFactory.newLatLng(target!!))
            }
            pause(1_500, "the camera move lands")
            var at: LatLng? = null
            onMap { m -> at = m.cameraPosition.target }
            if (at != null && target != null && com.onpath.app.data.Geo.distance(com.onpath.app.routing.GeoPoint(at!!.latitude, at!!.longitude), com.onpath.app.routing.GeoPoint(target!!.latitude, target!!.longitude)) < 30) return
        }
        fail("the map camera did not stay at the test place – ${state()}")
    }

    /**
     * A finger held on the map at [p] (projected as MapLibre shows it now). The app may still move the camera (e.g. the
     * Plan view during a tour): [p] must lie in the open map above the sheet, else the map is set on it again.
     */
    protected fun holdAt(p: com.onpath.app.routing.GeoPoint, takeAddMenu: Boolean = true) {
        val (w, h) = mapSize()
        var xy = 0f to 0f
        for (attempt in 1..4) {
            val done = CountDownLatch(1)
            scenario.onActivity { a ->
                val mv = mapView(a)!!
                val loc = IntArray(2).also { mv.getLocationOnScreen(it) }
                mv.getMapAsync { m -> m.projection.toScreenLocation(LatLng(p.lat, p.lon)).let { xy = (loc[0] + it.x) to (loc[1] + it.y) }; done.countDown() }
            }
            done.await(5, TimeUnit.SECONDS)
            if (xy.first in w * 0.1f..w * 0.75f && xy.second in h * 0.15f..h * 0.45f) break
            android.util.Log.i("E2E", "$p at screen $xy is not on the open map (attempt $attempt) – setting the map again")
            showOnMap(p, p)
        }
        android.util.Log.i("E2E", "hold at $p → screen $xy")
        hold(xy.first, xy.second, takeAddMenu = takeAddMenu)
    }

    // ------------------------------------------------------------------------------------------------ app access

    protected fun vm(a: MainActivity) = ViewModelProvider(a)[AppViewModel::class.java]

    protected fun waypointCount(): Int { var n = -1; scenario.onActivity { n = vm(it).plan.points.size }; return n }

    protected fun mapView(a: MainActivity): MapView? {
        fun find(v: View): MapView? = when (v) {
            is MapView -> v
            is ViewGroup -> (0 until v.childCount).firstNotNullOfOrNull { find(v.getChildAt(it)) }
            else -> null
        }
        return find(a.window.decorView)
    }

    protected fun onMap(block: (org.maplibre.android.maps.MapLibreMap) -> Unit) {
        val done = CountDownLatch(1)
        scenario.onActivity { a -> mapView(a)!!.getMapAsync { m -> block(m); done.countDown() } }
        done.await(5, TimeUnit.SECONDS)
    }

    /** Frames of the map since [watchFrames]: the last one started, the last one finished (uptime ms), and whether that one was complete. */
    private class Frames(val view: MapView) { @Volatile var started = 0L; @Volatile var finished = 0L; @Volatile var full = false }
    private var frames: Frames? = null

    /** From now on [assertMapDrawn] knows the map's frames. */
    protected fun watchFrames() = scenario.onActivity { a ->
        val v = mapView(a) ?: return@onActivity
        if (frames?.view === v) return@onActivity
        val f = Frames(v)
        v.addOnWillStartRenderingFrameListener { f.started = android.os.SystemClock.uptimeMillis() }
        v.addOnDidFinishRenderingFrameListener(MapView.OnDidFinishRenderingFrameListener { full, _, _ -> f.finished = android.os.SystemClock.uptimeMillis(); f.full = full })
        frames = f
    }

    /**
     * The map's last frame is finished and complete. MapLibre can drop a frame (std::bad_alloc in the problem list, maplibre-native
     * issue 5114): that warning is no fault of the map on the screen, a frame that never came is.
     */
    protected fun assertMapDrawn() {
        val f = frames ?: error("watchFrames() first")
        waitUntil("the map is drawn completely", 10_000, onTimeout = { shot("map-not-drawn"); "last frame started ${f.started}, finished ${f.finished}, complete ${f.full}" }) {
            f.full && f.finished >= f.started
        }
    }

    /** The problems a map test looks at: no plain info, no „perf“ (the emulator's speed), not MapLibre's dropped frame ([assertMapDrawn] sees to that). */
    protected fun mapProblems() = com.onpath.app.debug.Problems.snapshot().filter {
        it.level != com.onpath.app.debug.Problems.Level.INFO && it.area != "perf" &&
            !(it.area == "map" && (it.message.endsWith("std::bad_alloc") || it.message.startsWith("Memory when MapLibre got none")))
    }

    /** A frame that starts and never finishes, on a map at rest: the app asks for another one by itself. */
    protected fun aLostFrameIsDrawnAgain() {
        watchFrames()
        val f = frames!!
        onMap { m -> m.locationComponent.isLocationComponentEnabled = false } // its dot moves: a frame of its own would hide the lost one
        try {
            waitUntil("the map rests", 20_000) { android.os.SystemClock.uptimeMillis() - maxOf(f.started, f.finished) > 1_500 }
            val t0 = android.os.SystemClock.uptimeMillis()
            scenario.onActivity { a ->
                val r = MapView::class.java.getDeclaredField("mapChangeReceiver").apply { isAccessible = true }.get(mapView(a)!!)!!
                r.javaClass.getMethod("onWillStartRenderingFrame").apply { isAccessible = true }.invoke(r)
            }
            waitUntil("the lost frame is drawn again", 5_000, onTimeout = { "last frame started ${f.started - t0} ms, finished ${f.finished - t0} ms after it" }) { f.finished > t0 }
        } finally { onMap { m -> m.locationComponent.isLocationComponentEnabled = true } }
    }

    protected fun mapSize(): Pair<Float, Float> {
        var r = 0f to 0f
        scenario.onActivity { a -> mapView(a)!!.let { r = it.width.toFloat() to it.height.toFloat() } }
        return r
    }

    /** Screen position (device pixels) of route point [index], as MapLibre projects it now. */
    protected fun waypointOnScreen(index: Int): Pair<Float, Float> {
        var r = 0f to 0f
        val done = CountDownLatch(1)
        scenario.onActivity { a ->
            val p = vm(a).plan.points[index]
            val mv = mapView(a)!!
            val loc = IntArray(2).also { mv.getLocationOnScreen(it) }
            mv.getMapAsync { m ->
                val s = m.projection.toScreenLocation(LatLng(p.lat, p.lon))
                r = (loc[0] + s.x) to (loc[1] + s.y); done.countDown()
            }
        }
        done.await(5, TimeUnit.SECONDS)
        return r
    }

    /**
     * Brings the POI [id] at [lat], [lon] into the open map (upper middle, clear of the search pill and the sheet) at
     * [zoom] (16 unless a test asks; from z 17 the style draws the name with it), waits until MapLibre DRAWS its symbol – asked of the map itself (queryRenderedFeatures on the style's icon
     * [layer]), not of the app's own list – and then for the app's read of the shown POIs (first map idle after the
     * camera stopped). Returns the symbol's screen position (device pixels).
     */
    protected fun drawnPoiSymbol(id: String, lat: Double, lon: Double, layer: String, zoom: Double = 16.0): Pair<Float, Float> {
        scenario.onActivity { vm(it).map.followMe = false }
        onMap { m -> m.moveCamera(org.maplibre.android.camera.CameraUpdateFactory.newLatLngZoom(LatLng(lat, lon), zoom)) }
        pause(800, "the camera move lands")
        val (w, h) = mapSize()
        onMap { m -> m.projection.toScreenLocation(LatLng(lat, lon)).let { s -> m.scrollBy(w * 0.40f - s.x, h * 0.32f - s.y) } }
        fun drawnAt(): Pair<Float, Float>? {
            var r: Pair<Float, Float>? = null
            val done = CountDownLatch(1)
            scenario.onActivity { a ->
                val mv = mapView(a)!!
                val loc = IntArray(2).also { mv.getLocationOnScreen(it) }
                mv.getMapAsync { m ->
                    val drawn = m.queryRenderedFeatures(android.graphics.RectF(0f, 0f, mv.width.toFloat(), mv.height.toFloat()), layer)
                        .any { it.getStringProperty("id") == id }
                    if (drawn) m.projection.toScreenLocation(LatLng(lat, lon)).let { s -> r = (loc[0] + s.x) to (loc[1] + s.y) }
                    done.countDown()
                }
            }
            done.await(5, TimeUnit.SECONDS)
            return r
        }
        var hit: Pair<Float, Float>? = null
        val end = System.currentTimeMillis() + 20_000
        while (hit == null && System.currentTimeMillis() < end) { pause(500, "poll interval while the symbol is drawn"); hit = drawnAt() }
        if (hit == null) { shot("no-poi-symbol"); fail("the symbol of POI $id is not drawn (layer $layer) – ${state()}") }
        pause(2_000, "the app reads the shown POIs on the map idle after the camera stopped")
        return hit!!
    }

    /**
     * Map data like map cells bring it (format 2, the owner's phone): an empty `overlays.pmtiles` next to the tiny base
     * map, and the POI vector tiles the phone builds from the cells' [geojson] (`PoiTiles`, style `style/f2`).
     */
    protected fun writeCellPois(dir: File, geojson: File) {
        PmTiles.write(mapOf(Triple(0, 0, 0) to PmTiles.gzip(ByteArray(0))), File(dir, com.onpath.app.data.DataFiles.OVERLAYS))
        val built = com.onpath.app.cells.PoiTiles.build(listOf(com.onpath.app.cells.PoiTiles.Input(geojson) { _, _ -> true }),
            File(dir, com.onpath.app.cells.PoiTiles.FILE), File(dir, "poi-tiles-work"))
        if (built == null) fail("no POI tiles written from ${geojson.name}")
    }

    protected fun waitForMap(reloaded: Boolean = false) {
        waitUntil("map shown", 30_000) {
            var ok = false
            scenario.onActivity { a -> ok = mapView(a)?.let { it.width > 0 } == true }
            ok
        }
        pause(if (reloaded) 2_500 else 3_000, "style + app layers: no observable map-idle signal without a hook in main")
    }

    /** Checks that do not stop the test: every one that did not hold is named at the end by [assertSeen] (one run shows them all). */
    protected val misses = mutableListOf<String>()
    protected fun soft(what: String, block: () -> Boolean) {
        try { if (!block()) misses += what } catch (e: Throwable) { misses += "$what – ${e.message?.take(200)}" }
    }
    protected fun assertSeen() { if (misses.isNotEmpty()) fail("${misses.size} check(s) did not hold: ${misses.joinToString(" | ")}") }

    /**
     * Waits (polling every 100 ms) until [cond] holds; fails after [timeoutMs] with [what]. [onTimeout] runs only then:
     * it may take a screenshot and returns extra text for the message (where the app stood).
     */
    protected fun waitUntil(what: String, timeoutMs: Long = 10_000, onTimeout: () -> String = { "" }, cond: () -> Boolean) {
        val t0 = System.currentTimeMillis()
        val end = t0 + timeoutMs
        while (!cond()) {
            if (System.currentTimeMillis() > end) {
                android.util.Log.i(WAIT_TAG, "timeout after ${timeoutMs / 1000} s: $what")
                val extra = onTimeout().ifEmpty { if (stateOnTimeout) state() else "" }
                fail("timeout: $what (points: ${waypointCount()})${if (extra.isEmpty()) "" else " – $extra"}")
            }
            Thread.sleep(100)
        }
        // how long each wait really took (the full suite sets its limits from these: measured max × 2, at least 15 s)
        android.util.Log.i(WAIT_TAG, "took ${System.currentTimeMillis() - t0} ms of ${timeoutMs / 1000} s: $what")
    }

    /**
     * A wait on loading (maps from the TEST server, routing data with them): an area not built yet takes minutes there –
     * no error. Red only when [progress] (what the app reports: cell states, bytes, percent, queue) has not changed for
     * [stallMs], or after the generous [hardMs]. [expectedMs] (measured max × 2 for an area already built) only adds a line
     * to the log (ONPATH_WAIT „over the expectation …“), never a stop.
     */
    protected fun waitProgressing(what: String, progress: () -> Any?, hardMs: Long, expectedMs: Long, stallMs: Long = 30_000,
                                  onTimeout: () -> String = { "" }, cond: () -> Boolean) {
        val t0 = System.currentTimeMillis()
        var last = progress()
        var changed = t0
        var over = false
        while (!cond()) {
            val now = System.currentTimeMillis()
            val p = progress()
            if (p != last) { last = p; changed = now }
            if (!over && now - t0 > expectedMs) {
                over = true
                android.util.Log.i(WAIT_TAG, "over the expectation for an area already built (${expectedMs / 1000} s), still loading: $what – progress $p")
            }
            val why = when {
                now - changed > stallMs -> "no progress for ${stallMs / 1000} s"
                now - t0 > hardMs -> "not done within ${hardMs / 1000} s"
                else -> null
            }
            if (why != null) {
                android.util.Log.i(WAIT_TAG, "timeout ($why) after ${(now - t0) / 1000} s: $what")
                val extra = onTimeout().ifEmpty { if (stateOnTimeout) state() else "" }
                fail("timeout ($why): $what – progress $p (points: ${waypointCount()})${if (extra.isEmpty()) "" else " – $extra"}")
            }
            Thread.sleep(250)
        }
        android.util.Log.i(WAIT_TAG, "took ${System.currentTimeMillis() - t0} ms (expected ≤ ${expectedMs / 1000} s, hard ${hardMs / 1000} s, stall ${stallMs / 1000} s): $what")
    }

    /** The maps' loading as the app reports it: every map area's state (queue, build step %, bytes) and how many are on the phone. */
    protected fun mapLoadProgress(): Any? {
        var p: Any? = null
        scenario.onActivity { a -> val vm = vm(a); p = vm.cells.states.value.toMap() to vm.cells.installed.value.size }
        return p
    }

    /** A wait that times out without its own [waitUntil] onTimeout text prints [state] (the full suite; others: as before). */
    protected open val stateOnTimeout: Boolean = false

    /**
     * Time that is part of the test itself, not a wait for app state: a finger resting, a gap between two taps, proof that
     * something does NOT happen, a debounce to pass, a poll interval of a helper. [why] documents it. A wait for something
     * the test can observe belongs in [waitUntil].
     */
    protected fun pause(ms: Long, why: String) = e2ePause(ms, why)

    // ------------------------------------------------------------------------------------------------ test data

    /** The smallest map package the app accepts (format 1): see DataFiles.check. */
    protected fun writeTinyMapPackage(dir: File) {
        val emptyMvt = PmTiles.gzip(ByteArray(0))
        // detail tiles everywhere (one run over zoom 12): a package without them counts as no map (RegionBounds), and the tests
        // would load areas. The zoom-14 tile keeps the search from walking the run (it reads the highest zoom)
        val world = Triple(12, 0, 0)
        PmTiles.write(mapOf(Triple(0, 0, 0) to emptyMvt, world to emptyMvt, Triple(14, 0, 0) to emptyMvt), File(dir, "base.pmtiles"),
            runs = mapOf(world to (1L shl 24)))
        val flat = Bitmap.createBitmap(256, 256, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.rgb(128, 0, 0)) } // terrarium 0 m
        val png = ByteArrayOutputStream().also { flat.compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
        PmTiles.write(mapOf(Triple(0, 0, 0) to png), File(dir, "terrain.pmtiles"), tileType = 2 /* PNG */,
            tileCompression = PmTiles.COMPRESSION_NONE)
        val empty = """{"type":"FeatureCollection","features":[]}"""
        File(dir, "routes.geojson").writeText(empty)
        File(dir, "trails.geojson").writeText(empty)
        File(dir, "segments").mkdirs()
        // Real routing data when the workflow pushed it (/data/local/tmp, cached per week), else a dummy file:
        // routing then falls back to straight lines.
        val real = "/data/local/tmp/E10_N45.rd5"
        val rd5 = File(dir, "segments/E10_N45.rd5")
        if (device.executeShellCommand("ls $real").trim() == real) {
            device.executeShellCommand("cp $real ${rd5.absolutePath}")
        }
        if (!rd5.isFile || rd5.length() < 1_000_000) rd5.writeBytes(ByteArray(1024))
        realRouting = rd5.length() > 1_000_000
    }

    /**
     * Removes what [writeTinyMapPackage] (and a test's extraData) wrote. Its one tile covers the whole world: left behind,
     * the app takes every place as covered and loads no map (Chriss' Pixel 7, 2026-12-13). Known by its size (about 200 bytes);
     * a real base map and the downloaded areas (cells/) stay.
     */
    protected fun clearTinyMapPackage(dir: File) {
        val base = File(dir, "base.pmtiles")
        if (!base.isFile || base.length() > 1_024) return
        // the base map last: it is what a later start knows the leftovers by, when this is interrupted
        listOf("terrain.pmtiles", "routes.geojson", "trails.geojson", "pois.geojson", "segments/E10_N45.rd5").forEach { File(dir, it).delete() }
        if (!base.delete()) android.util.Log.w(WAIT_TAG, "the placeholder map could not be removed: $base – this phone loads no maps until it is gone")
    }

    /**
     * The helpers for a steps file of its own (TrailLevelSteps, PlanTapSteps, NewcomerSteps …), so one set of steps serves
     * a plain test and a suite flow alike: the helpers are protected, a steps class gets them through this.
     */
    inner class Hands {
        val device: UiDevice get() = this@E2EBase.device
        val dataDir: File get() = this@E2EBase.dataDir
        val launched: Boolean get() = this@E2EBase.launched
        val realRouting: Boolean get() = this@E2EBase.realRouting
        val testName: String get() = this@E2EBase.testName.methodName ?: javaClass.simpleName
        /** The test class's name (pictures). */
        val testClass: String get() = this@E2EBase.javaClass.simpleName
        fun launch(extraData: (File) -> Unit = {}, beforeLaunch: () -> Unit = {}) = this@E2EBase.launch(extraData, beforeLaunch)
        /** The activity started as a person opens the app (no data written): MainActivity, over the lock screen. */
        fun voiceQuietButOn() = this@E2EBase.voiceQuietButOn()
        fun networkPositionAt(lat: Double, lon: Double) = this@E2EBase.networkPositionAt(lat, lon)
        fun startActivity() {
            scenario = ActivityScenario.launch(MainActivity::class.java)
            showOverLockScreen()
        }
        fun onActivity(block: (MainActivity) -> Unit) { scenario.onActivity(block) }
        fun vm(a: MainActivity) = this@E2EBase.vm(a)
        fun <T> read(f: (AppViewModel) -> T): T {
            var r: Result<T>? = null
            scenario.onActivity { a -> r = runCatching { f(vm(a)) } }
            return r!!.getOrThrow()
        }
        fun mapView(a: MainActivity) = this@E2EBase.mapView(a)
        fun onMap(block: (org.maplibre.android.maps.MapLibreMap) -> Unit) = this@E2EBase.onMap(block)
        fun mapSize() = this@E2EBase.mapSize()
        fun watchFrames() = this@E2EBase.watchFrames()
        fun assertMapDrawn() = this@E2EBase.assertMapDrawn()
        fun mapProblems() = this@E2EBase.mapProblems()
        fun hold(x: Float, y: Float, ms: Int = 900, takeAddMenu: Boolean = true) = this@E2EBase.hold(x, y, ms, takeAddMenu)
        fun press(x: Float, y: Float, ms: Int) = this@E2EBase.press(x, y, ms)
        fun holdButton(word: String, ms: Int = 1_600) = this@E2EBase.holdButton(word, ms)
        fun holdOnWaypoint(index: Int) = this@E2EBase.holdOnWaypoint(index)
        fun quickTap(o: androidx.test.uiautomator.UiObject2?) = this@E2EBase.quickTap(o)
        fun clickText(text: String) = this@E2EBase.clickText(text)
        fun findFresh(s: androidx.test.uiautomator.BySelector, timeoutMs: Long) = this@E2EBase.findFresh(s, timeoutMs)
        fun goneFresh(s: androidx.test.uiautomator.BySelector, timeoutMs: Long) = this@E2EBase.goneFresh(s, timeoutMs)
        fun drawnPoiSymbol(id: String, lat: Double, lon: Double, layer: String, zoom: Double = 16.0) = this@E2EBase.drawnPoiSymbol(id, lat, lon, layer, zoom)
        fun waitUntil(what: String, timeoutMs: Long = 10_000, onTimeout: () -> String = { "" }, cond: () -> Boolean) =
            this@E2EBase.waitUntil(what, timeoutMs, onTimeout, cond)
        fun waitProgressing(what: String, progress: () -> Any?, hardMs: Long, expectedMs: Long, stallMs: Long = 30_000,
                            onTimeout: () -> String = { "" }, cond: () -> Boolean) =
            this@E2EBase.waitProgressing(what, progress, hardMs, expectedMs, stallMs, onTimeout, cond)
        fun mapLoadProgress() = this@E2EBase.mapLoadProgress()
        fun waitForMap(reloaded: Boolean = false) = this@E2EBase.waitForMap(reloaded)
        fun waitNoLoadModal(timeoutMs: Long = 90_000) = this@E2EBase.waitNoLoadModal(timeoutMs)
        fun pause(ms: Long, why: String) = this@E2EBase.pause(ms, why)
        fun shot(name: String) = this@E2EBase.shot(name)
        fun state() = this@E2EBase.state()
        fun seenDescriptions() = this@E2EBase.seenDescriptions()
        fun waypointCount() = this@E2EBase.waypointCount()
        fun gpsAt(lat: Double, lon: Double) = this@E2EBase.gpsAt(lat, lon)
        fun wakeScreen() = this@E2EBase.wakeScreen()
        fun requireUnlocked(why: String) = this@E2EBase.requireUnlocked(why)
        fun dismissSystemDialogs() = this@E2EBase.dismissSystemDialogs()
        /** An instrumentation argument (`-e <key> <value>`), null when not given. */
        fun arg(key: String): String? = InstrumentationRegistry.getArguments().getString(key)
        /** A value of tools/test/suite-config.properties (`-e cfg_<key>`); missing = a red step that names the key. */
        fun cfg(key: String): String = arg("cfg_$key") ?: error("„$key“ is missing in tools/test/suite-config.properties")
        fun cfgPoint(key: String): com.onpath.app.routing.GeoPoint =
            cfg(key).split(',').map { it.trim().toDouble() }.let { com.onpath.app.routing.GeoPoint(it[0], it[1]) }
    }

    protected val hands by lazy { Hands() }

    companion object {
        const val MERAN_LAT = 46.6714
        const val MERAN_LON = 11.1700
    }
}

/** GitHub's answer when nothing newer is published: 404 for the latest release, a list with one old release (an empty one counts as unreadable). */
private class NoNewerRelease(url: java.net.URL) : java.net.HttpURLConnection(url) {
    private val list = "/releases?" in url.toString()
    override fun getResponseCode() = if (list) 200 else 404
    override fun getInputStream() = (if (list) OLD else throw java.io.FileNotFoundException(url.toString())).byteInputStream()
    override fun connect() = Unit
    override fun disconnect() = Unit
    override fun usingProxy() = false
    private companion object { const val OLD = """[{"tag_name":"v0.0.1","published_at":"2020-01-01T00:00:00Z","assets":[]}]""" }
}
