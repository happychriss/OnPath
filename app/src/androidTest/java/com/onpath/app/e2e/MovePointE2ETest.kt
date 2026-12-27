package com.onpath.app.e2e

import android.graphics.Point
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.Until
import com.onpath.app.data.Geo
import com.onpath.app.domain.PointDrag
import com.onpath.app.routing.GeoPoint
import com.onpath.strings.Res
import com.onpath.strings.Txt
import com.onpath.strings.common_delete
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.maplibre.android.geometry.LatLng

/**
 * Moving a plan point on the map (F-PLAN-04) with a real finger on the real map: held and slid the point lands
 * [PointDrag.LIFT_DP] above the finger, the map stands still, one Undo brings it back; held with a slip it opens its menu as
 * ever (C1); a round trip stays closed.
 */
@RunWith(AndroidJUnit4::class)
class MovePointE2ETest : E2EBase() {

    @Before fun setUp() = launch()

    private val density: Float get() = InstrumentationRegistry.getInstrumentation().targetContext.resources.displayMetrics.density
    private fun <T> read(f: (com.onpath.app.ui.AppViewModel) -> T): T { var r: T? = null; scenario.onActivity { r = f(vm(it)) }; @Suppress("UNCHECKED_CAST") return r as T }
    private fun points(): List<GeoPoint> = read { it.plan.points.toList() }

    /** Route calculated and points snapped onto ways, map settled. */
    private fun settle() {
        pause(300, "the edit's routing starts")
        waitUntil("route calculated", 30_000) { !read { it.planRun.routing } }
        pause(700, "snapping + camera settle")
    }

    /** A finger down at [from], still for ~0.8 s, then slid to [to] and lifted. */
    private fun holdAndSlide(from: Pair<Float, Float>, to: Pair<Float, Float>) {
        dismissSystemDialogs()
        val a = Point(from.first.toInt(), from.second.toInt())
        // each stretch is 40 steps of ~5 ms: four on the spot, then the way
        device.swipe(arrayOf(a, a, a, a, a, Point(to.first.toInt(), to.second.toInt())), 40)
    }

    /** [block] on a phone too slow for its frames: each takes [ms] of the main thread, as on a busy emulator. */
    private fun withSlowFrames(ms: Long, block: () -> Unit) {
        val on = java.util.concurrent.atomic.AtomicBoolean(true)
        val slow = object : android.view.Choreographer.FrameCallback {
            override fun doFrame(t: Long) { if (on.get()) { Thread.sleep(ms); android.view.Choreographer.getInstance().postFrameCallback(this) } }
        }
        scenario.onActivity { android.view.Choreographer.getInstance().postFrameCallback(slow) }
        try { block() } finally { on.set(false) }
    }

    private fun groundAt(x: Float, y: Float): GeoPoint {
        var g: GeoPoint? = null
        val loc = IntArray(2); scenario.onActivity { mapView(it)!!.getLocationOnScreen(loc) }
        onMap { m -> g = m.projection.fromScreenLocation(android.graphics.PointF(x - loc[0], y - loc[1])).let { GeoPoint(it.latitude, it.longitude) } }
        return g!!
    }

    private fun cameraTarget(): GeoPoint { var t: LatLng? = null; onMap { t = it.cameraPosition.target }; return GeoPoint(t!!.latitude, t!!.longitude) }

    private fun menuOpen() = read { it.placeMenus.mapOverlayOpen }

    @Test fun aHeldPointSlidesWithTheFingerAndOneUndoBringsItBack() {
        startPlanWithTwoPoints()
        settle()
        val before = points()
        val camera = cameraTarget()
        val from = waypointOnScreen(1)
        val to = from.first - 60 * density to from.second + 70 * density
        val target = groundAt(to.first, to.second - PointDrag.LIFT_DP * density)
        holdAndSlide(from, to)
        waitUntil("point 2 moved", onTimeout = { state() }) { points().getOrNull(1) != before[1] }
        val moved = points()
        assertEquals("no point added", 2, moved.size)
        assertEquals("the other point stays", before[0], moved[0])
        val way = Geo.distance(before[1], target)
        assertTrue("it stands above the finger: ${Geo.distance(moved[1], target)} m off, moved $way m", Geo.distance(moved[1], target) < way / 4)
        assertTrue("the map stood still", Geo.distance(camera, cameraTarget()) < way / 20)
        assertFalse("no menu", menuOpen())
        settle()
        shot("moved")
        scenario.onActivity { vm(it).planEdit.undoStep() }
        waitUntil("one Undo: back where it was") { points().size == 2 && Geo.distance(points()[1], before[1]) < way / 10 }
    }

    @Test fun aHeldPointWithASmallSlipStillOpensItsMenu() {
        startPlanWithTwoPoints()
        settle()
        val before = points()
        val from = waypointOnScreen(1)
        holdAndSlide(from, from.first to from.second + 11 * density) // past the touch slop (8 dp), short of START_DP
        assertNotNull("the menu – ${state()}", device.wait(Until.findObject(By.text(Txt.s(Res.string.common_delete))), 5_000))
        assertEquals("nothing moved", before, points())
    }

    @Test fun aRoundTripStaysClosedWhenItsStartIsMoved() {
        startPlanWithTwoPoints()
        val (w, h) = mapSize()
        hold(w * 0.5f, h * 0.30f)
        waitUntil("third point") { waypointCount() == 3 }
        scenario.onActivity { vm(it).planEdit.roundTrip() }
        waitUntil("round trip") { read { it.isRoundTrip() } }
        settle()
        val before = points()
        val from = waypointOnScreen(0)
        holdAndSlide(from, from.first + 20 * density to from.second + 90 * density)
        waitUntil("the start moved", onTimeout = { state() }) { points().first() != before.first() }
        assertEquals("start and end move together", points().first(), points().last())
        settle()
        assertTrue("still a round trip", read { it.isRoundTrip() })
        assertEquals(before.size, points().size)

        // slow frames: the map's long press comes before the ring is full – the point still belongs to the finger
        val again = points()
        val at = waypointOnScreen(0)
        withSlowFrames(150) { holdAndSlide(at, at.first + 20 * density to at.second + 90 * density) }
        waitUntil("the start moved with slow frames", onTimeout = { state() }) { points().first() != again.first() }
        assertEquals("start and end move together", points().first(), points().last())
        assertFalse("no menu", menuOpen())
    }
}
