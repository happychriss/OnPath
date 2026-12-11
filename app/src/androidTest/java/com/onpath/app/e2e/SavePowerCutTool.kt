package com.onpath.app.e2e

import android.os.Bundle
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.onpath.app.data.TourDb
import com.onpath.app.recording.RecordingService
import com.onpath.app.routing.Activity
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.concurrent.thread

/**
 * The two halves of tools/test/save_then_poweroff.sh (field bug 2026-12-11: a tour saved 12 s before a power cut came
 * back "active" with the ride it had been saved without). [recordAndSave] records a short bike tour on a fake GPS walk
 * and ends it the app's way (End tour); it reports the saved tour (id, state, distance, points) as instrumentation
 * status lines `powercut_*`. The script then cuts the emulator's power (`adb emu kill`), boots it, and runs [checkSaved]
 * with those values: the tour must be there exactly as saved.
 * Skipped unless the run asks for it with `-e onpathTool 1` (the script does): the E2E workflow runs every class here.
 */
@RunWith(AndroidJUnit4::class)
class SavePowerCutTool : E2EBase() {
    @Volatile private var walking = true
    @Volatile private var lat = MERAN_LAT
    @Volatile private var lon = MERAN_LON
    private val args get() = InstrumentationRegistry.getArguments()
    private val ctx get() = InstrumentationRegistry.getInstrumentation().targetContext

    private fun tool() = org.junit.Assume.assumeTrue("a tool, not a test: only with -e onpathTool 1", args.getString("onpathTool") == "1")
    private fun sh(cmd: String) = device.executeShellCommand(cmd)
    private fun fix() { for (p in PROVIDERS) sh("cmd location providers set-test-provider-location $p --location $lat,$lon --accuracy 4") }

    @After fun stopWalk() {
        walking = false
        if (launched) for (p in PROVIDERS) sh("cmd location providers remove-test-provider $p")
    }

    @Test fun recordAndSave() {
        tool()
        sh("appops set com.android.shell android:mock_location allow")
        for (p in PROVIDERS) { sh("cmd location providers add-test-provider $p"); sh("cmd location providers set-test-provider-enabled $p true") }
        fix()
        launch()
        // a cyclist: a fix every 0.5 s, ~3.5 m/s north-east
        thread(isDaemon = true) { while (walking) { lat += 0.000018; lon += 0.000018; fix(); e2ePause(500, "walker thread: a fix every 0.5 s") } }
        waitUntil("GPS fix in the app", 20_000) { var ok = false; scenario.onActivity { ok = vm(it).tracker.location.value != null }; ok }
        scenario.onActivity {
            RecordingService.send(ctx, RecordingService.ACTION_START) {
                putExtra(RecordingService.EXTRA_ACTIVITY, Activity.BIKE_TOURING.name)
                putExtra(RecordingService.EXTRA_SAC, 2)
            }
        }
        waitUntil("the tour records", 15_000) { RecordingService.state.value != null }
        val tourId = RecordingService.state.value!!.tourId
        waitUntil("the tour is 250 m long", 180_000, { "at ${RecordingService.state.value?.distanceM} m" }) {
            (RecordingService.state.value?.distanceM ?: 0.0) > 250.0
        }
        walking = false
        scenario.onActivity { vm(it).tourEnd.endTour() }
        val db = TourDb.get(ctx)
        waitUntil("the tour is saved", 20_000, { "state ${db.getTour(tourId)?.state}" }) { RecordingService.state.value == null && db.getTour(tourId)?.state == "done" }
        val t = db.getTour(tourId)!!
        val points = db.pointAccuracies(tourId).size
        InstrumentationRegistry.getInstrumentation().sendStatus(0, Bundle().apply {
            putString("powercut_id", tourId.toString()); putString("powercut_state", t.state)
            putString("powercut_distance", "%.1f".format(java.util.Locale.ROOT, t.distanceM)); putString("powercut_points", points.toString())
        })
    }

    @Test fun checkSaved() {
        tool()
        val id = args.getString("powercut_id")!!.toLong()
        val t = TourDb.get(ctx).getTour(id)
        assertNotNull("tour $id is there after the power cut", t)
        val points = TourDb.get(ctx).pointAccuracies(id).size
        val dist = "%.1f".format(java.util.Locale.ROOT, t!!.distanceM)
        InstrumentationRegistry.getInstrumentation().sendStatus(0, Bundle().apply {
            putString("powercut_after", "state=${t.state} distance=$dist points=$points")
        })
        assertEquals("state after the power cut", args.getString("powercut_state"), t.state)
        assertEquals("distance after the power cut", args.getString("powercut_distance"), dist)
        assertEquals("points after the power cut", args.getString("powercut_points"), points.toString())
    }

    private companion object { val PROVIDERS = listOf("gps", "network") }
}
