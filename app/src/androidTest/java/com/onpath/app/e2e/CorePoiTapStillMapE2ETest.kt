package com.onpath.app.e2e

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * CORE FEATURE C19, owner 2026-11-21 (0.18.6): after a pan with a real finger the map stands still (no repaint at
 * all); a tap on the drawn POI symbol at its NEW place must still show the details – the list of shown POIs is read
 * once after every camera stop, also when the map's idle comes before the camera's idle. A press the list misses still
 * finds the symbol by asking the map, so this test checks the list itself: that path must not have run (its field-log line).
 */
class CorePoiTapStillMapE2ETest : E2EBase() {
    @Before fun setUp() {
        launch(extraData = { dir -> java.io.File(dir, "pois.geojson").writeText(CorePoiTapE2ETest.POIS) })
    }

    @Test fun tapOnADrawnPoiSymbolAfterARealPanOnAStillMap() {
        val s = drawnPoiSymbol(CorePoiTapE2ETest.POI_ID, CorePoiTapE2ETest.POI_LAT, CorePoiTapE2ETest.POI_LON, CorePoiTapE2ETest.ICON_LAYER)
        val dp = android.content.res.Resources.getSystem().displayMetrics.density
        val y = s.second.toInt() + 250
        val x0 = s.first.toInt() - (90 * dp).toInt()
        val glide = glideDp(500f, y)
        assertTrue("the map glides on after the finger leaves it at 500 dp/s ($glide dp)", glide >= 40f)
        com.onpath.app.debug.Problems.clear()
        var taps = 0
        for (i in 1..8) { // pans over cached tiles, slow and fast, with their glide; each ends on a map that stands still
            val (steps, dx) = if (i % 2 == 0) 8 to (45 * dp).toInt() else 30 to (90 * dp).toInt()
            // the symbol starts near the left edge, so that it is still on the screen after the pan and its glide
            val from = mapSize().first * 0.2f - symbolOnScreen().first
            onMap { it.scrollBy(from, 0f) }
            pause(500, "the camera set")
            android.util.Log.i("OnPathE2E", "TEST swipe $i steps $steps")
            device.swipe(x0, y, x0 + dx, y, steps)
            pause(2_500, "the map stands still after the pan, nothing repaints it")
            val p = symbolOnScreen()
            if (p.first < mapSize().first * 0.1f || p.first > mapSize().first * 0.9f) continue // flung to the edge: no finger there
            // a button over the map takes the finger there, not the map (the map controls on the right edge)
            val over = controlOver(p)
            if (over != null) { android.util.Log.i("OnPathE2E", "TEST no tap at $p: under the control $over"); continue }
            android.util.Log.i("OnPathE2E", "TEST tap at $p")
            taps++
            press(p.first, p.second, 60)
            waitUntil("swipe $i: the POI details after a tap on the symbol at ${p.first.toInt()}, ${p.second.toInt()}", 6_000) { poiId() == CorePoiTapE2ETest.POI_ID }
            assertFalse("swipe $i: the list of shown POIs had the symbol – ${listMissed()}", listMissed().isNotEmpty())
            org.junit.Assert.assertNotNull("swipe $i: the sheet is up before Back",
                findFresh(androidx.test.uiautomator.By.text(CorePoiTapE2ETest.POI_NAME), 5_000))
            device.pressBack()
            waitUntil("swipe $i: the details closed", 5_000) { poiId() == null }
        }
        assertTrue("most of the pans ended in a real tap on the symbol, not under a control ($taps of 8)", taps >= 5)
        val gentle = zoomsOnBy(300f, y, "gentle")
        val fast = zoomsOnBy(800f, y, "fast")
        assertTrue("the map zooms on a little after a gentle pinch ($gentle levels)", gentle in 0.05..0.35)
        assertTrue("a faster pinch zooms on further, never above one level (gentle $gentle, fast $fast)", fast > gentle + 0.1 && fast <= 1.01)
    }

    /** The small clickable control (button) over the screen point [p], or null when the finger reaches the map there. */
    private fun controlOver(p: Pair<Float, Float>): String? {
        val w = mapSize().first
        return device.findObjects(androidx.test.uiautomator.By.clickable(true)).firstOrNull { o ->
            val b = o.visibleBounds
            b.width() < w / 2 && b.contains(p.first.toInt(), p.second.toInt())
        }?.let { "${it.className} ${it.contentDescription ?: it.text} ${it.visibleBounds}" }
    }

    /** The field log's lines of a press that found a drawn POI missing from the list. */
    private fun listMissed(): List<String> = (com.onpath.app.debug.Problems.events().map { it.message } +
        com.onpath.app.debug.Problems.snapshot().map { it.message }).filter { it.startsWith(com.onpath.app.poi.PoiHit.LIST_MISSED) }

    /** How far the map moves on (dp) after a finger leaves it at [dpPerS]; the events carry their own times, so a slow emulator swipes as fast. */
    private fun glideDp(dpPerS: Float, screenY: Int): Float {
        val dp = android.content.res.Resources.getSystem().displayMetrics.density
        var atLift = 0f
        fun x(m: org.maplibre.android.maps.MapLibreMap) =
            m.projection.toScreenLocation(org.maplibre.android.geometry.LatLng(CorePoiTapE2ETest.POI_LAT, CorePoiTapE2ETest.POI_LON)).x
        scenario.onActivity { a ->
            val mv = mapView(a)!!
            val y = screenY - IntArray(2).also { mv.getLocationOnScreen(it) }[1].toFloat()
            val t0 = android.os.SystemClock.uptimeMillis() - 200
            fun send(action: Int, ms: Long) = android.view.MotionEvent.obtain(t0, t0 + ms, action, mv.width * 0.3f + dpPerS * dp * ms / 1000f, y, 0)
                .let { mv.dispatchTouchEvent(it); it.recycle() }
            send(android.view.MotionEvent.ACTION_DOWN, 0)
            for (ms in 10L..190L step 10) send(android.view.MotionEvent.ACTION_MOVE, ms)
            send(android.view.MotionEvent.ACTION_UP, 200)
            mv.getMapAsync { atLift = x(it) }
        }
        pause(2_500, "the glide is over")
        var end = 0f
        onMap { end = x(it) }
        return (end - atLift) / dp
    }

    /** Two fingers spread and leave the map at [endDpPerS]: the levels it zooms on by; the spot between them stays. */
    private fun zoomsOnBy(endDpPerS: Float, screenY: Int, name: String): Double {
        val dp = android.content.res.Resources.getSystem().displayMetrics.density
        onMap { it.moveCamera(org.maplibre.android.camera.CameraUpdateFactory.zoomTo(14.0)) } // room up to the largest zoom
        var atLift = 0.0; var end = 0.0; var spot = org.maplibre.android.geometry.LatLng(); var off = 0.0
        var mid = android.graphics.PointF()
        scenario.onActivity { a ->
            val mv = mapView(a)!!
            mid = android.graphics.PointF(mv.width * 0.45f, screenY - IntArray(2).also { mv.getLocationOnScreen(it) }[1].toFloat())
            val t0 = android.os.SystemClock.uptimeMillis() - 260
            val ids = Array(2) { i -> android.view.MotionEvent.PointerProperties().apply { id = i; toolType = android.view.MotionEvent.TOOL_TYPE_FINGER } }
            fun send(action: Int, ms: Long, fingers: Int = 2) {
                // the fingers' distance: 800 dp/s for 0.1 s (MapLibre takes no slower start for a pinch), then the wanted speed
                val half = (120 + 0.8f * minOf(ms, 100) + endDpPerS / 1000 * maxOf(ms - 100, 0)) / 2 * dp
                val at = Array(2) { i -> android.view.MotionEvent.PointerCoords().apply { x = mid.x + (if (i == 0) -half else half); y = mid.y; pressure = 1f; size = 1f } }
                android.view.MotionEvent.obtain(t0, t0 + ms, action, fingers, ids, at, 0, 0, 1f, 1f, 0, 0, android.view.InputDevice.SOURCE_TOUCHSCREEN, 0)
                    .let { mv.dispatchTouchEvent(it); it.recycle() }
            }
            val second = 1 shl android.view.MotionEvent.ACTION_POINTER_INDEX_SHIFT
            send(android.view.MotionEvent.ACTION_DOWN, 0, 1)
            send(android.view.MotionEvent.ACTION_POINTER_DOWN or second, 0)
            for (ms in 10L..250L step 10) send(android.view.MotionEvent.ACTION_MOVE, ms)
            send(android.view.MotionEvent.ACTION_POINTER_UP or second, 255)
            send(android.view.MotionEvent.ACTION_UP, 260, 1)
            mv.getMapAsync { atLift = it.zoom; spot = it.projection.fromScreenLocation(mid) }
        }
        pause(1_500, "the zoom after the pinch is over")
        onMap { m -> end = m.zoom; m.projection.toScreenLocation(spot).let { off = kotlin.math.hypot(it.x - mid.x, it.y - mid.y) / dp.toDouble() } }
        android.util.Log.i("OnPathE2E", "TEST $name pinch: zoom $atLift at the lift, $end after, spot off by $off dp")
        assertTrue("$name pinch: the spot between the fingers stays under them ($off dp off)", off < 6)
        return end - atLift
    }

    private fun symbolOnScreen(): Pair<Float, Float> {
        var r = 0f to 0f
        scenario.onActivity { a ->
            val mv = mapView(a)!!
            val loc = IntArray(2).also { mv.getLocationOnScreen(it) }
            mv.getMapAsync { m ->
                m.projection.toScreenLocation(org.maplibre.android.geometry.LatLng(CorePoiTapE2ETest.POI_LAT, CorePoiTapE2ETest.POI_LON))
                    .let { r = (loc[0] + it.x) to (loc[1] + it.y) }
            }
        }
        pause(200, "the projection is read on the main thread")
        return r
    }

    private fun poiId(): String? { var v: String? = null; scenario.onActivity { v = vm(it).selectedPoi?.id }; return v }
}
