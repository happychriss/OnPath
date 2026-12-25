package com.onpath.app.e2e

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.onpath.app.debug.Problems
import com.onpath.app.routing.GeoPoint
import com.onpath.app.ui.UiEvent
import org.junit.Test
import org.junit.runner.RunWith

/** Helper branch only: far flights, in turn with and without the detailed layers stepping back; MapLibre's bad_alloc counted per kind. */
@RunWith(AndroidJUnit4::class)
class FlightStress : E2EBase() {
    private fun hits() = Problems.snapshot().count { "bad_alloc" in it.message }
    @Test fun stress() {
        device.executeShellCommand("settings put global animator_duration_scale 1")
        launch()
        pause(8_000, "start")
        android.util.Log.i("PROBE", "start hits=${hits()} animators=${android.animation.ValueAnimator.areAnimatorsEnabled()}")
        val plainFirst = androidx.test.platform.app.InstrumentationRegistry.getArguments().getString("plainFirst") == "true"
        val places = listOf(GeoPoint(27.26, 33.81), GeoPoint(46.67, 11.16))
        val n = intArrayOf(0, 0); var hidden = 0
        repeat(30) { i ->
            val off = ((i / 2) % 2 == 1) != plainFirst // both ways of each kind
            com.onpath.app.map.SoftDetail.off = off
            val before = hits()
            android.util.Log.i("PROBE", "flight $i ${if (off) "PLAIN" else "HIDE"} begins")
            scenario.onActivity { vm(it).events.add(UiEvent.CenterOn(places[i % 2], 14.0)) }
            var away = false
            val end = android.os.SystemClock.uptimeMillis() + 7_000
            while (android.os.SystemClock.uptimeMillis() < end) { onMap { m -> if ((m.style?.getLayer("road-motorway")?.minZoom ?: 0f) > 20f) away = true }; pause(200, "flight") }
            if (away) hidden++
            n[if (off) 1 else 0] += hits() - before
            android.util.Log.i("PROBE", "flight $i ends away=$away new=${hits() - before}")
        }
        android.util.Log.i("PROBE", "RESULT hide=${n[0]} plain=${n[1]} hiddenFlights=$hidden total=${hits()}")
    }
}
