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

    @Test fun pans() {
        val snaps = androidx.test.platform.app.InstrumentationRegistry.getArguments().getString("snaps") != "0"; val busy = (androidx.test.platform.app.InstrumentationRegistry.getArguments().getString("busy") ?: "0").toInt(); val loops = (androidx.test.platform.app.InstrumentationRegistry.getArguments().getString("loops") ?: "50").toInt()
        startPlanWithTwoPoints(); pause(1500, "x")
        var me = GeoPoint(0.0, 0.0); scenario.onActivity { me = vm(it).plan.points[0] }
        val at = GeoPoint(me.lat + 0.02, me.lon)
        showOnMap(at, at)
        val touring = androidx.test.platform.app.InstrumentationRegistry.getArguments().getString("tour") != "0"
        if (touring) {
            scenario.onActivity { vm(it).tourSession.startNavigation(force = true) }
            waitUntil("nav", 30_000) { var r = false; scenario.onActivity { r = vm(it).recState.value != null }; r }
            gpsAt(me.lat, me.lon); pause(3_000, "nav")
        }
        val go = java.util.concurrent.atomic.AtomicBoolean(true)
        repeat(busy) { Thread { var x = 0L; while (go.get()) { x++ } }.apply { isDaemon = true; start() } }
        val started = AtomicInteger(); val finished = AtomicInteger(); val snapN = AtomicInteger()
        lateinit var mv: MapView
        scenario.onActivity { a -> mv = mapView(a)!!
            mv.addOnWillStartRenderingFrameListener { started.incrementAndGet() }
            mv.addOnDidFinishRenderingFrameListener { _, _, _ -> finished.incrementAndGet() } }
        val ctx = androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().targetContext
        val style = """{"version":8,"sources":{},"layers":[{"id":"b","type":"background","paint":{"background-color":"#ddd"}}]}"""
        val snapper = Thread { while (go.get() && snaps) { val r = kotlinx.coroutines.runBlocking { com.onpath.app.map.RouteSnapshot.make(ctx, style,
            listOf(listOf(me, at)), android.graphics.Color.BLUE, 1080, 1200, 40, 2.6f) }; if (r != null) snapN.incrementAndGet() } }.apply { isDaemon = true; start() }
        var stalls = 0
        for (n in 1..loops) {
            val ll = org.maplibre.android.geometry.LatLng(at.lat, at.lon)
            fun y(): Float { var v = 0f; onMap { m -> v = m.projection.toScreenLocation(ll).y }; return v }
            fun rest(ms: Long): Float { var last = y(); var since = SystemClock.elapsedRealtime(); val t0 = since
                while (SystemClock.elapsedRealtime() - t0 < 4000) { Thread.sleep(40); val v = y(); if (v != last) { last = v; since = SystemClock.elapsedRealtime() }
                    if (SystemClock.elapsedRealtime() - since > ms) break }; return last }
            if (touring) {
                scenario.onActivity { vm(it).tourSession.mode = com.onpath.app.domain.AppMode.NAVIGATE; vm(it).map.followMe = true }
                pause(1_200, "nav"); scenario.onActivity { vm(it).tourSession.switchToPlan() }
                waitUntil("plan", 10_000) { var p = false; scenario.onActivity { p = vm(it).tourSession.mode == com.onpath.app.domain.AppMode.PLAN }; p }
            }
            showOnMap(at, at)
            val opened = System.currentTimeMillis()
            fun bad() = com.onpath.app.debug.Problems.snapshot().filter { it.message.contains("std::bad_alloc") }.sumOf { it.count }
            val b0 = bad(); val y0 = y(); val s0 = started.get(); val f0 = finished.get()
            val away = com.onpath.app.search.Place("e2e:away$n", "Away place", "place", at.lat, at.lon, sub = "village")
            scenario.onActivity { vm(it).searchFlow.searchMark = away; vm(it).placeMenus.openPinMenu() }
            Thread.sleep(500); val y1 = rest(1200)
            val move = com.onpath.app.debug.Problems.events().firstOrNull { it.time >= opened && it.message.startsWith("Found place menu: ") }?.message
                ?.let { Regex("map moved (-?\\d+) px").find(it)?.groupValues?.get(1)?.toFloat() ?: 0f } ?: -9999f
            val bad = kotlin.math.abs(y1 - y0 - move) >= 3f
            if (bad) stalls++
            onMap { it.triggerRepaint() }; Thread.sleep(700)
            Log.i("PROBE", "${if (bad) "STALL" else "fine"} $n wanted $move from $y0 to $y1 (${y1 - y0}) frames ${started.get() - s0}/${finished.get() - f0} bad_alloc ${bad() - b0} of ${bad()} snaps ${snapN.get()}; after repaint ${y()}")
            scenario.onActivity { vm(it).placeMenus.poiMenu = null; vm(it).searchFlow.searchMark = null }
        }
        go.set(false)
        Log.i("PROBE", "RESULT stalls $stalls of $loops snaps ${snapN.get()} busy $busy")
        if (touring) scenario.onActivity { vm(it).tourEnd.endTourAndDelete() }
    }
}
