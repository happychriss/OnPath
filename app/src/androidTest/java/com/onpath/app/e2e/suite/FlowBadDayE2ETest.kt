package com.onpath.app.e2e.suite

import android.app.Activity as AndroidActivity
import android.app.Instrumentation
import android.content.Intent
import android.net.Uri
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.BySelector
import com.onpath.app.data.Format
import com.onpath.app.data.Geo
import com.onpath.app.data.Prefs
import com.onpath.app.data.TourDb
import com.onpath.app.data.TourKind
import com.onpath.app.debug.Problems
import com.onpath.app.domain.AppMode
import com.onpath.app.navigation.NavPrompt
import com.onpath.app.navigation.NavState
import com.onpath.app.navigation.NavText
import com.onpath.app.recording.RecordingService
import com.onpath.app.routing.Activity
import com.onpath.app.routing.GeoPoint
import com.onpath.app.ui.AppViewModel
import com.onpath.strings.Res
import com.onpath.strings.Txt
import com.onpath.strings.backup_offer_restore
import com.onpath.strings.common_delete
import com.onpath.strings.common_export_gpx
import com.onpath.strings.common_more
import com.onpath.strings.common_recycle_bin
import com.onpath.strings.common_restore
import com.onpath.strings.common_settings
import com.onpath.strings.maps_clean_up
import com.onpath.strings.maps_unused_delete
import com.onpath.strings.maps_downloaded
import com.onpath.strings.maps_offline_title
import com.onpath.strings.msg_route_updated_newer_data
import com.onpath.strings.nav_arrived_title
import com.onpath.strings.nav_battery_title
import com.onpath.strings.nav_change_plan
import com.onpath.strings.nav_end_tour
import com.onpath.strings.nav_no_gps
import com.onpath.strings.nav_off_route
import com.onpath.strings.nav_ride_not_counted
import com.onpath.strings.nav_ride_q_without
import com.onpath.strings.plan_add_as_stop
import com.onpath.strings.plan_back_nav
import com.onpath.strings.plan_back_nav_desc
import com.onpath.strings.plan_bar_go
import com.onpath.strings.plan_menu
import com.onpath.strings.plan_menu_my_routes
import com.onpath.strings.plan_share_plan
import com.onpath.strings.plan_start_here
import com.onpath.strings.routes_import_gpx
import com.onpath.strings.routes_options_desc
import com.onpath.strings.routes_saved_open
import com.onpath.strings.routes_tab_done
import com.onpath.strings.routes_tab_planned
import com.onpath.strings.routes_track_saved
import com.onpath.strings.routes_unfinished_continue
import com.onpath.strings.routes_unfinished_title
import com.onpath.strings.settings_page_map
import com.onpath.strings.voice_name_f
import com.onpath.strings.voice_name_m
import com.onpath.strings.voice_way_cycleway
import com.onpath.strings.voice_way_cycleway_named
import com.onpath.strings.voice_way_path
import com.onpath.strings.voice_way_path_named
import com.onpath.strings.voice_way_road
import com.onpath.strings.voice_way_track
import com.onpath.strings.voice_way_track_named
import com.onpath.strings.voice_way_way
import org.junit.After
import org.junit.runner.RunWith
import java.io.File
import java.util.Properties
import java.util.regex.Pattern
import kotlin.concurrent.thread

/**
 * Flow 3 of the full suite (Chriss 2026-12-11, docs/team/full-suite.md): „Der Tag, an dem alles schiefgeht, und der Abend
 * danach“. A hike in Meran planned at home, newer routing data while planning, then out: offline, off the route, a stop
 * added, the app killed and the phone restarted, GPS gone, a stretch by bus, the battery low, home again – saved, the
 * evening in My tours (link, GPX out and in), deleted by mistake and restored, the update and the new phone.
 *
 * Run by `tools/test/flow3.sh` in groups: what an instrumentation cannot survive (a kill, a reboot, `pm clear`, an older
 * build) the script does between them. The fake GPS (test providers, as a person walking) stays between the groups
 * ([keepTestGps]); what a later group compares (tour, points, position) is kept in the app's own files ([memo]).
 * Real taps as a person; the view model is only read, to wait and to check.
 */
@RunWith(AndroidJUnit4::class)
class FlowBadDayE2ETest : SuiteFlow() {
    override val flow = "flow3"
    override val keepTestGps = true

    private val ctx get() = InstrumentationRegistry.getInstrumentation().targetContext
    private val db get() = TourDb.get(ctx)
    private val started = System.currentTimeMillis()

    override fun steps() = listOf(
        step("new-data-while-planning", "a hike plan from a link at home in Meran, the app opened again next morning: newer routing data arrives, the plan is recalculated; said only when the route changed") { newDataWhilePlanning() },
        step("offline-off-route", "„Los geht's“ in airplane mode, walking the route; off the route it warns (voice or vibration), asks „Neue Route?“ and changes nothing by itself; a viewpoint added as a stop, the recording goes on", startsItself = true) { offlineOffRoute() },
        step("resume", "after the app was killed and the phone restarted: navigation and recording go on in the same tour, no point lost") { resume() },
        step("gps-gone-bus-battery", "GPS gone („No GPS“) and back, recording goes on; a stretch by bus; the battery unplugged runs down (≥ 30 min of tour, ≥ 3 %, the app's rule): the app asks („The battery may not last to the goal“) instead of deciding alone") { gpsGoneBusBattery() },
        step("end-save", "newer map data during the tour changes nothing; at the goal End tour offers the bus ride as a summary, the tour is saved, no rating or photo box") { endSave() },
        step("evening", "My tours shows distance, time and climb; the plan shared as a link decodes to the same points; the track exported as GPX and imported again is the same track") { evening() },
        step("bin-restore", "the tour deleted by mistake is in the recycle bin; restored, it is back with all its points") { binRestore() },
        step("update-cleanup", "after installing the new build over an older one all tours, plans and maps are there; „Delete unused maps“ shows which and why first, the maps of every tour stay") { updateCleanup() },
        step("restore-new-phone", "a new phone (app data cleared): the backup in Documents/OnPath is offered and restored, the tours are back", startsItself = true) { restoreNewPhone() },
    )

    // ------------------------------------------------------------------------------------------------ the steps

    /** At home: the app started fresh, a hike planned by holds home → goal (routing data [aged]: a month old). */
    /** The app opened at home with the real routing data ([aged]: a month old, so planning finds newer data). */
    private fun launchAtHome(aged: Boolean) {
        val home = cfgPoint("flow3.home")
        walker.at(home)
        launch(extraData = { dir ->
            val rd5 = File(dir, "segments/E10_N45.rd5")
            check(rd5.length() > 1_000_000) { "no real routing data on the device (/data/local/tmp/E10_N45.rd5 – tools/dev/emu_app.sh pushes it)" }
            // the routing data on the phone is old (the weekly brouter.de data of a month ago): planning finds newer data
            if (aged) ageRoutingData(rd5)
            // the map from the TEST map server, not the test's empty package: its cells carry the street names the voice
            // says (captain 2026-12-11); the routing data stays
            listOf("base.pmtiles", "terrain.pmtiles", "routes.geojson", "trails.geojson").forEach { File(dir, it).delete() }
        }, beforeLaunch = {
            Prefs(ctx).activity = Activity.HIKE
            Prefs(ctx).routingDataCheckedAt = 0L
            walker.start()
        })
        waitUntil("GPS fix in the app", 30_000) { read { it.tracker.location.value != null } }
        if (com.onpath.app.BuildConfig.MAP_SERVER_KEY.isEmpty()) throw AssertionError("needs a build with the TEST map key (onpath.mapKey.test): the map for home comes from the TEST map server")
        val own = com.onpath.app.cells.CellId.at(home) ?: throw AssertionError("no map area at home ${cfg("flow3.home")}")
        val steps = com.onpath.app.e2e.NewcomerSteps(Hands(), home)
        waitProgressing("the map for home from the TEST map server", { mapLoadProgress() }, hardMs = 6 * 60_000L, expectedMs = 25_000L, onTimeout = { "own ${steps.ownState(own)} – ${state()}" }) {
            steps.ownState(own) is com.onpath.app.cells.CellState.Ready
        }
        waitNoLoadModal()
    }

    /** A person plans by hand: hold home → „Set as start“, hold the goal. */
    private fun planAtHome(aged: Boolean) {
        val home = cfgPoint("flow3.home")
        val goal = cfgPoint("flow3.goal")
        launchAtHome(aged)
        showOnMap(home, goal)
        holdAt(home, takeAddMenu = false)
        clickText(Txt.s(Res.string.plan_start_here))
        waitUntil("hold → the start", 10_000) { waypointCount() == 1 }
        holdAt(goal)
        waitUntil("hold → the goal", 10_000) { waypointCount() == 2 }
        waitRouted()
    }

    /**
     * A routed plan, not a hand-made one (captain 2026-12-11): the plan comes as a link (from the browser planner, a message).
     * The app checks its routing data only after a route without an edit (RouteRun freshen) – opening a link counts as an
     * edit, so the check comes when the app is opened again and routes the restored plan.
     * The data is a month old: the app loads the newer tile from our server and calculates the plan again. Said only when
     * the way changed (the plan sheet's grey line); the same way again → nothing said (captain 2026-12-11: right).
     */
    private fun newDataWhilePlanning() {
        val home = cfgPoint("flow3.home")
        val goal = cfgPoint("flow3.goal")
        launchAtHome(aged = true)
        val link = com.onpath.app.routing.PlanLinks.link(com.onpath.app.routing.SharedPlan(listOf(home, goal), Activity.HIKE, 2))
        scenario.onActivity { a -> // what the browser / the camera does with the link
            a.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(link))
                .setPackage(a.packageName).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
        }
        waitUntil("the plan from the link", 20_000, { state() }) { waypointCount() == 2 }
        waitRouted()
        val before = read { it.route?.points }
        // opening a link is an edit of the plan (PlanEditState.change → PlanEdited): no check after its first route – so
        // the next morning: the app opened again, the plan restored and routed without an edit, and then it checks
        Log.i(TAG, "flow3 newer data: checked right after the link's route: ${Prefs(ctx).routingDataCheckedAt != 0L}")
        scenario.close()
        attach()
        val newer = "Newer routing data installed"
        waitUntil("newer routing data loaded („$newer“)", cfgSeconds("flow3.newer_data_s") * 1000, { (routingDataFacts() + " – " + traceTail()).also { Log.i(TAG, "flow3 newer data not loaded: $it") } }) { traced(newer) }
        val installed = (Problems.snapshot().filter { it.message.startsWith(newer) }.map { it.last } +
            Problems.events().filter { it.message.startsWith(newer) }.map { it.time }).max()
        waitUntil("the plan calculated again after the newer data", 15_000, { traceTail() }) {
            Problems.events().any { it.time >= installed && it.area == "routing" && it.message.startsWith("Route #") && it.message.contains(" ready") }
        }
        waitRouted()
        val after = read { it.route?.points } ?: throw AssertionError("no route after the newer data – ${state()}")
        val changed = before == null || com.onpath.app.data.RoutingDataCheck.differs(before, after)
        val way = "${Format.distance(Geo.cumulative(after).last())}, the way ${if (changed) "changed" else "the same as before"}"
        Log.i(TAG, "flow3 newer data: calculated again ($way)")
        val said = Txt.s(Res.string.msg_route_updated_newer_data)
        val shown = { t: Long -> findFresh(By.text(said), t) != null || findFresh(By.desc(Pattern.compile(".*" + Pattern.quote(said) + ".*", Pattern.DOTALL)), 1_000) != null }
        if (changed && !shown(15_000))
            throw AssertionError("calculated again with newer data ($way), but „$said“ was not shown")
        if (!changed && shown(5_000))
            throw AssertionError("calculated again with newer data ($way), yet „$said“ was shown")
        shot("1-newer-data")
    }

    private fun offlineOffRoute() {
        if (!launched) planAtHome(aged = false) // looked at on its own (`--only flow3:offline-off-route`): the plan of step 1 first
        sh("cmd connectivity airplane-mode enable")
        waitUntil("airplane mode on", 10_000) { sh("settings get global airplane_mode_on").trim() == "1" }
        // the sheet's button (TalkBack reads it with more words: its text or description starts with „Los geht's“)
        val goWord = Pattern.quote(Txt.s(Res.string.plan_bar_go)) + ".*"
        val go = findFresh(By.text(Pattern.compile(goWord)), 3_000) ?: findFresh(By.desc(Pattern.compile(goWord)), 10_000)
            ?: throw AssertionError("„${Txt.s(Res.string.plan_bar_go)}“ not shown – ${state()}")
        go.click()
        com.onpath.app.e2e.NewcomerSteps(Hands(), cfgPoint("flow3.home")).startTourAsAPerson() // the guide / the start box as a person answers them
        waitUntil("the route followed after „Los geht's“", 30_000, { shot("go-not-navigating"); state() }) { nav() != null }
        val tourId = RecordingService.state.value!!.tourId
        memo { it["tourId"] = tourId.toString() }
        val line = nav()!!.line
        val cum = Geo.cumulative(line)
        val along = line.filterIndexed { i, _ -> cum[i] <= cfg("flow3.walk_before_off_m").toDouble() }
        walker.walk(along, WALK_STEP_M)
        waitUntil("on the route", 60_000) { nav()?.shownAlongM != null }
        waitUntil("walked the first stretch", walker.limitMs(), { "walker at ${walker.pos} – ${state()}" }) { walker.done() }
        // off the route: straight north, away from the line
        val turn = walker.pos
        val original = nav()!!.line
        walker.walk(listOf(turn, GeoPoint(turn.lat + cfg("flow3.off_m").toDouble() / 111_000.0, turn.lon)), WALK_STEP_M)
        val offRoute = Txt.s(Res.string.nav_off_route)
        waitUntil("off the route confirmed", 90_000, { state() }) { com.onpath.app.navigation.OffRouteSteps.card(nav()?.prompt) }
        val card = findFresh(By.desc(Pattern.compile("^" + Pattern.quote(offRoute) + "(\\. .*)?$", Pattern.DOTALL)), 10_000)
            ?: throw AssertionError("the „$offRoute“ card not shown")
        Log.i(TAG, "flow3 off-route card: ${card.contentDescription}")
        val buzz = com.onpath.app.recording.GuidanceGate.OFF_ROUTE_VIBRATED
        val toldFirst = com.onpath.app.navigation.VoiceText.of(com.onpath.app.navigation.Phrase.OffRoute()).substringBefore('.')
        waitUntil("off the route told: said („$toldFirst …“) or vibrated („$buzz“)", 15_000, { traceTail() }) {
            Problems.events().any { it.time >= started && ((it.area == "voice" && it.message.startsWith("To say: $toldFirst")) ||
                (it.area == "navigation" && it.message.startsWith(buzz))) }
        }
        waitUntil("„Neue Route?“ asked", 15_000, { state() }) { nav()?.prompt is NavPrompt.Question }
        findFresh(By.text(NavText.TAKE), 10_000) ?: throw AssertionError("„${NavText.TAKE}“ not in the question box")
        shot("2-off-route-question")
        if (nav()!!.line != original) throw AssertionError("the followed route changed before the question was answered")
        clickText(NavText.KEEP)
        waitUntil("the original route kept", 15_000, { "prompt ${nav()?.prompt} – ${state()}" }) { nav()?.prompt == NavPrompt.Kept || nav()?.prompt == null }
        if (nav()!!.line != original) throw AssertionError("„${NavText.KEEP}“: the followed route changed")
        // back onto the route and on along it
        val back = line.filterIndexed { i, _ -> cum[i] > cfg("flow3.walk_before_off_m").toDouble() && cum[i] <= cfg("flow3.walk_before_off_m").toDouble() + 200 }
        walker.walk(listOf(walker.pos, turn) + back, WALK_STEP_M)
        waitUntil("back on the route", walker.limitMs(), { "walker at ${walker.pos} – ${state()}" }) { walker.done() }
        // a viewpoint beside the route ahead becomes a stop: Plan → hold it → „Set as stop“
        val before = waypointCount()
        val said = cuesSoFar()
        // street names are on by default (Chriss 2026-12-10, 2863d3422) and the map has them: a turn names its street
        val unnamed = listOf(Res.string.voice_way_path, Res.string.voice_way_track, Res.string.voice_way_road, Res.string.voice_way_cycleway, Res.string.voice_way_way).map { Txt.s(it) }
        // each named form as the text before and after the name („onto “ + name, „onto the “ + name + „ path“)
        val named = listOf(Res.string.voice_name_f, Res.string.voice_name_m, Res.string.voice_way_path_named, Res.string.voice_way_track_named, Res.string.voice_way_cycleway_named)
            .map { r -> Txt.s(r, "\u0000").split("\u0000").let { it[0] to it.getOrElse(1) { "" } } }
        fun namesAStreet(cue: String) = named.any { (pre, post) ->
            var at = cue.indexOf(pre)
            var found = false
            while (at >= 0 && !found) {
                val rest = cue.substring(at + pre.length)
                found = unnamed.none { u -> cue.substring(at).startsWith(u) } && rest.isNotBlank() && (post.isEmpty() || rest.indexOf(post) > 0)
                at = cue.indexOf(pre, at + 1)
            }
            found
        }
        val withName = said.firstOrNull { namesAStreet(it) }
        if (withName == null) {
            shot("street-names-missing")
            // the media volume at 0: the app vibrates every turn by its rule (VoiceReady MUTED) – a phone setup, not the voice
            if (com.onpath.app.recording.Speaker.muted(InstrumentationRegistry.getInstrumentation().targetContext))
                throw AssertionError("the phone's media volume is 0: the app vibrates the turns instead of speaking (its rule) – the suite sets the volume (full-suite.sh)")
            throw AssertionError("street names on (default) and the map from the TEST server, but no turn said a street name: ${said.take(10)}")
        }
        Log.i(TAG, "flow3 a street name said: $withName")
        requireUnlocked("Planen during a tour")
        holdButton(Txt.s(Res.string.nav_change_plan)) // the tour's bar is locked: a hold (owner 2026-11-08)
        waitUntil("Plan during the tour", 10_000) { mode() == AppMode.PLAN }
        // the viewpoint: beside the route ahead (suite-config: how far along, how far beside)
        val view = line[cum.indexOfFirst { it >= cfg("flow3.viewpoint_along_m").toDouble() }.let { if (it < 0) line.lastIndex else it }]
            .let { GeoPoint(it.lat + cfg("flow3.viewpoint_beside_m").toDouble() / 111_000.0, it.lon) }
        showOnMap(view, view)
        holdAt(view, takeAddMenu = false)
        findFresh(By.text(Txt.s(Res.string.plan_add_as_stop)), 5_000)?.click()
        waitUntil("the viewpoint is a stop", 15_000, { state() }) { waypointCount() == before + 1 }
        waitUntil("the tour follows the new route", 30_000, { "followed line ${nav()?.line?.size} points – ${state()}" }) { nav()?.line != null && nav()!!.line != original }
        shot("3-stop-added")
        val carry = findFresh(By.desc(Txt.s(Res.string.plan_back_nav_desc)), 5_000) ?: findFresh(By.text(Txt.s(Res.string.plan_back_nav)), 5_000)
            ?: throw AssertionError("„${Txt.s(Res.string.plan_back_nav)}“ not shown in Plan during the tour – ${seenTexts()}")
        carry.click()
        waitUntil("back in Navigate", 10_000) { mode() == AppMode.NAVIGATE }
        if (RecordingService.state.value?.tourId != tourId) throw AssertionError("the recording did not go on in the same tour")
        // a little further, then the state for the next group (the app is killed after it)
        walker.walk(nav()!!.line.let { l -> val c = Geo.cumulative(l); val a = alongOf(l); l.filterIndexed { i, _ -> c[i] in a..a + 100 } }, WALK_STEP_M)
        waitUntil("walked on", walker.limitMs(), { "walker at ${walker.pos} – ${state()}" }) { walker.done() }
        cuesSoFar()
        remember()
    }

    private fun resume() {
        val m = memo()
        val tourId = m.getProperty("tourId")?.toLong() ?: error("no tour of the earlier steps (run flow3 from its start)")
        val points = m.getProperty("points")?.toInt() ?: 0
        walker.at(GeoPoint(m.getProperty("lat").toDouble(), m.getProperty("lon").toDouble())); walker.start()
        // the „Interrupted tour“ question after the kill: a person continues
        findFresh(By.text(Txt.s(Res.string.routes_unfinished_title)), 10_000)?.let {
            shot("4-interrupted-question")
            clickText(Txt.s(Res.string.routes_unfinished_continue))
        }
        waitUntil("recording again", 25_000, { shot("resume-not-recording"); state() }) { RecordingService.state.value != null }
        if (RecordingService.state.value!!.tourId != tourId) throw AssertionError("a new tour ${RecordingService.state.value!!.tourId} instead of tour $tourId")
        waitUntil("Navigate with the route followed", 25_000, { state() }) { mode() == AppMode.NAVIGATE && nav() != null }
        val now = pointsOf(tourId)
        if (now < points) throw AssertionError("points lost: $points before the kill, $now after")
        walker.walk(nav()!!.line.let { l -> val c = Geo.cumulative(l); val a = alongOf(l); l.filterIndexed { i, _ -> c[i] in a..a + 60 } }, WALK_STEP_M)
        waitUntil("new points after the restart", 25_000, { "points ${pointsOf(tourId)}, $now before – ${state()}" }) { pointsOf(tourId) > now }
        shot("5-resumed")
        remember()
    }

    private fun gpsGoneBusBattery() {
        val tourId = runningTour()
        if (!walker.running) { val m = memo(); walker.at(GeoPoint(m.getProperty("lat").toDouble(), m.getProperty("lon").toDouble())); walker.start() }
        // only the GPS gap (SUITE_GPS=gone, Chriss 2026-12-27: „Nur GPS-Verlust“): no bus, no battery
        if (runnerArg("cfg_flow3.gps_only") == "yes") { gpsGone(tourId); remember(); return }
        // the battery runs down from here on, unplugged, as on a real day: the app's rule needs ≥ 30 min of tour and ≥ 3 %
        val drain = BatteryDrain(cfg("flow3.battery_start_pct").toInt(), cfgSeconds("flow3.battery_step_s") * 1000, cfg("flow3.battery_steps").toInt())
        try { gpsGoneBus(tourId); batteryLow(drain) } finally { drain.stop(); sh("dumpsys battery reset") }
    }

    private fun runnerArg(key: String): String? = InstrumentationRegistry.getArguments().getString(key)

    /**
     * GPS gone while walking on, longer than the app bridges (PointFilter.BRIDGE_MAX_MS), then back: the same tour goes on,
     * the stored track keeps every point from before, goes on after it in a new piece – no line across the gap (R-07).
     */
    private fun gpsGone(tourId: Long) {
        val since = android.os.SystemClock.elapsedRealtime()
        walker.silent = true
        val before = db.loadSegments(tourId).flatten()
        val lastBefore = before.last()
        // walking on without a fix: the first one after the gap is far from the last one before it
        walker.walk(ahead(GAP_WALK_M), WALK_STEP_M)
        val noGps = Txt.s(Res.string.nav_no_gps)
        // the phone lies on the desk (the Pixel): the app's rule (NoGpsShow, owner) – lying still, a lost GPS says nothing
        if (runnerArg("cfg_flow3.phone_still") == "yes") {
            waitUntil("GPS lost, the phone lying still", cfgSeconds("flow3.gps_gone_s") * 1000, { "gpsStill ${RecordingService.state.value?.gpsStill} – ${state()}" }) {
                RecordingService.state.value?.let { it.gpsLost && it.gpsStill } == true
            }
            pause(com.onpath.app.navigation.VoiceGuide.GPS_LOST_MS + 5_000, "past the short gap the warning would come on a moving phone")
            if (findFresh(By.text(noGps), 300) != null) { shot("no-gps-while-still"); throw AssertionError("„$noGps“ shown although the phone lies still") }
            if (RecordingService.state.value?.gpsLost != true) throw AssertionError("GPS not lost any more although no fix came – ${state()}")
            Log.i(TAG, "flow3 GPS gone on a phone lying still: no warning, as the app's rule says")
            shot("6-no-gps-still")
        } else {
            noGpsWarned(noGps)
            shot("6-no-gps")
        }
        val gapMs = com.onpath.app.recording.PointFilter.BRIDGE_MAX_MS + 30_000
        waitUntil("the gap longer than the app bridges", gapMs + 30_000) { walker.done() && android.os.SystemClock.elapsedRealtime() - since > gapMs }
        if (db.loadSegments(tourId).sumOf { it.size } != before.size) throw AssertionError("points stored although no fix came")
        walker.silent = false
        waitUntil("GPS back", 60_000) { RecordingService.state.value?.gpsLost == false }
        if (RecordingService.state.value?.tourId != tourId) throw AssertionError("GPS back: the recording is not the same tour")
        walker.walk(ahead(GAP_WALK_M / 2), WALK_STEP_M)
        waitUntil("walked on after the gap", walker.limitMs(), { "walker at ${walker.pos} – ${state()}" }) { walker.done() }
        memo { it["gapLastMs"] = lastBefore.timeMs.toString(); it["gapPoints"] = before.size.toString(); it["gapSum"] = before.hashCode().toString() }
        trackAcrossTheGap(tourId, "while recording")
    }

    /** The route's next [m] metres from where the walker stands. */
    private fun ahead(m: Double): List<GeoPoint> = nav()!!.line.let { l ->
        val c = Geo.cumulative(l); val a = c[l.indices.minByOrNull { Geo.distance(l[it], walker.pos) } ?: 0]
        l.filterIndexed { i, _ -> c[i] > a && c[i] <= a + m }
    }

    /** The stored track ([at]) around the lost GPS of [gpsGone]: all points before it as they were, points after it, two pieces. */
    private fun trackAcrossTheGap(tourId: Long, at: String) {
        val m = memo(); val lastMs = m.getProperty("gapLastMs")?.toLong() ?: return
        val pieces = db.loadSegments(tourId); val all = pieces.flatten()
        val n = m.getProperty("gapPoints").toInt()
        if (all.size < n || all.take(n).hashCode().toString() != m.getProperty("gapSum")) throw AssertionError("$at: the track before the lost GPS changed ($n points then, ${all.size} in all now)")
        val after = all.drop(n)
        if (after.size < 5) throw AssertionError("$at: only ${after.size} points after the GPS came back")
        val jump = Geo.distance(all[n - 1].lat, all[n - 1].lon, after[0].lat, after[0].lon)
        val whole = pieces.firstOrNull { p -> p.any { (it.timeMs ?: 0) <= lastMs } && p.any { (it.timeMs ?: 0) > lastMs } }
        Log.i(TAG, "flow3 track across the lost GPS, $at: ${pieces.map { it.size }} points per piece, $n before, ${after.size} after, gap ${(after[0].timeMs!! - lastMs) / 1000} s and ${jump.toInt()} m, joined ${whole != null}")
        if (whole != null) throw AssertionError("$at: one piece runs across the lost GPS – a straight line of ${jump.toInt()} m")
        if (jump < GAP_WALK_M / 3) throw AssertionError("$at: the gap is only ${jump.toInt()} m wide – the check says nothing")
        for (p in pieces) for ((a, b) in p.zipWithNext()) Geo.distance(a.lat, a.lon, b.lat, b.lon).let {
            if (it > GAP_WALK_M / 3) throw AssertionError("$at: a straight line of ${it.toInt()} m inside a piece")
        }
    }

    private fun noGpsWarned(noGps: String) =
        waitUntil("„$noGps“ while no fix comes", cfgSeconds("flow3.gps_gone_s") * 1000, { shot("no-gps-not-shown"); state() }) {
            RecordingService.state.value?.gpsLost == true && (findFresh(By.text(noGps), 300) != null || findFresh(By.desc(Pattern.compile(".*" + Pattern.quote(noGps) + ".*")), 300) != null)
        }

    private fun gpsGoneBus(tourId: Long) {
        // GPS gone: no fix for a while
        walker.silent = true
        noGpsWarned(Txt.s(Res.string.nav_no_gps))
        shot("6-no-gps")
        screenStaysOn("„No GPS“")
        walker.silent = false
        waitUntil("GPS back", 60_000) { RecordingService.state.value?.gpsLost == false }
        if (RecordingService.state.value?.tourId != tourId) throw AssertionError("GPS back: the recording is not the same tour")
        // by bus: along the route at bus speed
        val busM = cfg("flow3.bus_m").toDouble()
        walker.walk(nav()!!.line.let { l -> val c = Geo.cumulative(l); val a = alongOf(l); l.filterIndexed { i, _ -> c[i] in a..a + busM } }, BUS_STEP_M)
        waitUntil("the bus ride", walker.limitMs(), { "walker at ${walker.pos} – ${state()}" }) { walker.done() }
        shot("7-after-the-bus")
        remember()
    }

    /**
     * The battery low (captain 2026-12-11: the app's rule stays – 30 min of tour, 3 % drop): the drain started with the GPS
     * gap; before its last step the rule is not met yet and nothing is asked; after it the app asks instead of deciding alone.
     */
    private fun batteryLow(drain: BatteryDrain) {
        val ask = Txt.s(Res.string.nav_battery_title)
        val minMs = com.onpath.app.domain.tour.BatteryEstimate.MIN_MS
        check(drain.stepMs * drain.steps > minMs && drain.steps >= com.onpath.app.domain.tour.BatteryEstimate.MIN_DROP) { "suite-config: the battery drain is shorter than the app's rule" }
        while (drain.done < drain.steps - 1) {
            if (findFresh(By.text(ask), 2_000) != null) {
                shot("8-battery-early")
                throw AssertionError("„$ask“ asked after ${drain.minutes()} min and ${drain.done} % down – before the app's rule (${minMs / 60_000} min, ${com.onpath.app.domain.tour.BatteryEstimate.MIN_DROP} %)")
            }
            pause(10_000, "the battery drains in real time: the app measures the tour on its elapsed clock")
        }
        waitUntil("the battery's last step", drain.stepMs + 30_000) { drain.done >= drain.steps }
        val now = com.onpath.app.recording.BatteryWatch.now.value
        Log.i(TAG, "flow3 battery: ${drain.minutes()} min, ${drain.start} → ${drain.level} %, watch $now, ${Format.distance(toGoM())} to go")
        if (findFresh(By.text(ask), cfgSeconds("flow3.battery_ask_s") * 1000) == null) {
            shot("8-battery-low")
            throw AssertionError("battery ${drain.start} → ${drain.level} % in ${drain.minutes()} min, unplugged, ${Format.distance(toGoM())} to go: „$ask“ not asked " +
                "(the app's estimate: level ${now.level}, ${now.usePerHour?.let { "%.1f %%/h".format(it) } ?: "no rate"}; battery saving switched on by itself: ${com.onpath.app.recording.BatteryWatch.saveMark.value != null})")
        }
        shot("8-battery-question")
        screenStaysOn("the battery question")
    }

    /**
     * Navigating, unplugged, the phone in the hand: the display stays on (keep screen on while navigating, not in a pocket).
     * The display's own state, not only „interactive“: the pocket guard's proximity lock turns the display off while the
     * phone stays interactive.
     */
    private fun screenStaysOn(at: String) {
        val display = sh("dumpsys display").lineSequence().map { it.trim() }.firstOrNull { it.startsWith("mScreenState=") }?.substringAfter('=') ?: "?"
        val power = sh("dumpsys power").lineSequence().map { it.trim() }
            .filter { it.startsWith("mWakefulness=") || it.startsWith("mStayOn=") || it.startsWith("mProximityPositive=") || it.contains("PROXIMITY_SCREEN_OFF") || it.startsWith("Screen off timeout") }
            .joinToString("; ")
        val sensor = Problems.events().filter { it.time >= started && it.area == "sensor" }.take(4).map { it.message }
        Log.i(TAG, "flow3 screen at $at: display $display, interactive ${device.isScreenOn}; $power; pocket traces $sensor")
        if (device.isScreenOn && display == "ON") return
        throw AssertionError("$at: the display is $display (interactive ${device.isScreenOn}) while navigating unplugged – $power; pocket traces $sensor, keep-on setting ${Prefs(ctx).settings.keepScreenOn}")
    }

    /** The battery unplugged at [start] %, then one 1 % step every [stepMs], [steps] times (a thread; [stop] ends it). */
    private inner class BatteryDrain(val start: Int, val stepMs: Long, val steps: Int) {
        @Volatile var done = 0
        @Volatile private var on = true
        private val t0 = android.os.SystemClock.elapsedRealtime()
        val level get() = start - done
        fun minutes() = "%.1f".format((android.os.SystemClock.elapsedRealtime() - t0) / 60_000.0)
        fun stop() { on = false }
        init {
            sh("dumpsys battery set level $start") // still on the charger: the app's count starts at the unplugging
            sh("dumpsys battery unplug")
            kotlin.concurrent.thread(isDaemon = true, name = "flow3-battery") {
                while (on && done < steps) {
                    pause(stepMs / 10, "the battery drain's clock: ten looks per step")
                    if (android.os.SystemClock.elapsedRealtime() - t0 >= stepMs * (done + 1)) { done++; sh("dumpsys battery set level ${start - done}") }
                }
            }
        }
    }

    private fun endSave() {
        val tourId = runningTour()
        if (!walker.running) { val m = memo(); walker.at(GeoPoint(m.getProperty("lat").toDouble(), m.getProperty("lon").toDouble())); walker.start() }
        sh("cmd connectivity airplane-mode disable")
        // newer map data during the tour: the routing data is „old“ again and the check is due – nothing may change
        ageRoutingData(File(dataDir, "segments/E10_N45.rd5"))
        Prefs(ctx).routingDataCheckedAt = 0L
        val line = nav()!!.line
        val mark = System.currentTimeMillis()
        val l = line; val c = Geo.cumulative(l); val a = alongOf(l)
        walker.walk(l.filterIndexed { i, _ -> c[i] >= a }, WALK_STEP_M)
        waitUntil("„${Txt.s(Res.string.nav_arrived_title)}“", maxOf(900_000L, walker.limitMs()), { state() }) { read { it.tour.arrivalAsk } }
        if (traced("Newer routing data installed", since = mark))
            throw AssertionError("newer routing data was installed during the tour")
        if (findFresh(By.text(Txt.s(Res.string.msg_route_updated_newer_data)), 500) != null) throw AssertionError("„plan recalculated with newer data“ during the tour")
        shot("9-arrived")
        pause(com.onpath.app.domain.tour.EndSheetGuard.GUARD_MS, "the box ignores a press in its first half second")
        clickText(Txt.s(Res.string.nav_end_tour))
        // the bus ride offered as a summary (C12) – only after the GPS/bus step, which runs on request (SUITE_GPS=1, Chriss 2026-12-11)
        if (runnerArg("cfg_flow3.bus_ridden") == "no") {
            waitUntil("the tour saved", 30_000) { RecordingService.state.value == null && db.getTour(tourId)?.state == "done" }
            findFresh(By.text(Txt.s(Res.string.routes_track_saved)), 10_000) ?: throw AssertionError("„${Txt.s(Res.string.routes_track_saved)}“ not shown – ${seenTexts()}")
            shot("11-saved")
            if (runnerArg("cfg_flow3.gps_only") == "yes") trackAcrossTheGap(tourId, "saved")
            walker.stopAll()
            pause(3_000, "the end of the tour settles in the database")
            memo { it["savedTour"] = tourId.toString(); it["savedUuid"] = db.getTour(tourId)!!.uuid }
            return
        }
        val rideOption = listOf(Res.string.nav_ride_q_without, Res.string.nav_ride_not_counted).map { Txt.s(it) }
            .firstNotNullOfOrNull { findFresh(By.text(it), if (it == Txt.s(Res.string.nav_ride_q_without)) 15_000 else 2_000) }
        if (rideOption == null) {
            shot("10-end-no-ride")
            throw AssertionError("End tour after ${cfg("flow3.bus_m")} m by bus: no ride summary offered – ${seenTexts()}")
        }
        shot("10-ride-summary")
        rideOption.click()
        waitUntil("the tour saved", 15_000, { "recording ${RecordingService.state.value?.tourId}, tour state ${db.getTour(tourId)?.state} – ${seenTexts()}" }) { RecordingService.state.value == null && db.getTour(tourId)?.state == "done" }
        findFresh(By.text(Txt.s(Res.string.routes_track_saved)), 10_000) ?: throw AssertionError("„${Txt.s(Res.string.routes_track_saved)}“ not shown – ${seenTexts()}")
        shot("11-saved")
        val extra = seenTexts().filter { Regex("(?i)rat|bewert|stern|star|foto|photo").containsMatchIn(it) }
        if (extra.isNotEmpty()) throw AssertionError("a rating / photo box after saving: $extra")
        walker.stopAll()
        // the end of the tour settles in the database: no recorded tour stays „active“ (was a fixed 3 s pause)
        val stillActive = { db.listTours().filter { it.kind == TourKind.RECORDED && it.state == "active" } }
        waitUntil("no recorded tour still „active“ after the save", 15_000, { "tour $tourId saved, but tour(s) ${stillActive().map { t -> t.id }} still recording („active“) – recorded tours: ${tourFacts()}" }) {
            stillActive().isEmpty()
        }
        memo { it["savedTour"] = tourId.toString(); it["savedUuid"] = db.getTour(tourId)!!.uuid }
    }

    private fun evening() {
        val tourId = memo().getProperty("savedTour")?.toLong() ?: error("no saved tour of the earlier steps")
        val tour = db.getTour(tourId) ?: error("tour $tourId not in the database")
        if (findFresh(By.text(Txt.s(Res.string.routes_unfinished_title)), 3_000) != null) {
            shot("12-interrupted-after-save")
            throw AssertionError("the app opened again after the saved tour asks „${Txt.s(Res.string.routes_unfinished_title)}“ – recorded tours: ${tourFacts()}")
        }
        // the box „Tour saved“ still open: „In My tours ›“, else ☰ → My tours
        val inTours = findFresh(By.text(Txt.s(Res.string.routes_saved_open)), 3_000)
        if (inTours != null) { inTours.click(); waitUntil("My tours open", 10_000) { read { it.routes.open } }; tab(Res.string.routes_tab_done) }
        else openMyTours(Res.string.routes_tab_done)
        // the row: distance, climb, time
        findFresh(By.text(tour.name), 10_000) ?: throw AssertionError("„${tour.name}“ not in My tours → Done – ${seenTexts()}")
        // the row's line (one node or several): every word of it, the spaces aside
        fun bare(t: String) = t.filterNot { it.isWhitespace() || it == '\u00A0' || it == '\u202F' }
        val shown = bare(seenTexts().joinToString("") + device.findObjects(By.desc(Pattern.compile(".+"))).joinToString("") { runCatching { it.contentDescription }.getOrNull() ?: "" })
        val want = listOf(Format.distance(tour.distanceM), "↑${Format.meters(tour.ascentM)}", Format.duration(tour.durationS))
        val missing = want.filter { bare(it) !in shown }
        if (missing.isNotEmpty()) { shot("12-row"); throw AssertionError("My tours row of „${tour.name}“ without $missing – ${seenTexts()}") }
        shot("12-my-tours")
        // GPX out
        val sent = catching(Intent.ACTION_CHOOSER) { rowMenu(tour.name, Res.string.common_export_gpx) }
        val stream = sent.inner()?.let { @Suppress("DEPRECATION") it.getParcelableExtra<Uri>(Intent.EXTRA_STREAM) }
            ?: throw AssertionError("Export GPX: no file shared ($sent)")
        val gpx = ctx.contentResolver.openInputStream(stream)!!.use { com.onpath.app.gpx.GpxParser.parse(it) }
        val exported = gpx.lines.flatMap { it.segments.flatten() }
        val recorded = db.loadSegments(tourId).flatten()
        if (exported.size != recorded.size) throw AssertionError("GPX export: ${exported.size} track points, the tour has ${recorded.size}")
        // GPX in: Planned → Import GPX, the file picked
        tab(Res.string.routes_tab_planned)
        val before = db.listTours().map { it.id }.toSet()
        answering(Intent.ACTION_OPEN_DOCUMENT, Intent.ACTION_GET_CONTENT, result = Intent().setData(stream)) {
            (findFresh(By.desc(Txt.s(Res.string.routes_import_gpx)), 5_000) ?: throw AssertionError("„${Txt.s(Res.string.routes_import_gpx)}“ not shown")).click()
        }
        var imported: com.onpath.app.data.Tour? = null
        waitUntil("the GPX imported", 50_000, { seenTexts().toString() }) {
            imported = db.listTours().firstOrNull { it.id !in before && it.kind == TourKind.IMPORTED }; imported != null
        }
        val back = db.loadSegments(imported!!.id).flatten()
        val sameEnds = back.isNotEmpty() && Geo.distance(GeoPoint(back.first().lat, back.first().lon), GeoPoint(recorded.first().lat, recorded.first().lon)) < 1.0 &&
            Geo.distance(GeoPoint(back.last().lat, back.last().lon), GeoPoint(recorded.last().lat, recorded.last().lon)) < 1.0
        if (back.size != recorded.size || !sameEnds) throw AssertionError("GPX imported again: ${back.size} points (tour ${recorded.size}), same start and end: $sameEnds")
        shot("13-imported")
        // the import shows the track on the map: back to My tours → Planned
        if (!read { it.routes.open }) {
            device.pressBack(); pause(800, "the shown track closes")
            if (!read { it.routes.open }) openMyTours(Res.string.routes_tab_planned) else tab(Res.string.routes_tab_planned)
        }
        // the plan of the day as a link: Planned → its ⋮ → Share plan
        val plan = db.getTourPlan(tourId)
        val planned = db.listTours().filter { it.kind == TourKind.PLANNED && !it.draft }
        val target = planned.maxByOrNull { it.createdMs } ?: throw AssertionError("no planned tour in My tours (Los geht's saves the plan) – ${planned.map { it.name }}")
        val planPoints = target.waypoints.map { GeoPoint(it.lat, it.lon) }
        val link = catching(Intent.ACTION_CHOOSER) { rowMenu(target.name, Res.string.plan_share_plan) }.inner()?.getStringExtra(Intent.EXTRA_TEXT)
            ?: throw AssertionError("Share plan: no text shared")
        val decoded = com.onpath.app.routing.PlanCode.parse(link.split(Regex("\\s+")).first { "#" in it })
            ?: throw AssertionError("the shared link does not decode: $link")
        val same = decoded.points.size == planPoints.size && decoded.points.indices.all { Geo.distance(decoded.points[it], planPoints[it]) < 5.0 }
        if (!same) throw AssertionError("the link ${link.take(80)} decodes to ${decoded.points.size} points, the plan „${target.name}“ has ${planPoints.size} (tour plan copy ${plan?.let { "present" } ?: "none"})")
        Log.i(TAG, "flow3 evening: link ${link.take(120)}")
        shot("14-shared")
    }

    private fun binRestore() {
        val tourId = memo().getProperty("savedTour")?.toLong() ?: error("no saved tour of the earlier steps")
        val tour = db.getTour(tourId) ?: error("tour $tourId not in the database")
        val points = pointsOf(tourId)
        if (!read { it.routes.open }) openMyTours(Res.string.routes_tab_done) else tab(Res.string.routes_tab_done)
        rowMenu(tour.name, Res.string.common_delete)
        // the question before deleting, if any. The closing menu's own „Delete“ is still found for a moment and gone at the
        // click (Pixel 7, run 20261227-170756: the tour was deleted, the step red); the wait below proves the deletion.
        try {
            findFresh(By.text(Txt.s(Res.string.common_delete)), 3_000)?.click()
        } catch (e: androidx.test.uiautomator.StaleObjectException) {
            Log.i(TAG, "flow3 bin-restore: the menu closed before the click")
        }
        waitUntil("the tour deleted (in the recycle bin)", 10_000) { db.listDeleted().any { it.id == tourId } }
        (findFresh(By.desc(Txt.s(Res.string.common_more)), 5_000) ?: throw AssertionError("⋮ of My tours not shown")).click()
        clickText(Txt.s(Res.string.common_recycle_bin))
        findFresh(By.text(tour.name), 10_000) ?: throw AssertionError("„${tour.name}“ not in the recycle bin – ${seenTexts()}")
        shot("15-bin")
        clickText(Txt.s(Res.string.common_restore))
        waitUntil("restored", 15_000) { db.listTours().any { it.id == tourId } }
        if (pointsOf(tourId) != points) throw AssertionError("restored with ${pointsOf(tourId)} points, before $points")
        device.pressBack()
        findFresh(By.text(tour.name), 10_000) ?: throw AssertionError("„${tour.name}“ not back in My tours – ${seenTexts()}")
        shot("16-restored")
    }

    private fun updateCleanup() {
        // the older build's data (tools/test/flow3.sh installed it before the flow, then the current build over it)
        val tours = cfg("flow3.old_tours").toInt()
        if (tours <= 0) error("the older build made no data (tools/test/update_check.py)")
        val all = db.listTours()
        if (all.size < tours) throw AssertionError("after the update ${all.size} tours and plans, the older build made $tours")
        val oldTitles = cfg("flow3.old_titles").split(',').map { it.trim() }.filter { it.isNotEmpty() }.take(tours)
        val lost = oldTitles.filter { t -> all.none { it.name == t } }
        if (lost.isNotEmpty()) throw AssertionError("the older build's tours $lost are gone after the update – now ${all.map { it.name }}")
        val m = memo().getProperty("savedTour")?.toLong()
        if (m != null && db.getTour(m) == null) throw AssertionError("the saved tour $m is gone after the update")
        // ☰ → Settings → Map → Offline maps → Downloaded maps → Delete unused maps: which and why, before anything is deleted
        val cellsBefore = read { it.cells.states.value.size }
        (findFresh(By.desc(Txt.s(Res.string.plan_menu)), 10_000) ?: throw AssertionError("☰ not shown – ${seenTexts()}")).click()
        clickText(Txt.s(Res.string.common_settings))
        clickText(Txt.s(Res.string.settings_page_map))
        clickText(Txt.s(Res.string.maps_offline_title))
        clickText(Txt.s(Res.string.maps_downloaded)) // folded behind its row
        clickText(Txt.s(Res.string.maps_clean_up))
        waitUntil("the unused maps worked out", 20_000) { read { it.mapData.cleanupPreview } != null }
        val asked = read { it.mapData.cleanupPreview }!!
        for (text in listOf(asked.title, asked.why)) findFresh(By.text(text), 10_000)
            ?: run { shot("19-cleanup"); throw AssertionError("Delete unused maps: no „$text“ before deleting – ${seenTexts()}") }
        shot("19-cleanup-preview")
        if (read { it.cells.states.value.size } != cellsBefore) throw AssertionError("Delete unused maps removed areas before the user confirmed")
        val offered = asked.areas.map { it.id }.toSet()
        val needed = all.filter { t -> db.loadSegments(t.id).flatten().any { com.onpath.app.cells.CellId.at(com.onpath.app.routing.GeoPoint(it.lat, it.lon)) in offered } }
        if (needed.isNotEmpty()) throw AssertionError("Delete unused maps offers maps of the tours ${needed.map { it.name }}")
        device.pressBack()
        // HELPER, never merge: the tours gone, their maps are unused – list, delete, result, for real
        val before = read { it.cells.installed.value.map { c -> c.id } }
        all.forEach { db.deleteTour(it.id) }
        clickText(Txt.s(Res.string.maps_clean_up))
        waitUntil("the unused maps worked out", 20_000) { read { it.mapData.cleanupPreview } != null }
        val q = read { it.mapData.cleanupPreview }!!
        Log.i("ONPATH_STEP", "helper list: ${q.title} | ${q.why} | ${q.areas.map { it.name }} of ${before.size}")
        if (q.areas.isEmpty()) throw AssertionError("nothing offered")
        findFresh(By.text(q.title), 10_000); shot("20-unused-list")
        clickText(Txt.p(Res.plurals.maps_unused_delete, q.areas.size, q.areas.size))
        waitUntil("deleted", 30_000) { read { it.cells.installed.value.map { c -> c.id } }.toSet() == before.toSet() - q.areas.map { it.id }.toSet() }
        Thread.sleep(1500); shot("21-unused-deleted")
        Log.i("ONPATH_STEP", "helper result: ${read { it.mapData.offlineResult }}")
    }

    private fun restoreNewPhone() {
        val want = cfg("flow3.restore_uuids").split(',').filter { it.isNotBlank() }
        if (want.isEmpty()) error("no tour to restore (flow3.sh reads them before pm clear)")
        // a new phone: the phone setup done as on a set-up phone, no map data yet but the tiny package (maps are not this step)
        com.onpath.app.data.Prefs(ctx).apply { setupWelcomeSeen = true; vibrationFelt = com.onpath.app.setup.Felt.YES }
        dataDir.mkdirs(); writeTinyMapPackage(dataDir)
        gpsAt(MERAN_LAT, MERAN_LON)
        attach()
        val offer = findFresh(By.text(Txt.s(Res.string.backup_offer_restore)), 20_000)
            ?: run {
                // not offered on the map: My tours (empty) has the row
                openMyTours(null); findFresh(By.text(Txt.s(Res.string.backup_offer_restore)), 10_000)
            } ?: throw AssertionError("no restore offered on the empty phone – ${seenTexts()}")
        shot("17-restore-offer")
        offer.click()
        val use = device.wait(androidx.test.uiautomator.Until.findObject(By.text(Pattern.compile("(?i)use this folder|diesen ordner verwenden"))), 15_000)
            ?: run { shot("picker"); throw AssertionError("the folder picker did not show „Use this folder“") }
        use.click()
        device.wait(androidx.test.uiautomator.Until.findObject(By.text(Pattern.compile("(?i)allow|zulassen"))), 10_000)?.click()
        waitUntil("restore finished", 65_000, { "restore ${read { it.restoreProgress }}, uuids ${db.allUuids().size} of ${want.size} – ${seenTexts()}" }) { read { it.restoreProgress == null } && db.allUuids().containsAll(want) }
        shot("18-restored")
    }

    // ------------------------------------------------------------------------------------------------ helpers

    private fun sh(cmd: String): String = device.executeShellCommand(cmd)
    /** [rd5] 40 days old (the copy belongs to the shell, which put it there: the shell sets its time). */
    private fun ageRoutingData(rd5: File) {
        val at = System.currentTimeMillis() - 40L * 86_400_000L
        if (!rd5.setLastModified(at)) sh("touch -t ${java.text.SimpleDateFormat("yyyyMMddHHmm", java.util.Locale.ROOT).format(java.util.Date(at))} ${rd5.absolutePath}")
        check(System.currentTimeMillis() - rd5.lastModified() > 35L * 86_400_000L) { "routing data ${rd5.name} not made old (${java.util.Date(rd5.lastModified())})" }
    }
    private fun <T> read(f: (AppViewModel) -> T): T { var r: Any? = null; scenario.onActivity { r = f(vm(it)) }; @Suppress("UNCHECKED_CAST") return r as T }
    private fun mode(): AppMode = read { it.tourSession.mode }
    private fun nav(): NavState? = RecordingService.state.value?.nav
    /** [prefix] in the trace or the problem log (INFO lines go there) since [since]. */
    private fun traced(prefix: String, since: Long = started) = Problems.events().any { it.time >= since && it.message.startsWith(prefix) } ||
        Problems.snapshot().any { it.last >= since && it.message.startsWith(prefix) }
    private fun traceTail() = (Problems.snapshot().filter { it.last >= started && it.area == "routing" }.take(3).map { "${it.area}: ${it.message.take(90)}" } +
        Problems.events().filter { it.time >= started }.take(5).map { "${it.area}: ${it.message.take(90)}" }).joinToString(" | ")
    /** Why a routing data check may not have run: the tile's age, the last check, the routing lines of the log. */
    private fun routingDataFacts(): String {
        val rd5 = File(dataDir, "segments/E10_N45.rd5")
        val checked = Prefs(ctx).routingDataCheckedAt
        return "rd5 ${(System.currentTimeMillis() - rd5.lastModified()) / 86_400_000L} days old, ${rd5.length() / 1_048_576} MB; " +
            "checked ${if (checked == 0L) "never" else "${(System.currentTimeMillis() - checked) / 1000} s ago"}; " +
            "segments/: ${File(dataDir, "segments").listFiles().orEmpty().sortedBy { it.name }.joinToString(", ") { f -> "${f.name} ${f.length()} B ${java.util.Date(f.lastModified())}" }.ifEmpty { "none" }}; " +
            "routing data trace: ${Problems.events().filter { it.message.contains("routing data", ignoreCase = true) }.take(6).joinToString(" | ") { it.message.take(100) }.ifEmpty { "none" }}; " +
            Problems.snapshot().filter { it.area == "routing" }.take(6).joinToString(" | ") { it.message.take(100) }
    }
    private fun waitRouted() = waitUntil("route calculated", 15_000, { state() }) { read { !it.planRun.routing && it.route != null } }
    /**
     * The tour of the earlier steps, recording: a step run alone starts a new process – the box „Interrupted tour“ is
     * answered with Continue, as a person does after the app was gone.
     */
    private fun runningTour(): Long {
        if (RecordingService.state.value == null) {
            findFresh(By.text(Txt.s(Res.string.routes_unfinished_title)), 15_000)
                ?: throw AssertionError("no tour recording and no „${Txt.s(Res.string.routes_unfinished_title)}“ (the earlier steps left none)")
            clickText(Txt.s(Res.string.routes_unfinished_continue))
            waitUntil("the tour records again", 20_000) { RecordingService.state.value != null }
        }
        waitUntil("Navigate with the route", 20_000) { mode() == AppMode.NAVIGATE && nav() != null }
        val id = RecordingService.state.value!!.tourId
        memo().getProperty("tourId")?.toLong()?.let { was ->
            if (id != was) throw AssertionError("the tour goes on as tour $id, not as the interrupted tour $was – recorded tours: ${tourFacts()}")
        }
        return id
    }

    /** The recorded tours in the database: id, state, metres, name. */
    private fun tourFacts() = db.listTours().filter { it.kind == TourKind.RECORDED }
        .joinToString("; ") { "#${it.id} ${it.state} ${Format.distance(it.distanceM)} „${it.name}“" }
    private fun pointsOf(tourId: Long) = db.loadSegments(tourId).sumOf { it.size }
    private fun alongOf(line: List<GeoPoint>): Double = nav()?.shownAlongM ?: Geo.cumulative(line).let { c -> c[line.indices.minByOrNull { Geo.distance(line[it], walker.pos) } ?: 0] }
    private fun toGoM(): Double = nav()?.let { n -> Geo.cumulative(n.line).last() - (n.shownAlongM ?: 0.0) } ?: -1.0
    private fun seenTexts(): List<String> = device.findObjects(By.text(Pattern.compile(".+"))).mapNotNull { runCatching { it.text }.getOrNull() }.take(30)

    /** The cues said so far on this walk, into the log (street names are said only with Developer tools → street names). */
    /** What the voice said so far („To say: …“), logged with the junction cues. */
    private fun cuesSoFar(): List<String> {
        val said = Problems.events().filter { it.time >= started && it.area == "voice" && it.message.startsWith("To say:") }.map { it.message }
        val cues = Problems.events().filter { it.time >= started && it.message.startsWith("Junction cue:") }.map { it.message }
        Log.i(TAG, "flow3 cues: said ${said.take(12)} · junction cues ${cues.take(12)}")
        return said
    }

    /** A tab of My tours: its label with the count („Done 1“). */
    private fun tab(label: org.jetbrains.compose.resources.StringResource) {
        val t = Pattern.compile("^" + Pattern.quote(Txt.s(label)) + "(\\s+\\d+)?$")
        (findFresh(By.text(t), 5_000) ?: findFresh(By.desc(Pattern.compile("^" + Pattern.quote(Txt.s(label)) + ".*")), 3_000)
            ?: throw AssertionError("the tab „${Txt.s(label)}“ not shown – ${seenTexts()}")).click()
        pause(500, "the tab changes")
    }

    /** ☰ → My tours, on [tab] (null = as it opens). */
    private fun openMyTours(tab: org.jetbrains.compose.resources.StringResource?) {
        (findFresh(By.desc(Txt.s(Res.string.plan_menu)), 10_000) ?: throw AssertionError("☰ not shown – ${seenTexts()}")).click()
        clickText(Txt.s(Res.string.plan_menu_my_routes))
        waitUntil("My tours open", 10_000) { read { it.routes.open } }
        tab?.let { tab(it) }
    }

    /** The ⋮ of the row [name] in My tours, then [item]. */
    /**
     * The row „[name]“'s ⋮ → [item]. Several rows may carry the name (the GPX imported again is „In Meran“ like the plan,
     * and only a plan's ⋮ has „Share plan“): each ⋮ of that name is tried until its menu has [item].
     */
    private fun rowMenu(name: String, item: org.jetbrains.compose.resources.StringResource) {
        val desc = By.desc(Txt.s(Res.string.routes_options_desc, name))
        findFresh(desc, 10_000) ?: throw AssertionError("the row „$name“ (its ⋮) not shown – ${seenTexts()}")
        val rows = device.findObjects(desc).size
        for (i in 0 until rows) {
            val more = device.findObjects(desc).getOrNull(i) ?: break
            more.click()
            val entry = findFresh(By.text(Txt.s(item)), if (i == rows - 1) 5_000 else 2_000)
            if (entry != null) { entry.click(); return }
            device.pressBack(); pause(500, "the row's menu closes")
        }
        throw AssertionError("„${Txt.s(item)}“ not in the ⋮ menu of any of the $rows row(s) „$name“ – ${seenTexts()}")
    }

    /** The intent the app starts with [action] while [block] runs, not started (a person would pick the app to share to). */
    private fun catching(action: String, block: () -> Unit): Intent {
        var got: Intent? = null
        val monitor = object : Instrumentation.ActivityMonitor() {
            override fun onStartActivity(intent: Intent): Instrumentation.ActivityResult? =
                if (intent.action == action) { got = intent; Instrumentation.ActivityResult(AndroidActivity.RESULT_CANCELED, null) } else null
        }
        val ins = InstrumentationRegistry.getInstrumentation()
        ins.addMonitor(monitor)
        try {
            block()
            waitUntil("the app shares ($action)", 30_000) { got != null }
        } finally { ins.removeMonitor(monitor) }
        return got!!
    }

    /** A picker the app opens ([actions]) answered with [result], as a person picking the file. */
    private fun answering(vararg actions: String, result: Intent, block: () -> Unit) {
        var hit = false
        val monitor = object : Instrumentation.ActivityMonitor() {
            override fun onStartActivity(intent: Intent): Instrumentation.ActivityResult? =
                if (intent.action in actions) { hit = true; Instrumentation.ActivityResult(AndroidActivity.RESULT_OK, result) } else null
        }
        val ins = InstrumentationRegistry.getInstrumentation()
        ins.addMonitor(monitor)
        try {
            block()
            waitUntil("the app opens a file picker (${actions.joinToString()})", 15_000) { hit }
        } finally { ins.removeMonitor(monitor) }
    }

    private fun Intent.inner(): Intent? = if (action == Intent.ACTION_CHOOSER) @Suppress("DEPRECATION") getParcelableExtra(Intent.EXTRA_INTENT) else this

    // the memo of this flow in the app's files (survives the kill and the restart; `pm clear` takes it – flow3.sh reads it first)
    private val memoFile get() = File(ctx.filesDir, "suite-flow3.properties")
    private fun memo(): Properties = Properties().also { p -> if (memoFile.isFile) memoFile.inputStream().use { p.load(it) } }
    private fun memo(change: (Properties) -> Unit) { val p = memo(); change(p); memoFile.outputStream().use { p.store(it, "flow3") } }
    /** Position, tour and its points for the next group. */
    private fun remember() {
        val id = RecordingService.state.value?.tourId
        memo { p ->
            p["lat"] = walker.pos.lat.toString(); p["lon"] = walker.pos.lon.toString()
            if (id != null) { p["tourId"] = id.toString(); p["points"] = pointsOf(id).toString() }
            p["uuids"] = db.listTours().joinToString(",") { it.uuid }
        }
    }

    @After fun stopWalking() { walker.stopAll() }

    /** A step run alone (a new process): the phone stands where the flow left it, the fake GPS on. */
    override fun beforeAttach() {
        val m = memo()
        walker.at(m.getProperty("lat")?.let { GeoPoint(it.toDouble(), m.getProperty("lon").toDouble()) } ?: cfgPoint("flow3.home"))
        walker.start()
    }

    // ------------------------------------------------------------------------------------------------ the fake GPS

    /** A person's position as GPS + network fixes (test providers), one every 0.5 s; [silent] = no fix at all. */
    private inner class Walker {
        @Volatile var pos = GeoPoint(MERAN_LAT, MERAN_LON)
        @Volatile var silent = false
        @Volatile var running = false
        @Volatile private var path: List<GeoPoint> = emptyList()
        @Volatile private var i = 0
        private var worker: Thread? = null

        fun at(p: GeoPoint) { pos = p; path = emptyList(); i = 0 }
        fun walk(points: List<GeoPoint>, stepM: Double) { i = 0; path = densify(listOf(pos) + points, stepM) }
        fun done() = i >= path.size
        /** A walk's wait: the walk's own time left (one step every 0.5 s) × 2, at least 15 s. */
        fun limitMs() = maxOf(15_000L, 2 * 500L * (path.size - i).coerceAtLeast(0))
        fun start() {
            if (running) return
            sh("appops set com.android.shell android:mock_location allow")
            for (p in PROVIDERS) { sh("cmd location providers add-test-provider $p"); sh("cmd location providers set-test-provider-enabled $p true") }
            running = true
            fix()
            worker = thread(isDaemon = true, name = "flow3-walker") {
                while (running) {
                    val pts = path
                    // the speed a receiver reports: a step this half second = moving (stepM / 0.5 s), else 0
                    if (i < pts.size) { val prev = pos; pos = pts[i]; i++; speed = (Geo.distance(prev, pos) / 0.5).toFloat() } else speed = 0f
                    if (!silent) fix()
                    pause(500, "walker: one fix every 0.5 s")
                }
            }
        }
        fun stopAll() { running = false; worker?.join(2_000); worker = null }
        @Volatile private var speed = 0f
        private var fixSaid = false
        /**
         * One fix per provider WITH its speed, as a real receiver sends it: the shell's set-test-provider-location has no
         * speed, and a fix without one never counts as moving for the app's rest rule (RestWatch: GPS movement by speed) –
         * on the Pixel 7 lying on the desk the motion sensor then said „still“, GPS went to every 10 s every 40 s and a
         * turn's sentence fell into such a gap (run 20261211-154523). The emulator's shaken sensor hid it. Shell = fallback.
         */
        private fun fix() {
            for (p in PROVIDERS) {
                val ok = runCatching {
                    lm.setTestProviderLocation(p, android.location.Location(p).apply {
                        latitude = pos.lat; longitude = pos.lon; accuracy = 4f; speed = this@Walker.speed
                        time = System.currentTimeMillis(); elapsedRealtimeNanos = android.os.SystemClock.elapsedRealtimeNanos()
                    })
                }.onFailure { if (!fixSaid) { fixSaid = true; Log.i(TAG, "flow3 walker: fixes without speed (shell): $it") } }.isSuccess
                if (!ok) sh("cmd location providers set-test-provider-location $p --location ${pos.lat},${pos.lon} --accuracy 4") // expected: no mock-location right for the app – the shell's fix
            }
        }
        private val lm by lazy {
            sh("appops set ${ctx.packageName} android:mock_location allow")
            ctx.getSystemService(android.location.LocationManager::class.java)
        }
    }
    private val walker = Walker()

    private fun densify(pts: List<GeoPoint>, stepM: Double): List<GeoPoint> {
        val out = ArrayList<GeoPoint>()
        for (k in 0 until pts.size - 1) {
            val a = pts[k]; val b = pts[k + 1]
            val n = maxOf(1, (Geo.distance(a, b) / stepM).toInt())
            for (j in 0 until n) out += GeoPoint(a.lat + (b.lat - a.lat) * j / n, a.lon + (b.lon - a.lon) * j / n)
        }
        if (pts.isNotEmpty()) out += pts.last()
        return out
    }

    private companion object {
        val PROVIDERS = listOf("gps", "network")
        /** A walker: 1.5 m per half second (10.8 km/h – quick, but below the 12 km/h of a ride, RideDetector). */
        const val WALK_STEP_M = 1.5
        /** Walked while the GPS is gone (m). */
        const val GAP_WALK_M = 300.0
        /** The bus: 6 m per half second (43 km/h). */
        const val BUS_STEP_M = 6.0
    }
}
