package com.onpath.app.e2e

import android.graphics.Bitmap
import android.os.Build
import android.os.SystemClock
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiObject2
import com.onpath.app.data.TourDb
import com.onpath.app.data.TourKind
import com.onpath.app.domain.AppMode
import com.onpath.app.domain.RoutesTab
import com.onpath.app.gpx.TrackPoint
import com.onpath.app.plansync.DbTourStore
import com.onpath.app.plansync.PlanContent
import com.onpath.app.recording.DemoLocation
import com.onpath.app.recording.DemoPath
import com.onpath.app.recording.RecordingService
import com.onpath.app.routing.Activity
import com.onpath.app.routing.GeoPoint
import com.onpath.app.routing.NightMark
import com.onpath.app.ui.AppViewModel
import com.onpath.app.ui.progress.WaitTags
import com.onpath.strings.Res
import com.onpath.strings.Txt
import com.onpath.strings.common_cancel
import com.onpath.strings.plan_centre_on_me
import com.onpath.strings.plan_hold_hide_route
import com.onpath.strings.common_back
import com.onpath.strings.common_delete
import com.onpath.strings.common_export_gpx
import com.onpath.strings.nav_action_pause
import com.onpath.strings.nav_change_plan
import com.onpath.strings.nav_delete_tour
import com.onpath.strings.nav_delete_tour_short
import com.onpath.strings.nav_end_tour
import com.onpath.strings.nav_end_tour_title
import com.onpath.strings.nav_save_recording
import com.onpath.strings.common_resume
import com.onpath.strings.plan_close_plan
import com.onpath.strings.plan_menu
import com.onpath.strings.plan_menu_help
import com.onpath.strings.plan_menu_my_routes
import com.onpath.strings.plan_menu_record_without_plan
import com.onpath.strings.plan_open_google_maps
import com.onpath.strings.plan_remove_pin
import com.onpath.strings.routes_browser_plan
import com.onpath.strings.routes_options_desc
import com.onpath.strings.routes_review_share
import com.onpath.strings.routes_tab_done
import com.onpath.strings.routes_tab_planned
import org.junit.After
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

/**
 * Flow 3 „Während einer Tour alles antippen“ (captain's go 2026-12-05; Chriss: „Abläufe testen!!!“): a tour runs on a
 * simulated ride along its route (Developer tools' demo ride, the same pipeline as GPS) and a real finger taps every
 * control the screen shows, once: Navigate (map, a POI symbol, the map buttons, the card, Stop / End tour → Cancel /
 * Resume, the Plan switch), Plan during the tour (its buttons, the menu and its rows) and Meine Touren with one tour of each
 * kind opened (a simple plan, a 3-day trip, a done tour) and every button there. After EVERY tap, on the real screen:
 * (a) the tour still records, (b) its track keeps growing, (c) the app is in front, no crash, no ANR, (d) at most ONE wait
 * sign (pill or box – [WaitTags]), (e) the tap changed something visible (the screen's nodes with numbers left out, or the
 * map camera) – a tap that does nothing is a finding. A finding keeps the test red (with a screenshot in /sdcard/e2e).
 *
 * The taps are real touches (UiAutomator / injected events). The app is reached through its view model only to set up
 * (plan, start, demo ride, test data) and to READ the checks – never to do what a tap should do.
 * Not in the gate (gate.sh runs no emulator test); runs in the nightly E2E run (e2e.yml, all classes) and before a release
 * by hand: `tools/ci/e2e_github.sh --tests com.onpath.app.e2e.TourTapAllE2ETest --wait`. Target 4–6 minutes.
 */
@RunWith(AndroidJUnit4::class)
class TourTapAllE2ETest : E2EBase() {
    private val ctx get() = InstrumentationRegistry.getInstrumentation().targetContext
    private val db get() = TourDb.get(ctx)
    private val seeded = mutableListOf<Long>()
    private var settingsBefore: com.onpath.app.data.AppSettings? = null
    /** Every tap: "screen · control → result" (the report). */
    private val log = mutableListOf<String>()
    private val findings = mutableListOf<String>()
    /** No visible effect, by design (documented): said in the report, not red. */
    private val notes = mutableListOf<String>()
    private var lastGrowAt = 0L
    private var lastPoints = 0
    private var shots = 0

    @Before fun setUp() {
        launch(extraData = { dir -> File(dir, "pois.geojson").writeText(POIS) })
        // the hold lock off: a short tap on Stop / End acts (the lock's own tests: CoreFieldE2ETest)
        scenario.onActivity { settingsBefore = vm(it).settingsSlice.settings
            vm(it).settingsSlice.updateSettings(vm(it).settingsSlice.settings.copy(navHoldMs = 0)) }
        seedTours()
    }

    @After fun cleanUp() {
        try { InstrumentationRegistry.getInstrumentation().runOnMainSync { DemoLocation.stop("E2E flow 3 done") } } catch (_: Exception) {} // expected: nothing ran
        try {
            var tourId: Long? = null
            scenario.onActivity { a -> tourId = vm(a).recState.value?.tourId; if (tourId != null) vm(a).tourEnd.stopRecording()
                settingsBefore?.let { s -> vm(a).settingsSlice.updateSettings(s) } }
            tourId?.let { seeded += it }
        } catch (_: Exception) {} // expected: app already closed
        seeded.forEach { runCatching { db.deleteTour(it) } }
        android.util.Log.i(TAG, "taps:\n" + log.joinToString("\n"))
    }

    @Test fun duringATourEveryControlAnswers() {
        val t0 = SystemClock.elapsedRealtime()
        startTourOnADemoRide()
        tapThePoiAndTheMap()
        crawl("Navigate", ::navHome, ::goNavHome, deny = ::denied)
        holdTheEye()
        pauseEndCancelResume()
        crawl("Plan", ::planHome, ::goPlanHome, deny = ::denied)
        crawl("Plan menu", ::menuOpen, ::goMenu, deny = ::denied)
        crawl("Meine Touren", ::toursHome, ::goToursHome, deny = { k -> denied(k) || seededNames.any { it in k } }, max = 20)
        crawlOpenedTour("simple plan", RoutesTab.PLANNED, SIMPLE)
        crawlOpenedTour("3-day trip", RoutesTab.PLANNED, TRIP)
        crawlOpenedTour("done tour", RoutesTab.DONE, DONE)
        goNavHome()
        val s = (SystemClock.elapsedRealtime() - t0) / 1000
        android.util.Log.i(TAG, "flow 3: ${log.size} taps in ${s / 60} min ${s % 60} s; findings: ${findings.size}")
        File(ctx.getExternalFilesDir(null), "flow3").apply { mkdirs() }.let { d ->
            File(d, "taps.txt").writeText("${log.size} taps in $s s\n" + log.joinToString("\n") + "\n\nFINDINGS\n" + findings.joinToString("\n") +
                "\n\nNOTES (no effect by design)\n" + notes.joinToString("\n"))
            device.executeShellCommand("mkdir -p /sdcard/e2e")
            device.executeShellCommand("cp ${File(d, "taps.txt").absolutePath} /sdcard/e2e/TourTapAllE2ETest-taps.txt")
        }
        if (findings.isNotEmpty()) fail("${findings.size} finding(s) in ${log.size} taps (${s} s):\n" + findings.joinToString("\n"))
    }

    // ------------------------------------------------------------------------------------------------ set-up

    private val seededNames = setOf(SIMPLE, TRIP, DONE)

    /** A simple plan, a 3-day trip (as the browser sync stores them) and a done tour (MultiDay / DoneTourReview tests' data). */
    private fun seedTours() {
        val store = DbTourStore(ctx, db) { com.onpath.app.time.Factors.ONE }
        seeded += store.addPlan(SIMPLE, PlanContent(listOf(GeoPoint(MERAN_LAT, MERAN_LON), GOAL), Activity.HIKE, 2, emptySet(), emptyMap())).id
        val pts = (0..6).map { GeoPoint(MERAN_LAT - it * 0.008, MERAN_LON + it * 0.004) }
        seeded += store.addPlan(TRIP, PlanContent(pts, Activity.HIKE, 2, emptySet(), emptyMap(), days = 3, nights = mapOf(2 to NightMark.OVERNIGHT))).id
        val t = System.currentTimeMillis() - 3 * 3600_000L
        val walk = (0..200).map { i -> val a = i / 200.0 * 2 * Math.PI
            TrackPoint(MERAN_LAT + 0.0057 * sin(a), MERAN_LON + 0.0083 * (1 - cos(a)), 400.0 + 100 * (1 - cos(a)), t + i * 10_000L) }
        seeded += db.insertTour(TourKind.RECORDED, DONE, "HIKE", 2, 4_000.0, 200.0, 200.0, 2000.0, listOf(walk))
    }

    /** Plan from here to ~1.5 km away, the tour started, a demo ride along the followed line at 2 m/s (stays on the route). */
    private fun startTourOnADemoRide() {
        scenario.onActivity { vm(it).placeAdd.addPoint(GeoPoint(MERAN_LAT, MERAN_LON)); vm(it).placeAdd.addPoint(GOAL) }
        waitUntil("two points", 10_000) { waypointCount() == 2 }
        waitUntil("the route", 60_000) { read { (it.route?.points?.size ?: 0) >= 2 && !it.planRun.routing } }
        scenario.onActivity { vm(it).tourSession.startNavigation(force = true) }
        waitUntil("Navigate, recording", 20_000) { read { it.tourSession.mode == AppMode.NAVIGATE } && RecordingService.state.value != null }
        waitUntil("the route is followed", 20_000) { RecordingService.state.value?.nav?.line?.isNotEmpty() == true }
        val line = RecordingService.state.value!!.nav!!.line
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            DemoLocation.startRide(DemoPath.constant(line, 2.0)!!, "E2E flow 3")
        }
        waitUntil("the track grows", 30_000) { points() >= 2 }
        lastPoints = points(); lastGrowAt = SystemClock.elapsedRealtime()
        pause(1_500, "Navigate settles (camera follows, card drawn)")
        shot("0-navigate")
    }

    // ------------------------------------------------------------------------------------------------ the taps

    /** The map itself: a real tap on a drawn POI symbol, then a tap on the open map. */
    private fun tapThePoiAndTheMap() {
        goNavHome()
        val p = drawnPoiSymbol(POI_ID, POI_LAT, POI_LON, "poi-tier1")
        tapAt("Navigate", "POI symbol", p.first, p.second)
        goNavHome()
        val (w, h) = mapSize()
        tapAt("Navigate", "map (open spot)", w * 0.5f, h * 0.30f)
        goNavHome()
    }

    /** The eye (hold to hide the route – EyeControl: a hold control, no click): held, the route lines go; let go, back. */
    private fun holdTheEye() {
        goNavHome()
        val eye = findFresh(By.desc(Txt.s(Res.string.plan_hold_hide_route)), 3_000)
        if (eye == null) { finding("Navigate", "eye", "not on screen"); return }
        val r = eye.visibleBounds
        val ua = InstrumentationRegistry.getInstrumentation().uiAutomation
        fun send(action: Int, downAt: Long) {
            val e = android.view.MotionEvent.obtain(downAt, SystemClock.uptimeMillis(), action, r.exactCenterX(), r.exactCenterY(), 0)
            e.source = android.view.InputDevice.SOURCE_TOUCHSCREEN; ua.injectInputEvent(e, true); e.recycle()
        }
        val before = snap()
        val down = SystemClock.uptimeMillis()
        send(android.view.MotionEvent.ACTION_DOWN, down)
        pause(700, "the finger rests on the eye")
        val peeking = read { it.routePeek }
        val held = snap()
        send(android.view.MotionEvent.ACTION_UP, down)
        pause(500, "the route comes back")
        val back = read { it.routePeek }
        if (!peeking || changed(before, held) == null) finding("Navigate", "eye (held)", "holding the eye hid nothing (routePeek $peeking)")
        else if (back) finding("Navigate", "eye (let go)", "the route stays hidden after letting go")
        check("Navigate", "eye (held 0.7 s)", before, effectChecked = true)
    }

    /** Stop → End tour → the end sheet → Cancel → Resume, each a real tap with all checks. */
    private fun pauseEndCancelResume() {
        goNavHome()
        tapKey("Navigate", findFresh(By.desc(Txt.s(Res.string.nav_action_pause)), 5_000) ?: findFresh(By.text(Txt.s(Res.string.nav_action_pause)), 2_000), "Stop")
        waitUntil("paused", 10_000) { RecordingService.state.value?.paused == true }
        tapKey("Navigate (paused)", findFresh(By.text(Txt.s(Res.string.nav_end_tour)), 5_000), "End tour")
        if (findFresh(By.text(Txt.s(Res.string.nav_end_tour_title)), 5_000) == null) finding("Navigate (paused)", "End tour", "no end sheet")
        pause(com.onpath.app.domain.tour.EndSheetGuard.GUARD_MS, "the end sheet ignores a press in its first half second")
        tapKey("End sheet", findFresh(By.text(Txt.s(Res.string.common_cancel)), 5_000), "Cancel")
        tapKey("Navigate (paused)", findFresh(By.text(Txt.s(Res.string.common_resume)), 5_000)
            ?: findFresh(By.desc(Txt.s(Res.string.common_resume)), 2_000), "Resume")
        waitUntil("recording again", 10_000) { RecordingService.state.value?.paused == false }
    }

    /**
     * Taps every visible clickable control of [screen] once (fresh look each round; a control's key = its name, numbers
     * left out). Before each tap [goHome] brings the screen back; [deny]: never tapped (deletes, shares, leaving the app –
     * and Stop / End, which [pauseEndCancelResume] taps in their order).
     */
    private fun crawl(screen: String, isHome: () -> Boolean, goHome: () -> Unit, deny: (String) -> Boolean, max: Int = 30) {
        val done = mutableSetOf<String>()
        var n = 0
        while (n < max) {
            goHome()
            if (!isHome()) { finding(screen, "(way back)", "could not return to $screen – ${what()}"); return }
            val next = controls().firstOrNull { (k, _) -> k !in done && !deny(k) } ?: break
            done += next.first
            val at = runCatching { next.second.visibleBounds }.getOrNull()
            prepare(next.first)
            tapKey(screen, next.second, next.first)
            // a control that changed its own words (a toggle, "copied ✓") is the same control: not tapped again
            if (at != null) controls().filter { (_, o) -> runCatching { o.visibleBounds }.getOrNull()?.let { b ->
                abs(b.centerX() - at.centerX()) < 12 && abs(b.centerY() - at.centerY()) < 12 } == true }.forEach { done += it.first }
            n++
        }
        android.util.Log.i(TAG, "$screen: $n taps, seen ${done.size}")
    }

    /** Before a tap that only shows when the camera is elsewhere: "Center on my position" gets the map moved away first. */
    private fun prepare(key: String) {
        if (key.startsWith(norm(Txt.s(Res.string.plan_centre_on_me, "")).trimEnd('.'))) {
            onMap { m -> m.scrollBy(900f, 1_200f) }
            pause(800, "the camera move lands")
        }
    }

    /** Meine Touren → [tab] → the tour [name] opened (simple plan: its options), then every control there. */
    private fun crawlOpenedTour(kind: String, tab: RoutesTab, name: String) {
        val screen = "Meine Touren · $kind"
        fun open(): Boolean {
            goToursHome()
            if (!toursHome()) return false
            val tabWord = Txt.s(if (tab == RoutesTab.PLANNED) Res.string.routes_tab_planned else Res.string.routes_tab_done)
            if (read { it.routes.tab } != tab) findFresh(By.text(tabWord), 3_000)?.let { quickTap(it); pause(800, "the tab switches") }
            val target = if (name == SIMPLE) findFresh(By.desc(Txt.s(Res.string.routes_options_desc, name)), 5_000)
                else findFresh(By.text(name), 5_000)
            if (target == null) return false
            quickTap(target); pause(1_500, "the tour opens")
            return true
        }
        if (!open()) { finding(screen, "(open)", "could not open \"$name\" in Meine Touren"); return }
        shot("tour-$kind".replace(' ', '-'))
        val home = baseline()
        crawl(screen, { sameScreen(home) }, { if (!sameScreen(home)) { goBackOut(); open() } }, deny = ::denied, max = 15)
    }

    // ------------------------------------------------------------------------------------------------ tap + checks

    private fun tapAt(screen: String, label: String, x: Float, y: Float) {
        val before = snap()
        press(x, y, 60)
        check(screen, label, before)
    }

    private fun tapKey(screen: String, o: UiObject2?, label: String) {
        if (o == null) { finding(screen, label, "not on screen"); return }
        val before = snap()
        quickTap(o)
        check(screen, label, before)
    }

    /** The five checks after a tap. (a) and (c) end the test at once: nothing after them would mean anything. */
    private fun check(screen: String, label: String, before: Snap, effectChecked: Boolean = false) {
        var waits = 0
        repeat(4) { waits = maxOf(waits, waitSigns()); pause(300, "the tap's answer appears; wait signs counted meanwhile") }
        // (c) in front, no crash / ANR dialog
        val pkg = device.currentPackageName
        val sys = device.findObject(By.textContains("isn't responding")) ?: device.findObject(By.textContains("keeps stopping"))
            ?: device.findObject(By.textContains("has stopped"))
        if (pkg != APP || sys != null) {
            val s = evidence("crash-$screen-$label")
            log += "$screen · $label → APP GONE ($pkg ${sys?.text ?: ""})"
            fail("$screen · \"$label\": the app is not in front ($pkg) ${sys?.text ?: ""} – $s – ${state()}")
        }
        // (a) the tour runs
        val st = RecordingService.state.value
        if (st == null) {
            val s = evidence("tour-ended-$screen-$label")
            log += "$screen · $label → TOUR ENDED"
            fail("$screen · \"$label\": the tour no longer records – $s – ${state()}")
        }
        val result = mutableListOf<String>()
        // (b) the track grows (not while paused)
        if (!st!!.paused) {
            // growing = a new point within GROW_MS of the last one (a tap need not wait for each point)
            if (points() <= lastPoints && SystemClock.elapsedRealtime() - lastGrowAt > GROW_WINDOW_MS) {
                val end = lastGrowAt + GROW_MS
                while (points() <= lastPoints && SystemClock.elapsedRealtime() < end) pause(250, "poll: the next track point")
            }
            if (points() > lastPoints) { lastPoints = points(); lastGrowAt = SystemClock.elapsedRealtime() }
            if (SystemClock.elapsedRealtime() - lastGrowAt > GROW_MS) {
                finding(screen, label, "the track stopped growing at $lastPoints points (${GROW_MS / 1000} s)")
                lastGrowAt = SystemClock.elapsedRealtime()
            } else result += "track ${points()}"
        } else { result += "paused"; lastGrowAt = SystemClock.elapsedRealtime() }
        // (d) one wait sign at most
        waits = maxOf(waits, waitSigns())
        if (waits > 1) finding(screen, label, "$waits wait signs at once")
        // (e) something visible changed
        if (!effectChecked) {
            val what = changed(before, snap())
            when {
                what != null -> result += what
                label.startsWith("Showing a Map") || label == "map (open spot)" -> {
                    // a tap on the empty map with a plan: nothing, by design (F-PLAN-24's hint only on an empty plan; Navigate unchanged)
                    notes += "$screen · $label: no visible effect (empty map with a plan – F-PLAN-24)"; result += "nothing (by design)"
                }
                else -> { finding(screen, label, "no visible effect"); return }
            }
        }
        log += "$screen · $label → ${result.joinToString(", ")}"
    }

    private fun finding(screen: String, label: String, what: String) {
        val s = evidence("${screen}-$label")
        findings += "$screen · \"$label\": $what – screenshot $s"
        log += "$screen · $label → FINDING: $what"
    }

    /** A screenshot through UiAutomation into the app's files and /sdcard/e2e (pulled with the report); its /sdcard path. */
    private fun evidence(name: String): String {
        val file = "TourTapAllE2ETest-${++shots}-${name.replace(Regex("[^A-Za-z0-9]+"), "-").take(60)}.png"
        return try {
            val bmp = InstrumentationRegistry.getInstrumentation().uiAutomation.takeScreenshot() ?: return "(no screenshot)"
            val dir = File(ctx.getExternalFilesDir(null), "flow3").apply { mkdirs() }
            val f = File(dir, file)
            f.outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 90, it) }
            device.executeShellCommand("mkdir -p /sdcard/e2e")
            device.executeShellCommand("cp ${f.absolutePath} /sdcard/e2e/$file")
            "/sdcard/e2e/$file"
        } catch (e: Exception) { "(screenshot failed: ${e.javaClass.simpleName})" } // expected: diagnostics only
    }

    // ------------------------------------------------------------------------------------------------ what the screen shows

    /** The visible screen: its nodes (class, words without numbers, state, coarse place) and the map camera. */
    private data class Snap(val nodes: List<String>, val zoom: Double, val bearing: Double, val tilt: Double, val lat: Double, val lon: Double,
                            val windows: Int)

    private fun snap(): Snap {
        val nodes = appNodes().mapNotNull { o -> runCatching {
            val b = o.visibleBounds
            "${o.className?.substringAfterLast('.')}|${norm(o.text)}|${norm(o.contentDescription)}|${o.isSelected}|${o.isChecked}|${o.isEnabled}|" +
                "${b.left / CELL},${b.top / CELL},${b.right / CELL},${b.bottom / CELL}"
        }.getOrNull() }.sorted()
        var cam = doubleArrayOf(0.0, 0.0, 0.0, 0.0, 0.0)
        onMap { m -> m.cameraPosition.let { c -> cam = doubleArrayOf(c.zoom, c.bearing, c.tilt, c.target?.latitude ?: 0.0, c.target?.longitude ?: 0.0) } }
        return Snap(nodes, cam[0], cam[1], cam[2], cam[3], cam[4], appWindows())
    }

    /** What changed between [a] and [b] in words; null = nothing visible. */
    private fun changed(a: Snap, b: Snap): String? {
        val out = mutableListOf<String>()
        if (a.windows != b.windows) out += "windows ${a.windows}→${b.windows}"
        if (a.nodes != b.nodes) {
            val gone = a.nodes - b.nodes.toSet(); val new = b.nodes - a.nodes.toSet()
            out += "screen (+${new.size} −${gone.size}${new.firstNotNullOfOrNull { words(it) }?.let { " „$it“" } ?: ""})"
        }
        if (abs(a.zoom - b.zoom) > 0.05) out += "zoom"
        if (abs(((a.bearing - b.bearing + 540) % 360) - 180) > 2) out += "bearing"
        if (abs(a.tilt - b.tilt) > 2) out += "tilt"
        if (com.onpath.app.data.Geo.distance(GeoPoint(a.lat, a.lon), GeoPoint(b.lat, b.lon)) > CAMERA_M) out += "camera moved"
        return out.takeIf { it.isNotEmpty() }?.joinToString(", ")
    }

    private fun words(node: String): String? = node.split('|').let { p -> p.getOrNull(1)?.ifBlank { null } ?: p.getOrNull(2)?.ifBlank { null } }

    private fun appNodes(): List<UiObject2> {
        if (Build.VERSION.SDK_INT >= 34) InstrumentationRegistry.getInstrumentation().uiAutomation.clearCache()
        device.waitForIdle(300)
        return try { device.findObjects(By.pkg(APP)) } catch (e: Exception) { emptyList() } // expected: a window changed while read – next look
    }

    /** The visible clickable controls by key (name without numbers, else its inner words, else class + place). */
    private fun controls(): List<Pair<String, UiObject2>> = appNodes().filter { o -> runCatching { o.isClickable && o.isEnabled &&
            o.visibleBounds.let { it.width() >= 8 && it.height() >= 8 } }.getOrDefault(false) }
        .mapNotNull { o -> runCatching { keyOf(o) to o }.getOrNull() }
        .distinctBy { it.first }

    private fun keyOf(o: UiObject2): String {
        norm(o.contentDescription).ifBlank { null }?.let { return it }
        norm(o.text).ifBlank { null }?.let { return it }
        val inner = o.findObjects(By.text(java.util.regex.Pattern.compile(".+", java.util.regex.Pattern.DOTALL))).mapNotNull { norm(it.text).ifBlank { null } } +
            o.findObjects(By.desc(java.util.regex.Pattern.compile(".+", java.util.regex.Pattern.DOTALL))).mapNotNull { norm(it.contentDescription).ifBlank { null } }
        if (inner.isNotEmpty()) return inner.take(2).joinToString(" / ")
        val b = o.visibleBounds
        return "${o.className?.substringAfterLast('.')}@${b.centerX() * 10 / device.displayWidth},${b.centerY() * 10 / device.displayHeight}"
    }

    private fun norm(s: String?): String = (s ?: "").replace(Regex("[0-9]+([.,:][0-9]+)*"), "#").replace(Regex("\\s+"), " ").trim().take(70)

    /** Wait signs on screen now: the pill and the box / window (their test tags, seen as resource ids). */
    private fun waitSigns(): Int {
        if (Build.VERSION.SDK_INT >= 34) InstrumentationRegistry.getInstrumentation().uiAutomation.clearCache()
        return try { device.findObjects(By.res(WaitTags.PILL)).size + device.findObjects(By.res(WaitTags.WINDOW)).size } catch (e: Exception) { 0 } // expected: tree changed while read
    }

    /** The app's windows on screen (main + dialogs, sheets, menus). */
    private fun appWindows(): Int = try {
        InstrumentationRegistry.getInstrumentation().uiAutomation.windows.count { w -> w.root?.packageName == APP }
    } catch (e: Exception) { -1 } // expected: windows changed while read

    private val denyWords by lazy {
        listOf(Res.string.nav_save_recording, Res.string.nav_delete_tour, Res.string.nav_delete_tour_short, Res.string.common_delete,
            Res.string.plan_close_plan, Res.string.plan_menu_record_without_plan, Res.string.plan_open_google_maps, Res.string.plan_menu_help,
            Res.string.routes_review_share, Res.string.common_export_gpx, Res.string.routes_browser_plan, Res.string.plan_remove_pin,
            Res.string.nav_action_pause, Res.string.nav_end_tour, Res.string.common_resume)
            .map { norm(Txt.s(it)).lowercase() }
    }

    /** Never tapped by the crawl: deletes, shares, leaving the app; Stop / End / Resume have their own sequence. */
    private fun denied(key: String): Boolean {
        val k = key.lowercase()
        return denyWords.any { w -> k == w || k.startsWith("$w ") || k.startsWith("$w /") } || "delete" in k || "share" in k ||
            "löschen" in k || "teilen" in k
    }

    // ------------------------------------------------------------------------------------------------ where we are, and back

    private fun mode(): AppMode? = read { it.tourSession.mode }
    /** Nothing over the map: no page, sheet, menu, card or question (the view model's flags, read only). */
    private fun calm(): Boolean = read { v -> !v.routes.open && !v.settingsSlice.showSettings && v.planRoute.timeDetails == null &&
            !v.searchFlow.searchOpen && !v.placeMenus.mapOverlayOpen && v.routesFlow.shown == null && !v.planEdit.routeDetailsOpen &&
            v.recent.bin == null && v.dayPick.ui == null && v.selectedPoi == null && v.activityCheckSlice.activityCheck == null } &&
        !menuShown() && !endSheet()
    private fun what(): String = read { v -> "mode ${v.tourSession.mode}, routes ${v.routes.open}, settings ${v.settingsSlice.showSettings}, " +
        "timeDetails ${v.planRoute.timeDetails != null}, search ${v.searchFlow.searchOpen}, overlay ${v.placeMenus.mapOverlayOpen}, " +
        "shown ${v.routesFlow.shown != null}, routeDetails ${v.planEdit.routeDetailsOpen}, bin ${v.recent.bin != null}, dayPick ${v.dayPick.ui != null}, " +
        "poi ${v.selectedPoi != null}, activityCheck ${v.activityCheckSlice.activityCheck != null}" } + ", menu ${menuShown()}, endSheet ${endSheet()}"
    private fun menuShown() = findFresh(By.text(Txt.s(Res.string.plan_menu_my_routes)), 200) != null

    private fun navHome() = mode() == AppMode.NAVIGATE && calm()
    private fun planHome() = mode() == AppMode.PLAN && calm()
    private fun menuOpen() = mode() == AppMode.PLAN && menuShown() && read { !it.routes.open && !it.settingsSlice.showSettings && it.planRoute.timeDetails == null }
    private fun toursHome() = read { it.routes.open && !it.settingsSlice.showSettings && it.dayPick.ui == null && it.planRoute.timeDetails == null } &&
        !menuShown() && findFresh(By.text(Txt.s(Res.string.routes_tab_planned)), 1_000) != null && findFresh(By.text(Txt.s(Res.string.routes_tab_done)), 500) != null

    /** Pages where Android's Back was found to do nothing (said once each). */
    private val deafBack = mutableSetOf<String>()

    /**
     * One step out: the end sheet's Cancel, else Android's Back. A Back that changes nothing on a page that is not the map
     * is a finding (said once per page); the page's own ← then takes over so the walk goes on.
     */
    private fun stepOut(where: String) {
        if (endSheet()) { quickTap(findFresh(By.text(Txt.s(Res.string.common_cancel)), 2_000)); pause(600, "the sheet closes"); return }
        val before = snap(); val flags = what()
        device.pressBack(); pause(700, "Back takes effect")
        if (changed(before, snap()) != null || what() != flags) return
        val page = before.nodes.firstNotNullOfOrNull { words(it) } ?: "?"
        if (deafBack.add(page)) finding(where, "Android Back", "Back did nothing on „$page“ ($flags)")
        val arrow = findFresh(By.desc(Txt.s(Res.string.common_back)), 1_000)
        if (arrow != null) { quickTap(arrow); pause(700, "the page's own ← ") }
    }

    /** Back to Navigate: Back (in Plan during a tour it goes to Navigate). */
    private fun goNavHome() {
        repeat(6) { if (navHome()) return; stepOut("way back to Navigate") }
    }

    private fun goPlanHome() {
        repeat(6) {
            if (planHome()) return
            if (navHome()) {
                quickTap(findFresh(By.desc(Txt.s(Res.string.nav_change_plan)), 2_000) ?: findFresh(By.text(Txt.s(Res.string.nav_change_plan)), 2_000))
                pause(1_000, "the switch to Plan")
            } else stepOut("way back to Plan")
        }
    }

    private fun goMenu() {
        if (menuOpen()) return
        goPlanHome()
        quickTap(findFresh(By.desc(Txt.s(Res.string.plan_menu)), 3_000)); pause(700, "the menu opens")
    }

    private fun goToursHome() {
        repeat(4) {
            if (toursHome()) return
            if (read { it.routes.open }) { stepOut("way back to Meine Touren"); return@repeat }
            goMenu()
            quickTap(findFresh(By.text(Txt.s(Res.string.plan_menu_my_routes)), 3_000)); pause(1_200, "Meine Touren opens")
        }
    }

    /** Out of an opened tour: Back until Meine Touren's list or the map. */
    private fun goBackOut() {
        repeat(3) { if (toursHome() || navHome() || planHome()) return; stepOut("way out of a tour") }
    }

    private fun endSheet() = findFresh(By.text(Txt.s(Res.string.nav_end_tour_title)), 200) != null

    /** An opened tour's screen, for "still there": its controls' keys. */
    private data class Base(val keys: Set<String>, val mode: AppMode?, val routes: Boolean)
    private fun baseline() = Base(controls().map { it.first }.toSet(), mode(), read { it.routes.open })
    private fun sameScreen(b: Base): Boolean {
        if (mode() != b.mode || read { it.routes.open } != b.routes) return false
        val now = controls().map { it.first }.toSet()
        return now.intersect(b.keys).size >= (b.keys.size * 0.7).toInt().coerceAtLeast(1)
    }

    private fun points(): Int = RecordingService.state.value?.track?.sumOf { it.size } ?: 0

    private fun <T> read(f: (AppViewModel) -> T): T {
        var v: T? = null
        scenario.onActivity { v = f(vm(it)) }
        @Suppress("UNCHECKED_CAST") return v as T
    }

    private companion object {
        const val TAG = "TourTapAll"
        const val APP = "com.onpath.app"
        /** Place cells (px) for "moved": smaller moves are layout jitter, not an answer. */
        const val CELL = 24
        /** The demo ride moves the following camera ~2 m/s: a jump beyond this is the tap's. */
        const val CAMERA_M = 40.0
        /** One more track point within this, else the track stopped (the ride: 2 m/s). */
        const val GROW_MS = 15_000L
        /** A tap waits for the next track point only when none came for this long. */
        const val GROW_WINDOW_MS = 6_000L
        val GOAL = GeoPoint(MERAN_LAT + 0.012, MERAN_LON + 0.006)
        const val SIMPLE = "E2E Flow3 simple"
        const val TRIP = "E2E Flow3 three days"
        const val DONE = "E2E Flow3 done"
        const val POI_ID = "flow3-poi"
        const val POI_LAT = 46.6725
        const val POI_LON = 11.1712
        val POIS = """{"type":"FeatureCollection","features":[
            {"type":"Feature","geometry":{"type":"Point","coordinates":[$POI_LON,$POI_LAT]},"properties":{"kind":"restaurant","name":"Flow Drei","id":"$POI_ID"}}
        ]}"""
    }
}
