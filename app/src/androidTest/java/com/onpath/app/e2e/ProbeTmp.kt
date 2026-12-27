package com.onpath.app.e2e
import android.graphics.PointF
import android.os.SystemClock
import android.util.Log
import com.onpath.app.routing.GeoPoint
import org.junit.Test
import org.junit.runner.RunWith
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.maps.MapView
import java.util.concurrent.atomic.AtomicInteger

@RunWith(androidx.test.ext.junit.runners.AndroidJUnit4::class)
class ProbeTmp : E2EBase() {
    @org.junit.Before fun setUp() = launch()

    @Test fun firstPans() {
        var stalls = 0; var lost = 0; val loops = 14
        for (n in 1..loops) {
            if (n > 1) { scenario.close(); launch() }
            startPlanWithTwoPoints(); pause(1000, "x")
            var me = GeoPoint(0.0, 0.0); scenario.onActivity { me = vm(it).plan.points[0] }
            val at = GeoPoint(me.lat + 0.02, me.lon); val ll = org.maplibre.android.geometry.LatLng(at.lat, at.lon)
            showOnMap(at, at)
            onMap { m -> m.locationComponent.isLocationComponentEnabled = false } // no frames of the dot: as when it stands still
            pause(1000, "rest")
            fun y(): Float { var v = 0f; onMap { m -> v = m.projection.toScreenLocation(ll).y }; return v }
            fun errs() = com.onpath.app.debug.Problems.snapshot().filter { it.message.contains("std::bad_alloc") }.sumOf { it.count }
            val started = AtomicInteger(); val finished = AtomicInteger()
            scenario.onActivity { a -> mapView(a)!!.let { mv -> mv.addOnWillStartRenderingFrameListener { started.incrementAndGet() }
                mv.addOnDidFinishRenderingFrameListener { _, _, _ -> finished.incrementAndGet() } } }
            val e0 = errs(); val y0 = y(); val opened = System.currentTimeMillis()
            scenario.onActivity { vm(it).searchFlow.searchMark = com.onpath.app.search.Place("e2e:away$n", "Away place", "place", at.lat, at.lon, sub = "village"); vm(it).placeMenus.openPinMenu() }
            Thread.sleep(5_000); val y1 = y(); val f = "${started.get()}/${finished.get()}"; val e = errs() - e0
            val move = com.onpath.app.debug.Problems.events().firstOrNull { it.time >= opened && it.message.startsWith("Found place menu: ") }?.message
                ?.let { Regex("map moved (-?\\d+) px").find(it)?.groupValues?.get(1)?.toFloat() ?: 0f } ?: -9999f
            val stall = kotlin.math.abs(y1 - y0 - move) >= 3f
            if (stall) stalls++; if (e > 0) lost++
            onMap { it.triggerRepaint() }; Thread.sleep(1200)
            Log.i("PROBE", "${if (stall) "STALL" else "fine"} $n wanted $move moved ${y1 - y0} frames $f bad_alloc $e; after a repaint ${y() - y0}")
        }
        Log.i("PROBE", "RESULT stalls $stalls of $loops, with bad_alloc $lost")
    }
}
