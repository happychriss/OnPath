package com.onpath.app.e2e

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import com.onpath.app.data.FollowFile
import com.onpath.app.data.TourDb
import com.onpath.app.data.TourKind
import com.onpath.app.data.TourPlan
import com.onpath.app.domain.AppMode
import com.onpath.app.gpx.GpxWaypoint
import com.onpath.app.gpx.TrackPoint
import com.onpath.app.navigation.NavSession
import com.onpath.app.recording.RecordingService
import com.onpath.strings.Res
import com.onpath.strings.Txt
import com.onpath.strings.nav_just_record
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * The phone went off in the moment after the navigation was written and its file is gone (captain 2026-12-14): the tour goes on
 * with guidance built from the saved plan – or, without one, recording on with „Ohne Route weiter“ on the card, never in silence.
 * The trip file is the one of the start before (another boot count), as `RecordingService` writes it.
 */
@RunWith(AndroidJUnit4::class)
class FollowLostE2ETest : E2EBase() {
    private val ctx get() = InstrumentationRegistry.getInstrumentation().targetContext
    private var tourId = -1L
    private val line = (0..40).map { TrackPoint(MERAN_LAT + it * 0.0005, MERAN_LON, 300.0) }

    @After fun cleanTour() {
        if (tourId < 0) return
        runCatching { RecordingService.send(ctx, RecordingService.ACTION_STOP) }
        runCatching { waitUntil("the recording ends", 10_000) { RecordingService.state.value == null } }
        runCatching { TourDb.get(ctx).deleteTour(tourId) }
    }

    private fun continued(withPlan: Boolean) {
        launch(beforeLaunch = {
            val db = TourDb.get(ctx)
            tourId = db.insertTour(TourKind.RECORDED, "Interrupted", "HIKE", 2, 100.0, 0.0, 0.0, 90.0, listOf(line.take(3)), state = "active")
            if (withPlan) db.setTourPlan(tourId, TourPlan("Höhenweg", "HIKE", 2,
                listOf(GpxWaypoint(line.first().lat, line.first().lon, "Start"), GpxWaypoint(line.last().lat, line.last().lon, "Hütte")),
                line = line, distanceM = 2200.0))
            File(ctx.filesDir, NavSession.FILE).delete(); File(ctx.filesDir, FollowFile.NAME).delete()
            File(ctx.filesDir, RecordingService.TRIP_FILE).writeText("{\"tour\":$tourId,\"boot\":0,\"follows\":{\"kind\":\"PLAN\"," +
                "\"name\":\"Höhenweg\",\"points\":41,\"token\":5,\"reached\":true,\"visited\":[0]}}")
        })
        waitUntil("the interrupted tour is asked about", 15_000) { read { it.tour.unfinished?.id == tourId } }
        scenario.onActivity { a -> vm(a).tourEnd.continueRecording(vm(a).tour.unfinished!!) }
        waitUntil("the recording continues in Navigate", 20_000) {
            RecordingService.state.value?.tourId == tourId && read { it.tourSession.mode == AppMode.NAVIGATE }
        }
    }

    @Test fun planSaved_guidanceGoesOn() {
        continued(withPlan = true)
        val st = RecordingService.state.value!!
        assertEquals("the saved plan is navigated", "Höhenweg", st.nav?.session?.name)
        assertEquals(setOf(0), st.nav!!.session!!.visited); assertTrue(st.nav!!.session!!.reached)
        waitUntil("the app follows it too", 10_000) { read { it.tourFollow.followName == "Höhenweg" && it.tourFollow.followLine?.size == 41 } }
        assertTrue("written again", File(ctx.filesDir, NavSession.FILE).length() > 0 && File(ctx.filesDir, FollowFile.NAME).length() > 0)
        assertTrue("nothing about a lost route", findFresh(By.text(Txt.s(Res.string.nav_just_record)), 1_000) == null)
    }

    @Test fun nothingSaved_recordsOnAndSaysSo() {
        continued(withPlan = false)
        assertNull(RecordingService.state.value!!.nav)
        assertNotNull("the card says it goes on without the route", findFresh(By.text(Txt.s(Res.string.nav_just_record)), 10_000))
        shot("follow_lost")
    }

    private fun <T> read(block: (com.onpath.app.ui.AppViewModel) -> T): T {
        var r: T? = null
        scenario.onActivity { r = block(vm(it)) }
        @Suppress("UNCHECKED_CAST")
        return r as T
    }
}
