package com.onpath.app.e2e.suite

import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import com.onpath.app.data.Format
import com.onpath.app.data.Geo
import com.onpath.app.data.TourDb
import com.onpath.app.domain.AppMode
import com.onpath.app.e2e.E2EBase
import com.onpath.app.e2e.NewcomerSteps
import com.onpath.app.routing.GeoPoint
import com.onpath.app.ui.PlanSize
import com.onpath.app.ui.suggest.SuggestPhase
import com.onpath.strings.Res
import com.onpath.strings.Txt
import com.onpath.strings.common_delete
import com.onpath.strings.common_ok
import com.onpath.strings.nav_action_pause
import com.onpath.strings.nav_change_plan
import com.onpath.strings.nav_end_tour
import com.onpath.strings.nav_end_tour_title
import com.onpath.strings.nav_save_recording
import com.onpath.strings.plan_back_nav
import com.onpath.strings.plan_back_nav_desc
import com.onpath.strings.plan_bar_go
import com.onpath.strings.plan_close_plan
import com.onpath.strings.plan_elevation_profile
import com.onpath.strings.plan_menu
import com.onpath.strings.plan_sheet_bigger
import com.onpath.strings.routes_track_saved
import com.onpath.strings.routes_unfinished_continue
import com.onpath.strings.routes_unfinished_title
import com.onpath.strings.suggest_ui_from_here
import com.onpath.strings.suggest_ui_take
import com.onpath.strings.suggest_ui_time_more
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import java.util.regex.Pattern

/**
 * A tour from a round-trip suggestion, by real taps (flow 1 „Neues Handy, ich will einfach los“, Chriss 2026-12-11):
 * [roundTripFromHere] (a new plan, „Rundtour von hier“ → a suggestion taken → its length and height profile → „Los geht's“),
 * [removePointOnTheWay] (walking by the test GPS provider, a point ahead deleted in Plan during the tour – what the app
 * does today, ReleaseRundgang flow11: no question, the route follows from the position to the rest, the recording goes
 * on), [endAndSave] (Stop held → End tour → Save; nothing lost, no WARN / ERROR). The view model only read, to wait and
 * to check; the GPS from [n]'s feeder.
 */
class TourSteps(private val h: E2EBase.Hands, private val n: NewcomerSteps) {
    private val ctx get() = InstrumentationRegistry.getInstrumentation().targetContext
    private fun <T> read(f: (com.onpath.app.ui.AppViewModel) -> T): T = h.read(f)
    private fun rec() = com.onpath.app.recording.RecordingService.state.value

    /** The plan when the tour started, and the tour's id. */
    private var tourId: Long = -1

    /** ☰ → New plan: the plan sheet empty (a saved plan stays in My tours). */
    fun newPlan() {
        if (h.waypointCount() == 0) return
        h.quickTap(h.findFresh(By.desc(Txt.s(Res.string.plan_menu)), 5_000))
        h.clickText(Txt.s(Res.string.plan_close_plan))
        h.waitUntil("the plan is empty – ${h.state()}", 10_000) { h.waypointCount() == 0 }
    }

    /**
     * A new plan; a hold at [here] → „Rundtour von hier“ → the wish as it comes → OK → the suggestions; the first one taken:
     * a round trip in the plan, its length in the sheet and its height profile on the profile step; „Los geht's“ → Navigate.
     */
    fun roundTripFromHere(here: GeoPoint) {
        newPlan()
        h.onActivity { h.vm(it).map.followMe = false }
        h.onMap { m -> m.moveCamera(CameraUpdateFactory.newLatLngZoom(LatLng(here.lat, here.lon), 15.0)) }
        h.pause(800, "the camera move lands")
        val (w, hh) = h.mapSize()
        h.onMap { m -> m.projection.toScreenLocation(LatLng(here.lat, here.lon)).let { s -> m.scrollBy(w * 0.45f - s.x, hh * 0.32f - s.y) } }
        h.pause(800, "the camera move lands")
        val at = screenOf(here)
        h.hold(at.first, at.second, takeAddMenu = false)
        h.waitUntil("the first-point menu after a hold on the empty map – ${h.state()}", 10_000) { read { it.placeAdd.firstPointMenu } != null }
        h.clickText(Txt.s(Res.string.suggest_ui_from_here))
        h.waitUntil("the wish sheet", 10_000) { read { it.suggest.wishOpen } }
        h.shot("flow1-roundtrip-wish")
        // a search needs a length or a time (owner 2026-12-13): the first + on the time = etwa 2 h
        val more = h.findFresh(By.desc(Txt.s(Res.string.suggest_ui_time_more)), 5_000)
        assertNotNull("+ on the time in the wish sheet", more)
        more!!.click()
        h.waitUntil("a time is set", 5_000) { read { (it.suggest.wish?.hours ?: 0.0) > 0.0 } }
        h.clickText(Txt.s(Res.string.common_ok))
        h.waitProgressing("the suggestions (cards) – phase ${read { it.suggest.phase }}", { h.mapLoadProgress() to read { it.suggest.phase to it.suggest.notes } }, hardMs = 6 * 60_000L, expectedMs = 50_000L,
            onTimeout = { h.shot("flow1-roundtrip-no-cards"); "notes ${read { it.suggest.notes }} – ${h.state()}" }) {
            read { it.suggest.phase } == SuggestPhase.CARDS
        }
        val cards = read { it.suggest.cards }
        if (cards.isEmpty()) { h.shot("flow1-roundtrip-none"); fail("no round trip suggested from here – the app's notes: ${read { it.suggest.notes }}") }
        android.util.Log.i("OnPathE2E", "flow1 round trips: ${cards.joinToString { "${it.name} %.1f km".format(it.km) }}")
        h.shot("flow1-roundtrip-cards")
        val take = Txt.s(Res.string.suggest_ui_take)
        h.waitUntil("„$take“ tapped", 15_000) {
            runCatching {
                h.findFresh(By.text(take), 2_000)
                val b = h.device.findObjects(By.text(take)).map { it.visibleBounds }.maxByOrNull { it.width() } ?: return@runCatching false
                h.device.click(b.centerX(), b.centerY())
            }.getOrDefault(false) // expected: a stale node – looked for again
        }
        h.waitProgressing("the loop as a plan, routed – ${h.state()}", { h.mapLoadProgress() to read { it.planRun.routing } }, hardMs = 3 * 60_000L, expectedMs = 50_000L) {
            read { v -> v.suggest.phase == null && v.plan.points.size >= 2 && !v.planRun.routing && v.route != null }
        }
        assertTrue("a round trip: it ends where it starts", read { it.isRoundTrip() })
        // the length: the sheet's km
        val km = Format.distance(read { it.route!!.distanceM }).substringBefore(' ').substringBefore(' ')
        assertNotNull("the length „$km“ in the plan sheet", h.findFresh(By.textContains(km), 10_000))
        // the height profile: one tap on the handle shows the profile step
        val bigger = h.findFresh(By.desc(Txt.s(Res.string.plan_sheet_bigger)), 5_000)
        assertNotNull("the sheet's handle", bigger)
        bigger!!.click()
        h.waitUntil("the profile step", 5_000) { read { it.planEdit.planSize } != PlanSize.MINI }
        val profile = h.findFresh(By.desc(Txt.s(Res.string.plan_elevation_profile)), 10_000)
        assertNotNull("the height profile in the plan sheet", profile)
        assertTrue("the height profile is on the screen (${profile!!.visibleBounds})", profile.visibleBounds.height() > 40)
        h.shot("flow1-roundtrip-plan")
        val goWord = Pattern.quote(Txt.s(Res.string.plan_bar_go)) + ".*"
        val go = h.findFresh(By.text(Pattern.compile(goWord)), 3_000) ?: h.findFresh(By.desc(Pattern.compile(goWord)), 10_000)
        assertNotNull("„${Txt.s(Res.string.plan_bar_go)}“", go)
        go!!.click()
        n.startTourAsAPerson()
        tourId = rec()!!.tourId
        h.shot("flow1-roundtrip-navigate")
    }

    /**
     * Walking along the route (test GPS), then in Plan during the tour a point ahead held → Delete: no question, the
     * passed start stays, the point is gone, the route follows from the position to the rest, the recording goes on;
     * „Continue“ → Navigate again.
     */
    fun removePointOnTheWay() {
        tourRuns()
        if (tourId < 0) tourId = rec()!!.tourId
        n.walkAlongRoute(200.0)
        h.waitUntil("metres recorded", 60_000) { (rec()?.distanceM ?: 0.0) > 100 }
        h.waitUntil("the start counts as passed", 60_000) { 0 in read { it.tourEdits.tourPassed() } }
        val before = read { it.plan.points.toList() }
        val passed = read { it.tourEdits.tourPassed() }
        val ahead = before.indices.firstOrNull { it > 0 && it < before.lastIndex && it !in passed }
        if (ahead == null) { h.shot("flow1-no-point-ahead"); fail("no point ahead to remove between start and goal: plan $before, passed $passed") }
        h.requireUnlocked("Planen during a tour")
        h.holdButton(Txt.s(Res.string.nav_change_plan))
        h.waitUntil("Plan during the tour", 10_000) { read { it.tourSession.mode } == AppMode.PLAN && rec() != null }
        h.holdOnWaypoint(ahead!!)
        h.clickText(Txt.s(Res.string.common_delete))
        h.waitUntil("the point ahead is gone", 10_000) { h.waypointCount() == before.size - 1 }
        val rest = before.filterIndexed { i, _ -> i != ahead }
        h.waitUntil("the route follows from the position to the rest", 60_000) {
            val line = rec()?.nav?.line
            line != null && Geo.distance(line.last(), rest.last()) < 80 && Geo.distance(line.first(), n.fix) < 150
        }
        assertFalse("no question (ReleaseRundgang flow11)", read { it.planEdit.routeBackAsk })
        assertEquals("the other points stay", rest, read { it.plan.points.toList() })
        val d = rec()!!.distanceM
        assertNotNull("the recording goes on", rec())
        h.shot("flow1-removed-on-the-way")
        // the sheet's „Weiter geht's“ (BackToNavigation) – a person's tap back to Navigate
        val back = h.findFresh(By.desc(Txt.s(Res.string.plan_back_nav_desc)), 5_000) ?: h.findFresh(By.text(Txt.s(Res.string.plan_back_nav)), 5_000)
        if (back == null) { h.shot("flow1-no-back-nav"); fail("no „${Txt.s(Res.string.plan_back_nav)}“ in Plan during the tour – ${h.state()}") }
        back!!.click()
        h.waitUntil("Navigate again", 10_000) { read { it.tourSession.mode } == AppMode.NAVIGATE }
        n.walkAlongRoute(60.0)
        h.waitUntil("the recording counts on", 60_000) { (rec()?.distanceM ?: 0.0) > d }
    }

    /** Stop held → End tour → Save tour: saved as done, its points kept, the plan untouched, no WARN / ERROR. */
    fun endAndSave() {
        tourRuns()
        if (tourId < 0) tourId = rec()!!.tourId
        val plan = read { it.plan.points.toList() }
        val metres = rec()!!.distanceM
        val db = TourDb.get(ctx)
        val recorded = db.pointAccuracies(tourId).size
        h.holdButton(Txt.s(Res.string.nav_action_pause))
        val end = h.findFresh(By.text(Txt.s(Res.string.nav_end_tour)), 10_000)
        if (end == null) { h.shot("flow1-no-end"); fail("no „End tour“ after holding Stop – ${h.state()}") }
        end!!.click()
        assertNotNull("„End tour?“", h.findFresh(By.text(Txt.s(Res.string.nav_end_tour_title)), 10_000))
        h.pause(com.onpath.app.domain.tour.EndSheetGuard.GUARD_MS, "the sheet ignores a press in its first half second (a person looks first)")
        h.clickText(Txt.s(Res.string.nav_save_recording))
        h.waitUntil("tour saved", 30_000) { rec() == null && db.getTour(tourId)?.state == "done" }
        assertNotNull("„${Txt.s(Res.string.routes_track_saved)}“", h.findFresh(By.text(Txt.s(Res.string.routes_track_saved)), 10_000))
        val tour = db.getTour(tourId)!!
        assertTrue("the tour keeps its metres (${tour.distanceM} m, recorded $metres m)", tour.distanceM >= metres * 0.9)
        // nothing lost: every recorded point and the followed plan stay with the saved tour (the plan sheet is empty
        // after the end – the app's way)
        val kept = db.pointAccuracies(tourId).size
        assertTrue("every recorded point kept ($kept, $recorded before the end)", recorded > 0 && kept >= recorded)
        val saved = db.planPoints(tourId).orEmpty()
        assertTrue("the followed plan kept with the tour: $plan → $saved",
            saved.size == plan.size && saved.indices.all { Geo.distance(GeoPoint(saved[it].lat, saved[it].lon), plan[it]) < 2.0 })
        h.shot("flow1-saved")
        n.assertNoProblems()
    }

    /**
     * A tour runs: as the earlier step left it, or – a step run alone in a new process (the instrumentation restarts the
     * app) – the box „Unterbrochene Tour“ answered with „Weiter“, as a person does after the app was gone.
     */
    private fun tourRuns() {
        n.feedGps()
        if (rec() == null) {
            val title = h.findFresh(By.text(Txt.s(Res.string.routes_unfinished_title)), 15_000)
            if (title == null) { h.shot("flow1-no-tour"); fail("no tour runs and no „${Txt.s(Res.string.routes_unfinished_title)}“ box – ${h.state()}") }
            h.clickText(Txt.s(Res.string.routes_unfinished_continue))
            h.waitUntil("the tour runs again", 20_000) { rec() != null }
        }
        h.waitUntil("Navigate", 20_000) { read { it.tourSession.mode } == AppMode.NAVIGATE }
    }

    private fun screenOf(p: GeoPoint): Pair<Float, Float> {
        var r = 0f to 0f
        val done = java.util.concurrent.CountDownLatch(1)
        h.onActivity { a ->
            val mv = h.mapView(a)!!
            val loc = IntArray(2).also { mv.getLocationOnScreen(it) }
            mv.getMapAsync { m -> m.projection.toScreenLocation(LatLng(p.lat, p.lon)).let { s -> r = (loc[0] + s.x) to (loc[1] + s.y) }; done.countDown() }
        }
        done.await(5, java.util.concurrent.TimeUnit.SECONDS)
        return r
    }

}
