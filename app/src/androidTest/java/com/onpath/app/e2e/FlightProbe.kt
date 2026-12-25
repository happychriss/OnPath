package com.onpath.app.e2e

import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith

/** Helper branch only: the far flight with animations on, measured on the emulator; always red, its text is the report. */
@RunWith(AndroidJUnit4::class)
class FlightProbe : E2EBase() {
    private data class S(val t: Long, val z: Double, val lat: Double, val lon: Double)
    private fun watch(ms: Long): List<S> {
        val l = mutableListOf<S>(); val t0 = System.currentTimeMillis()
        while (System.currentTimeMillis() - t0 < ms) { onMap { m -> m.cameraPosition.let { c -> l += S(System.currentTimeMillis() - t0, c.zoom, c.target!!.latitude, c.target!!.longitude) } }; pause(40, "sample") }
        return l
    }
    private fun say(l: List<S>): String {
        val e = l.last(); val still = l.indexOfLast { kotlin.math.abs(it.z - e.z) > 0.01 || kotlin.math.abs(it.lat - e.lat) > 1e-4 }
        return "low %.1f, still after %d ms, end z %.2f at %.4f,%.4f, %d samples".format(l.minOf { it.z }, l.getOrNull(still + 1)?.t ?: 0, e.z, e.lat, e.lon, l.size)
    }
    @Test fun probe() {
        device.executeShellCommand("settings put global animator_duration_scale 1")
        launch()
        pause(3_000, "start camera")
        val r = StringBuilder("REPORT animators=${android.animation.ValueAnimator.areAnimatorsEnabled()}")
        fun follow(): String { var s = ""; scenario.onActivity { s = "follow=${vm(it).map.followMe}" }; var m = -1; onMap { m = it.locationComponent.cameraMode }; return "$s mode=$m" }
        fun fly() = scenario.onActivity { vm(it).searchFlow.flyToPlace(com.onpath.app.search.Place("probe", "Hurghada", "place", 27.26, 33.81, sub = "city")) }
        fun locate() = scenario.onActivity { vm(it).map.locate() }
        fly(); r.append("\nsearch: ").append(say(watch(7_000)))
        locate(); r.append("\nlocate: ").append(say(watch(7_000))).append(" ").append(follow())
        fly(); val a = watch(900); device.click(device.displayWidth / 2, device.displayHeight / 2)
        r.append("\nsearch + finger: ").append(say(a)).append(" then ").append(say(watch(4_000)))
        fly(); watch(7_000); locate(); watch(900); device.click(device.displayWidth / 2, device.displayHeight / 2)
        r.append("\nlocate + finger: ").append(say(watch(4_000))).append(" ").append(follow())
        fail(r.toString())
    }
}
