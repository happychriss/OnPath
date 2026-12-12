package com.onpath.app.e2e

import android.content.Intent
import android.net.Uri
import android.os.SystemClock
import android.util.Log
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiSelector
import com.onpath.app.BuildConfig
import com.onpath.app.MainActivity
import com.onpath.app.cells.CellId
import com.onpath.app.cells.CellState
import com.onpath.app.data.Tour
import com.onpath.app.data.TourDb
import com.onpath.app.data.TourKind
import com.onpath.app.debug.Problems
import com.onpath.app.e2e.suite.PreparedTourSteps
import com.onpath.app.routing.GeoPoint
import com.onpath.app.ui.AppViewModel
import com.onpath.strings.Res
import com.onpath.strings.Txt
import com.onpath.strings.common_ok
import com.onpath.strings.common_save
import com.onpath.strings.common_resume
import com.onpath.strings.maps_build_new_title
import com.onpath.strings.nav_action_pause
import com.onpath.strings.nav_end_tour
import com.onpath.strings.nav_end_tour_title
import com.onpath.strings.nav_save_recording
import com.onpath.strings.plan_go_here
import com.onpath.strings.plan_menu
import com.onpath.strings.plan_menu_my_routes
import com.onpath.strings.plan_save_route
import com.onpath.strings.plan_start_here
import com.onpath.strings.routes_overview_plan
import com.onpath.strings.routes_tab_done
import com.onpath.strings.routes_tab_planned
import com.onpath.strings.routes_tag_changed
import com.onpath.strings.sync_pair
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.regex.Pattern
import kotlin.concurrent.thread

/**
 * „Die Kette“ (Chriss 2026-12-05 18:03; tools/ci/chain.sh): the phone's part of unknown area → a trip planned on the phone
 * → browser sync → changed in the browser → back on the phone → navigation → saved → listed in „Meine Touren“. One step per
 * instrumentation run (`-e step plan|pair|pull|ride -e title <T>`), against the real TEST map server and planner, so the app's
 * data stays between the steps (only `plan` starts afresh). Every action goes through the screen (UiAutomator: taps, holds, a
 * pinch, typing); the app's state is only read – for waits and the marks. Marks: logcat tag ONPATH_CHAIN (see chain.sh;
 * `pair` adds `paired`).
 *
 * `pair` takes the planner's link (`-e link <…/p/#pair=…>`): opened on the phone (the camera scan's stand-in), check digits
 * shown → „Verbinden“ tapped. Nothing is stored before that tap (PairingFlow), so the link opened alone (`am start`) never pairs.
 *
 * Without `-e step` (the normal E2E runs) it is skipped: it builds real map areas on the server.
 */
@RunWith(AndroidJUnit4::class)
class ChainE2ETest : E2EBase() {
    private val args get() = InstrumentationRegistry.getArguments()
    private val ctx get() = InstrumentationRegistry.getInstrumentation().targetContext
    private val step: String? get() = args.getString("step")
    private val title: String get() = args.getString("title") ?: "Kette"
    private fun arg(k: String): String = args.getString(k) ?: throw ChainFail("no -e $k")

    private class ChainFail(why: String) : RuntimeException(why)

    private fun mark(s: String) { Log.i(TAG, s) }
    private fun note(s: String) { Log.i(TAG, "note $s") }
    private fun failStep(why: String): Nothing { shot("fail"); throw ChainFail(why) }

    private fun <T> onVm(f: (AppViewModel) -> T): T { var r: T? = null; scenario.onActivity { r = f(vm(it)) }; @Suppress("UNCHECKED_CAST") return r as T }

    // a GPS receiver: a fix every 0.5 s at [here] (moved by the ride step)
    @Volatile private var here: GeoPoint? = null
    @Volatile private var gpsOn = false
    private fun startGps(at: GeoPoint) {
        here = at
        gpsAt(at.lat, at.lon)
        device.executeShellCommand("cmd location providers add-test-provider network")
        device.executeShellCommand("cmd location providers set-test-provider-enabled network true")
        gpsOn = true
        thread(isDaemon = true) {
            while (gpsOn) {
                here?.let { p -> for (prov in listOf("gps", "network"))
                    device.executeShellCommand("cmd location providers set-test-provider-location $prov --location ${p.lat},${p.lon} --accuracy 4") }
                pause(500, "the GPS thread: a fix every 0.5 s")
            }
        }
    }

    @Test fun chain() {
        val s = step
        assumeTrue("only from tools/ci/chain.sh (-e step …): builds real map areas", s != null)
        try {
            // asked for by chain.sh: a build without the key is a red step with its mark, not a silent skip (chain.sh reads marks only)
            if (BuildConfig.MAP_SERVER_KEY.isEmpty()) throw ChainFail("this build has no map server key (-Ponpath.e2e=true, TEST key in ~/.gradle/gradle.properties)")
            when (s) {
                "plan" -> plan()
                "pair" -> pair()
                "pull" -> pull()
                "ride" -> ride()
                else -> throw ChainFail("unknown step $s")
            }
        } catch (t: Throwable) {
            val why = (t.message ?: t.javaClass.simpleName).replace('\n', ' ').take(400)
            mark("fail step=$s why=$why")
            if (launched) try { note("state ${state().take(600)}") } catch (_: Throwable) {} // expected: app already gone – diagnostics only
            throw t
        } finally {
            gpsOn = false
            device.executeShellCommand("cmd location providers remove-test-provider network")
        }
    }

    /** The app as it is (no data cleared): the steps after `plan` go on with what the earlier ones left. */
    private fun open(intent: Intent? = null) {
        // German, like the owner's phone (the marks' words: „Geändert“); stored in the app's prefs, so after plan's clean-up
        com.onpath.app.data.AppLanguage.set(ctx, com.onpath.app.data.LanguageChoice.GERMAN)
        wakeScreen()
        dismissSystemDialogs()
        scenario = if (intent != null) ActivityScenario.launch(intent) else ActivityScenario.launch(MainActivity::class.java)
        showOverLockScreen()
        waitForMap()
        dismissSystemDialogs()
    }

    // ---------------------------------------------------------------------------------------------------------- plan

    private fun plan() {
        val from = GeoPoint(arg("lat").toDouble(), arg("lon").toDouble())
        val to = GeoPoint(arg("lat2").toDouble(), arg("lon2").toDouble())
        val cell = CellId.at(from) ?: failStep("no map area at $from")
        if (cell.id != arg("cell")) note("cell ${arg("cell")} given, the start lies in ${cell.id}")
        // a fresh start like a new phone, through the app's own folders (FirstMapDownloadE2ETest): no map, no pairing
        ctx.getSharedPreferences("onpath", 0).edit().clear().commit()
        com.onpath.app.data.Prefs(ctx).apply { setupWelcomeSeen = true; vibrationFelt = com.onpath.app.setup.Felt.YES }
        ctx.getSharedPreferences("backup", 0).edit().putBoolean("restoreOffered", true).commit()
        dataDir.deleteRecursively(); dataDir.mkdirs()
        File(ctx.filesDir, com.onpath.app.plansync.SyncFiles.DIR).deleteRecursively()
        // no tours either, like a new phone: a recording left by an earlier run would open „Unterbrochene Tour“ over the map,
        // and earlier runs' plans would go to the new browser too and could carry their own „Geändert“
        TourDb.get(ctx).let { db -> val old = db.listTours(); old.forEach { db.deleteTour(it.id) }; if (old.isNotEmpty()) note("${old.size} old tours removed") }
        Problems.clear()
        startGps(from)
        val t0 = SystemClock.elapsedRealtime()
        open()
        if (onVm { it.blockingMissing.isNotEmpty() }) failStep("the missing-data screen: this build has no world overview (onpath.overviewAssets)")

        // the map for here: the unknown area is built by the server first („Karten für eine neue Gegend“)
        waitArea(cell, t0, "start")

        // like a user: the start held on a way near here („Als Start“), then the map pinched out until the destination lies in
        // the open map and a way there held („Als Ziel“). On a way, not on the bare spot: a random spot in the fields can lie
        // more than the router's 1 km from any way (run 2026-12-05 20:40: „Punkt 1 → 2: kein Weg gefunden“ in 0.1 s)
        val (ax, ay) = wayNear(from, bringIntoOpenMap(from))
        shot("1a-before-start-hold")
        hold(ax, ay, takeAddMenu = false)
        (findFresh(By.text(Txt.s(Res.string.plan_start_here)), 8_000) ?: failStep("no „${Txt.s(Res.string.plan_start_here)}“ after the hold near $from")).click()
        waitUntil("the start is set", 20_000, onTimeout = { shot("no-start"); state() }) { waypointCount() == 1 }
        val (bx, by) = wayNear(to, bringIntoOpenMap(to))
        shot("1b-before-destination-hold")
        hold(bx, by, takeAddMenu = false)
        findFresh(By.text(Txt.s(Res.string.plan_go_here)), 8_000)?.click() ?: note("no „Als Ziel“ menu after the destination hold – the hold added it")
        waitUntil("the plan has start and destination", 20_000, onTimeout = { shot("no-plan"); state() }) { waypointCount() >= 2 }
        // the destination's area: unknown too (the eastern neighbour) – its window, then the route
        CellId.at(to)?.takeIf { it != cell }?.let { waitArea(it, SystemClock.elapsedRealtime(), "destination") }
        val t1 = SystemClock.elapsedRealtime()
        waitUntil("the route is computed along the ways", 15 * 60_000L, onTimeout = { shot("no-route"); state() }) {
            answerQuestions()
            onVm { v -> !v.planRun.routing && v.route?.legs?.let { l -> l.isNotEmpty() && l.none { it.straight } } == true &&
                v.mapData.mapLoadUi(v.cells.states.value, SystemClock.uptimeMillis()) == null }
        }
        note("route after ${(SystemClock.elapsedRealtime() - t1) / 1000} s, ${onVm { it.route?.distanceM }?.let { "%.1f".format(it / 1000) }} km")
        shot("2-planned")

        // ☰ → „Plan speichern“ → the name → Speichern
        (findFresh(By.desc(Txt.s(Res.string.plan_menu)), 8_000) ?: failStep("no ☰")).click()
        (findFresh(By.text(Txt.s(Res.string.plan_save_route)), 5_000) ?: failStep("no „Plan speichern“ in ☰")).click()
        val field = findFresh(By.clazz("android.widget.EditText"), 8_000) ?: failStep("no name field in the save dialog")
        field.text = title
        pause(500, "the typed name reaches the field")
        (findFresh(By.text(Txt.s(Res.string.common_save)), 5_000) ?: failStep("no Speichern")).click()
        val saved = waitTour("the saved plan „$title“", 20_000) { it.kind == TourKind.PLANNED && it.name == title }
        shot("3-saved")
        mark("plan saved uuid=${saved.uuid}")
    }

    /** Waits (15 min) until [cell] is on the phone and its window is gone; logs the area mark with the seconds waited. */
    private fun waitArea(cell: CellId, t0: Long, which: String) {
        var sawBuildTitle = false
        var sawWindow = false
        var shotWindow = false
        val buildTitle = Txt.s(Res.string.maps_build_new_title)
        val end = t0 + 15 * 60_000L
        var n = 0
        while (true) {
            val (ready, ui) = onVm { v ->
                val st = v.cells.states.value
                val ok = st[cell] is CellState.Ready || v.cells.installed.value.any { it.id == cell }
                ok to v.mapData.mapLoadUi(st, SystemClock.uptimeMillis())
            }
            if (ui != null) {
                sawWindow = true
                if (ui.kind == com.onpath.app.ui.MapLoadUi.Kind.FAILED) failStep("the map for $which (${cell.id}) failed: ${ui.reason}")
                if (n++ % 8 == 0 && device.findObject(By.text(buildTitle)) != null) {
                    sawBuildTitle = true
                    if (!shotWindow) { shotWindow = true; shot("0-build-window-$which") }
                }
            }
            answerQuestions()
            if (ready && ui == null) break
            if (SystemClock.elapsedRealtime() > end) failStep("the area ${cell.id} ($which) not there within 15 min (window: $sawWindow)")
            pause(250, "poll interval while the area is built and loaded")
        }
        val waitS = (SystemClock.elapsedRealtime() - t0) / 1000
        mark("area=${cell.id} ready wait_s=$waitS")
        note("area ${cell.id} ($which): window shown $sawWindow, „$buildTitle“ seen $sawBuildTitle")
    }

    /** Boxes in the way that a user answers: the long-route question („Berechnen“), a map question („Laden“). */
    private fun answerQuestions() {
        for (word in listOf("Berechnen", "Laden")) {
            val b = device.findObject(By.text(word)) ?: continue
            if (b.isClickable || b.parent?.isClickable == true) { note("answered „$word“"); b.click(); pause(500, "the box closes") }
        }
    }

    /**
     * Pinches the map out (two fingers, like a user) until [p] lies in the open map – right of the middle, above the sheet –
     * and returns its screen point. Only read from the map: where [p] is drawn.
     */
    private fun bringIntoOpenMap(p: GeoPoint): Pair<Float, Float> {
        val loc = IntArray(2)
        scenario.onActivity { a -> mapView(a)!!.getLocationOnScreen(loc) }
        val (w, h) = mapSize()
        fun at(): Pair<Float, Float> {
            var r = -1f to -1f
            onMap { m -> m.projection.toScreenLocation(org.maplibre.android.geometry.LatLng(p.lat, p.lon)).let { s -> r = (loc[0] + s.x) to (loc[1] + s.y) } }
            return r
        }
        fun open(s: Pair<Float, Float>) = s.first in loc[0] + w * 0.12f..loc[0] + w * 0.88f && s.second in loc[1] + h * 0.18f..loc[1] + h * 0.50f
        repeat(20) { i ->
            // a map window over the map (a neighbour area coming in) swallows the pinch: wait until it is gone
            waitUntil("no map window before pinch ${i + 1}", 15 * 60_000L, onTimeout = { shot("window-before-pinch"); state() }) {
                answerQuestions()
                onVm { v -> v.mapData.mapLoadUi(v.cells.states.value, SystemClock.uptimeMillis()) == null }
            }
            val s = at()
            if (open(s)) return s
            var zoom = 0.0
            onMap { m -> zoom = m.cameraPosition.zoom }
            note("pinch ${i + 1}: zoom ${"%.1f".format(java.util.Locale.ROOT, zoom)}, the point at ${s.first.toInt()},${s.second.toInt()}")
            val cx = loc[0] + w / 2f; val cy = loc[1] + h * 0.34f
            val any = device.findObject(UiSelector().packageName(ctx.packageName))
            any.performTwoPointerGesture(
                android.graphics.Point((cx - w * 0.30f).toInt(), cy.toInt()), android.graphics.Point((cx + w * 0.30f).toInt(), cy.toInt()),
                android.graphics.Point((cx - w * 0.05f).toInt(), cy.toInt()), android.graphics.Point((cx + w * 0.05f).toInt(), cy.toInt()), 40)
            pause(1_200, "the pinched camera settles (pinch ${i + 1})")
        }
        val s = at()
        if (!open(s)) failStep("the destination $p is not in the open map after pinching out (at ${s.first.toInt()},${s.second.toInt()}, map ${w.toInt()}x${h.toInt()})")
        return s
    }


    /**
     * A screen point on a way (road, track, path) as the map draws it near [p] (at [s], its screen point now): the nearest
     * vertex of a drawn way within 150 px – only read from the map; [s] itself when none is drawn there.
     */
    private fun wayNear(p: GeoPoint, s: Pair<Float, Float>): Pair<Float, Float> {
        val loc = IntArray(2)
        scenario.onActivity { a -> mapView(a)!!.getLocationOnScreen(loc) }
        var best: Pair<Float, Float>? = null
        onMap { m ->
            val ids = m.style?.layers?.map { it.id }?.filter { (it.startsWith("road-") || it.startsWith("track-") || it.startsWith("path-")) &&
                !it.contains("casing") && !it.contains("tunnel") && !it.contains("edge") }?.toTypedArray() ?: emptyArray()
            val x = s.first - loc[0]; val y = s.second - loc[1]
            val box = android.graphics.RectF(x - 150, y - 150, x + 150, y + 150)
            var bestD = Float.MAX_VALUE
            for (f in m.queryRenderedFeatures(box, *ids)) {
                val g = f.geometry()
                val lines = when (g) {
                    is org.maplibre.geojson.LineString -> listOf(g.coordinates())
                    is org.maplibre.geojson.MultiLineString -> g.coordinates()
                    else -> emptyList()
                }
                for (c in lines.flatten()) {
                    val q = m.projection.toScreenLocation(org.maplibre.android.geometry.LatLng(c.latitude(), c.longitude()))
                    val d = (q.x - x) * (q.x - x) + (q.y - y) * (q.y - y)
                    if (d < bestD && box.contains(q.x, q.y)) { bestD = d; best = (loc[0] + q.x) to (loc[1] + q.y) }
                }
            }
        }
        if (best == null) note("no way drawn near $p – held on the spot itself")
        return best ?: s
    }

    private fun waitTour(what: String, ms: Long, f: (Tour) -> Boolean): Tour {
        val db = TourDb.get(ctx)
        var t: Tour? = null
        waitUntil(what, ms, onTimeout = { shot("no-tour"); state() }) { t = db.listTours().filter(f).maxByOrNull { it.createdMs }; t != null }
        return t!!
    }

    // ---------------------------------------------------------------------------------------------------------- pair

    /**
     * The planner's pairing link opened on the phone (the camera scan's stand-in, `-e link`), its check digits shown →
     * „Verbinden“; the step stays until the pairing's own sync pass is through (PlanSync.pair: a fresh ledger, so every saved
     * plan goes up in that pass – the browser finds the trip in `edit`). Not a second round: with the browser closed between
     * `link` and `edit` the phone's next periodic pass can be minutes away (run 2026-12-06 00:30: none within 90 s).
     */
    private fun pair() {
        val link = arg("link")
        open(Intent(Intent.ACTION_VIEW, Uri.parse(link)).setClassName(ctx, MainActivity::class.java.name))
        val pairWord = Txt.s(Res.string.sync_pair)
        val b = findFresh(By.text(pairWord), 20_000) ?: failStep("no „$pairWord“ after the pairing link – ${state()}")
        shot("0-check-digits")
        val t = System.currentTimeMillis()
        b.click()
        waitUntil("paired and the pairing's sync pass through", 90_000, onTimeout = { shot("not-paired"); "sync ${onVm { it.sync.state.value }}" }) {
            onVm { v -> v.sync.state.value.let { it.paired && !it.running && it.checkedMs > t && it.lastOkMs > t } }
        }
        onVm { it.sync.state.value }.let { if (it.problem != null) failStep("the pairing's sync pass: ${it.problem}") }
        shot("1-paired")
        mark("paired")
    }

    // ---------------------------------------------------------------------------------------------------------- pull

    /**
     * The browser's change back on the phone (captain 2026-12-06, variant b): the browser put one stop on the route, so the
     * same plan (uuid) comes back with one point more, and its row in Meine Touren → Geplant carries „Geändert“.
     */
    private fun pull() {
        val db = TourDb.get(ctx)
        val before = db.listTours().filter { it.kind == TourKind.PLANNED && it.name == title }.maxByOrNull { it.createdMs }
            ?: failStep("no plan „$title“ on the phone")
        val pointsBefore = before.waypoints.size
        open()
        // the browser's change comes with the app's sync (about every 15 s while it is open)
        val changed = waitTour("the browser's change (points $pointsBefore → ${pointsBefore + 1})", 3 * 60_000L) {
            it.kind == TourKind.PLANNED && it.uuid == before.uuid && it.waypoints.size == pointsBefore + 1
        }
        openMyRoutes(Txt.s(Res.string.routes_tab_planned))
        findFresh(By.text(title), 15_000) ?: failStep("„$title“ not in Meine Touren")
        val changedWord = Txt.s(Res.string.routes_tag_changed)
        // the tag on THIS row: the title's card (title and tag share a parent; the card is a level or two up)
        var tagSeen = false
        val end = SystemClock.elapsedRealtime() + 10_000
        while (!tagSeen && SystemClock.elapsedRealtime() < end) {
            val r = findFresh(By.text(title), 2_000)
            tagSeen = generateSequence(r?.parent) { it.parent }.take(3).any { it.findObject(By.textContains(changedWord)) != null }
            if (!tagSeen) pause(500, "poll interval: the row's tag")
        }
        shot("0-meine-touren")
        val km = "%.1f".format(java.util.Locale.ROOT, changed.distanceM / 1000)
        mark("pulled points=${changed.waypoints.size} km=$km changed=${if (tagSeen) "yes" else "no"}")
        if (!tagSeen) failStep("„$changedWord“ not shown at „$title“ (points $pointsBefore → ${changed.waypoints.size})")
    }

    private fun openMyRoutes(tab: String) {
        (findFresh(By.desc(Txt.s(Res.string.plan_menu)), 10_000) ?: failStep("no ☰ – ${state()}")).click()
        (findFresh(By.text(Txt.s(Res.string.plan_menu_my_routes)), 5_000) ?: failStep("no „Meine Touren“ in ☰")).click()
        clickTab(tab)
        pause(1_000, "the tab's rows are drawn")
    }

    /** The tab carries its count since 2026-12 („Geplant  1“). */
    private fun clickTab(tab: String) =
        (findFresh(By.text(Pattern.compile("^" + Pattern.quote(tab) + "(\\s+\\d+)?$")), 8_000) ?: failStep("no tab „$tab“ in Meine Touren")).click()

    // ---------------------------------------------------------------------------------------------------------- ride

    private fun ride() {
        val db = TourDb.get(ctx)
        val plan = db.listTours().filter { it.kind == TourKind.PLANNED && it.name == title }.maxByOrNull { it.createdMs }
            ?: failStep("no plan „$title“ on the phone")
        val start = plan.waypoints.firstOrNull()?.let { GeoPoint(it.lat, it.lon) } ?: failStep("the plan has no points")
        startGps(start)
        open()
        waitUntil("GPS fix in the app", 20_000) { onVm { it.tracker.location.value != null } }
        // Meine Touren → the trip → its day sheet → „Tag 1“
        openMyRoutes(Txt.s(Res.string.routes_tab_planned))
        (findFresh(By.text(title), 15_000) ?: failStep("„$title“ not in Meine Touren")).click()
        val day1 = com.onpath.app.routing.DayRowText.day(1)
        // a trip of one day opens its overview instead: „Planen“ brings it onto the map
        val overviewPlan = By.text(Txt.s(Res.string.routes_overview_plan))
        findFresh(overviewPlan, 10_000)?.let { shot("0-overview"); it.click() } ?:
        findFresh(By.text(day1), 10_000)?.let { shot("0-day-sheet"); it.click() } ?: note("no day sheet („$day1“) – a trip of one day")
        waitUntil("the day is the plan and routed", 15 * 60_000L, onTimeout = { shot("no-day-plan"); state() }) {
            answerQuestions()
            onVm { v -> !v.routes.open && v.plan.points.size >= 2 && !v.planRun.routing && v.route != null &&
                v.mapData.mapLoadUi(v.cells.states.value, SystemClock.uptimeMillis()) == null }
        }
        shot("1-day-plan")
        val line = onVm { v -> v.route!!.legs.flatMap { it.points } }
        // „Los geht’s“ and what comes before the tour as a person answers it: the map wait, „not all maps“, the setup guide
        val hands = Hands()
        PreparedTourSteps(hands, NewcomerSteps(hands, start), "chain").goAsAPerson()
        // walk along the route: ~2 m/s (a fix every 0.5 s, 1 m apart), until 150 m are recorded
        var walking = true
        thread(isDaemon = true) {
            var i = 0
            val pts = densify(line, 1.0)
            while (walking && i < pts.size) { here = pts[i++]; pause(500, "the walker: 1 m per fix") }
        }
        try {
            waitUntil("150 m recorded", 3 * 60_000L, onTimeout = { shot("no-distance"); state() }) {
                (com.onpath.app.recording.RecordingService.state.value?.distanceM ?: 0.0) > 150.0
            }
        } finally { walking = false }
        shot("2-navigate")
        val tourId = onVm { it.recState.value!!.tourId }
        // Anhalten → Tour beenden (held when the bar is locked) → „Tour speichern“
        press(Txt.s(Res.string.nav_action_pause))
        waitUntil("paused", 10_000, onTimeout = { shot("not-paused"); state() }) { com.onpath.app.recording.RecordingService.state.value?.paused == true }
        findFresh(By.text(Txt.s(Res.string.common_resume)), 5_000)
        press(Txt.s(Res.string.nav_end_tour))
        findFresh(By.text(Txt.s(Res.string.nav_end_tour_title)), 10_000) ?: failStep("no end sheet „${Txt.s(Res.string.nav_end_tour_title)}“")
        shot("3-end-sheet")
        (findFresh(By.text(Txt.s(Res.string.nav_save_recording)), 5_000) ?: failStep("no „Tour speichern“")).click()
        waitUntil("the tour has ended and is saved", 30_000, onTimeout = { shot("not-saved"); state() }) {
            onVm { it.recState.value == null } && db.getTour(tourId)?.state == "done"
        }
        mark("ride done")
        // Meine Touren: the plan under Geplant, the done tour under Gemacht
        device.findObject(By.text(Txt.s(Res.string.common_ok)))?.click()
        val done = db.getTour(tourId)!!
        openMyRoutes(Txt.s(Res.string.routes_tab_planned))
        findFresh(By.text(title), 15_000) ?: failStep("the plan „$title“ not in Meine Touren → Geplant")
        shot("4-geplant")
        clickTab(Txt.s(Res.string.routes_tab_done))
        var name = ""
        waitUntil("the done tour in Gemacht", 30_000, onTimeout = { shot("not-listed"); "name „$name“ – ${state()}" }) {
            name = db.getTour(tourId)?.name ?: ""
            name.isNotEmpty() && findFresh(By.text(name), 500) != null
        }
        shot("5-gemacht")
        mark("listed done uuid=${done.uuid}")
        note("done tour „$name“ ${"%.0f".format(db.getTour(tourId)!!.distanceM)} m, plan ${plan.uuid}")
    }

    /** A bar button: a tap when it shows its word, else held like a locked bar wants it (its TalkBack name). */
    private fun press(word: String) {
        val b = findFresh(By.text(word), 3_000)
        if (b != null) { b.click(); pause(500, "the tap gets through"); return }
        holdButton(word, ms = 3_000)
    }

    private fun densify(pts: List<GeoPoint>, stepM: Double): List<GeoPoint> {
        val out = ArrayList<GeoPoint>()
        for ((a, b) in pts.zipWithNext()) {
            val d = com.onpath.app.data.Geo.distance(a, b)
            val n = maxOf(1, (d / stepM).toInt())
            for (k in 0 until n) out += GeoPoint(a.lat + (b.lat - a.lat) * k / n, a.lon + (b.lon - a.lon) * k / n)
        }
        pts.lastOrNull()?.let { out += it }
        return out
    }

    private companion object { const val TAG = "ONPATH_CHAIN" }
}
