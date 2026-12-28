package com.onpath.app.e2e

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import com.onpath.app.data.TourDb
import com.onpath.app.data.TourKind
import com.onpath.app.gpx.GpxWaypoint
import com.onpath.app.gpx.TrackPoint
import com.onpath.app.routing.Activity
import com.onpath.app.routing.GeoPoint
import com.onpath.app.ui.AppMode
import com.onpath.app.ui.PlanSize
import com.onpath.strings.Res
import com.onpath.strings.Txt
import com.onpath.strings.plan_bar_go
import com.onpath.strings.plan_menu
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.concurrent.thread

/**
 * PROBE for docs/design/flow-map.md (2026-11-06) – NOT for main: each test PASSES when the suspected behaviour is there.
 */
@RunWith(AndroidJUnit4::class)
class FlowMapProbeE2ETest : E2EBase() {
    @Volatile private var walking = true
    @Volatile private var lat = 46.6714
    @Volatile private var lon = 11.1700
    private fun sh(cmd: String) = device.executeShellCommand(cmd)
    private fun fix() { for (p in listOf("gps", "network")) sh("cmd location providers set-test-provider-location $p --location $lat,$lon --accuracy 4") }

    @Before fun setUp() {
        sh("appops set com.android.shell android:mock_location allow")
        for (p in listOf("gps", "network")) { sh("cmd location providers add-test-provider $p"); sh("cmd location providers set-test-provider-enabled $p true") }
        fix()
        thread(isDaemon = true) { while (walking) { lat += 0.0000045; lon += 0.0000065; fix(); Thread.sleep(500) } }
        launch()
        waitUntil("GPS fix in the app", 20_000) { var ok = false; scenario.onActivity { ok = vm(it).tracker.location.value != null }; ok }
    }

    @After fun stopGps() {
        walking = false
        try { scenario.onActivity { if (vm(it).recState.value != null) vm(it).stopRecording() } } catch (_: Exception) {} // expected: app already closed
        for (p in listOf("gps", "network")) sh("cmd location providers remove-test-provider $p")
    }

    private fun mode(): AppMode? { var m: AppMode? = null; scenario.onActivity { m = vm(it).mode }; return m }
    private fun recording(): Boolean { var r = false; scenario.onActivity { r = vm(it).recState.value != null }; return r }
    private fun goVisible(): Boolean {
        val go = Txt.s(Res.string.plan_bar_go)
        return device.findObject(By.textContains(go)) != null || device.findObject(By.descContains(go)) != null
    }

    /** H1: with 0 or 1 plan points no "Let's go" anywhere (any sheet step) and nothing in ☰ – a free recording cannot start. */
    @Test fun probeNoWayToRecordWithoutARoute() {
        scenario.onActivity { vm(it).clearPlan() }
        waitUntil("empty plan") { waypointCount() == 0 }
        for (s in PlanSize.entries) {
            scenario.onActivity { vm(it).planSize = s }; Thread.sleep(800)
            assertTrue("0 points, step $s: no start button", !goVisible())
        }
        shot("probe-h1-empty")
        val (w, h) = mapSize()
        hold(w * 0.35f, h * 0.40f)
        clickText("Start here")
        waitUntil("one point") { waypointCount() == 1 }
        for (s in PlanSize.entries) {
            scenario.onActivity { vm(it).planSize = s }; Thread.sleep(800)
            assertTrue("1 point, step $s: no start button", !goVisible())
        }
        shot("probe-h1-one-point")
        device.findObject(By.desc(Txt.s(Res.string.plan_menu)))?.click(); Thread.sleep(800)
        val items = device.findObjects(By.clazz("android.widget.TextView")).mapNotNull { it.text }
        shot("probe-h1-menu")
        assertTrue("☰ has no recording item: $items", items.none { it.contains("record", true) || it.contains("Aufnahme", true) || it.contains("Let’s go") })
    }

    /** H2: end sheet with the plan switch ON → "Löschen" deletes the tour AND the unsaved plan leaves (nothing saved). */
    @Test fun probeDeleteTourDropsTheUnsavedPlanDespiteTheSwitch() {
        startPlanWithTwoPoints()
        Thread.sleep(1_000)
        scenario.onActivity { vm(it).startNavigation(force = true) }
        waitUntil("Navigate", 20_000) { mode() == AppMode.NAVIGATE }
        var label: String? = null; var plannedBefore = 0
        scenario.onActivity { label = vm(it).endRouteLabel(); vm(it).saveRouteAtEnd = true; plannedBefore = vm(it).tours.count { t -> t.kind == TourKind.PLANNED } }
        assertTrue("the end sheet offers the plan switch", label != null)
        // exactly the sheet's onDelete (MapScreen.kt:227)
        scenario.onActivity { vm(it).saveRouteAtEnd = false; vm(it).endTourAndDelete() }
        waitUntil("ended", 20_000) { !recording() }
        Thread.sleep(2_000)
        var plannedAfter = 0; var ask: Any? = null
        scenario.onActivity { plannedAfter = vm(it).tours.count { t -> t.kind == TourKind.PLANNED }; ask = vm(it).saveAsk }
        assertEquals("the plan left the map", 0, waypointCount())
        assertEquals("nothing saved", plannedBefore, plannedAfter)
        assertNull("no question", ask)
    }

    /** M: following a done tour during a tour keeps the old plan in Plan (two routes); one plan edit silently takes over. */
    @Test fun probeTrackFollowKeepsOldPlanAndAnEditTakesOver() {
        startPlanWithTwoPoints()
        Thread.sleep(1_000)
        scenario.onActivity { vm(it).startNavigation(force = true) }
        waitUntil("Navigate", 20_000) { mode() == AppMode.NAVIGATE }
        val db = TourDb.get(InstrumentationRegistry.getInstrumentation().targetContext)
        val track = (0..20).map { TrackPoint(lat + 0.003 + it * 0.0002, lon - 0.002 + it * 0.0002) }
        val id = db.insertTour(TourKind.RECORDED, "Probe done tour", Activity.BIKE_TOURING.name, 2, 500.0, 0.0, 0.0, 300.0, listOf(track))
        try {
            scenario.onActivity { vm(it).switchToPlan() }
            waitUntil("Plan", 10_000) { mode() == AppMode.PLAN }
            scenario.onActivity { vm(it).openTour(db.getTour(id)!!) }
            waitUntil("track shown", 10_000) { var s = false; scenario.onActivity { s = vm(it).shown != null }; s }
            shot("probe-m-track-shown-during-tour")
            // the track panel's onFollow during a tour (MapScreen.kt:461)
            scenario.onActivity { vm(it).followShown(); vm(it).closeShown(); vm(it).continueNavigation() }
            waitUntil("Navigate", 10_000) { mode() == AppMode.NAVIGATE }
            var follow: List<GeoPoint>? = null
            scenario.onActivity { follow = vm(it).followLine }
            scenario.onActivity { vm(it).switchToPlan() }
            waitUntil("Plan", 10_000) { mode() == AppMode.PLAN }
            Thread.sleep(1_500)
            var planLine: List<GeoPoint>? = null
            scenario.onActivity { planLine = vm(it).route?.points }
            shot("probe-m-plan-after-track-follow")
            assertEquals("the old plan stays in Plan", 2, waypointCount())
            assertNotEquals("Navigate follows the track, Plan shows another line", planLine, follow)
            // one edit of the old plan → continue: the guidance leaves the track for the plan, no question
            scenario.onActivity { vm(it).reverseRoute() }
            Thread.sleep(2_500)
            scenario.onActivity { vm(it).continueNavigation(force = true) }
            Thread.sleep(2_500)
            var after: List<GeoPoint>? = null; var name: String? = null
            scenario.onActivity { after = vm(it).followLine; name = vm(it).followName }
            assertNotEquals("the track is no longer followed (now: $name)", follow, after)
        } finally { db.deleteTour(id) }
    }
}
