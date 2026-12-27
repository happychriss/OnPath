package com.onpath.app.e2e

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import com.onpath.app.cells.CellId
import com.onpath.app.cells.CellManifest
import com.onpath.app.cells.CellStore
import com.onpath.app.data.FollowFile
import com.onpath.app.data.TourDb
import com.onpath.app.data.TourKind
import com.onpath.app.data.TourPlan
import com.onpath.app.domain.AppMode
import com.onpath.app.gpx.GpxWaypoint
import com.onpath.app.gpx.TrackPoint
import com.onpath.app.map.MapController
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
 * The same running tour also shows that a map loaded on the way changes only the picture.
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

    /**
     * A map area that was missing is loaded while the tour runs (Chriss 2026-12-27): the map takes it by itself, and the tour loses
     * nothing – every position is in the track, the guidance goes on along its line, the camera still follows, the line is drawn.
     */
    @Test fun aMapThatComesDuringTheTourChangesOnlyThePicture() {
        continued(withPlan = true)
        waitUntil("the camera follows", 10_000) { read { it.map.followMe } }
        var lat = line[3].lat
        fun walk(steps: Int) = repeat(steps) { lat += 0.0001; gpsAt(lat, MERAN_LON); pause(1_100, "one position a second, as on a tour (11 m: faster is a GPS jump)") }
        fun track() = RecordingService.state.value!!.track.sumOf { it.size }
        walk(6)
        waitUntil("the walk is recorded and guided", 20_000) { track() >= 6 && RecordingService.state.value?.nav?.shownAlongM != null }
        val before = RecordingService.state.value!!; val points = track(); val old = read { it.dataFiles.mapDir() }
        var firstStyle: Any? = null
        onMap { firstStyle = it.style }

        // the area is joined as the map store does it, then the map is asked to show it – while the walk goes on
        val dir = File(ctx.cacheDir, "e2e-area").apply { deleteRecursively(); mkdirs() }
        listOf("base.pmtiles", "terrain.pmtiles").forEach { File(dataDir, it).copyTo(File(dir, it)) }
        val cell = CellId.at(MERAN_LAT, MERAN_LON)!!
        val files = dir.listFiles()!!.map { CellManifest.File(it.name, it.length(), "0".repeat(64), "x") }
        CellStore(dataDir).apply(listOf(CellStore.Download(CellManifest(cell, 2, "e2e", null, null, files, files.sumOf { it.size }, "{}"), dir)))
        assertTrue("a new map store", read { it.dataFiles.mapDir() } != old)
        scenario.onActivity { vm(it).reloadMapStyleForTest() }
        walk(10)
        waitUntil("the new map is shown", 30_000, onTimeout = { shot("tour-map-not-switched"); "" }) {
            var now: Any? = null; onMap { m -> now = m.style?.takeIf { s -> s.isFullyLoaded } }
            now != null && now !== firstStyle
        }
        waitUntil("every position of the walk is recorded", 20_000, onTimeout = { "$points points before, ${track()} now, walked to $lat" }) { track() >= points + 10 }
        val after = RecordingService.state.value!!
        assertEquals("the same tour, in one piece", before.tourId to before.track.size, after.tourId to after.track.size)
        assertEquals("the same guidance", before.nav!!.session!!.name, after.nav?.session?.name)
        assertTrue("it went on along the line: ${before.nav!!.shownAlongM} → ${after.nav!!.shownAlongM}", after.nav!!.shownAlongM!! > before.nav!!.shownAlongM!! + 60)
        assertTrue("still in Navigate, still following", read { it.tourSession.mode == AppMode.NAVIGATE && it.map.followMe })
        waitUntil("the camera is at the position", 15_000) {
            var off = 9.9; onMap { m -> off = kotlin.math.abs(m.cameraPosition.target!!.latitude - lat) }
            off < 0.0005
        }
        var drawn = 0
        waitUntil("the line is on the new map", 15_000) {
            onMap { m -> drawn = m.queryRenderedFeatures(android.graphics.RectF(0f, 0f, 10_000f, 10_000f), MapController.SRC_GPX).size }
            drawn > 0
        }
        shot("tour_map_came")
    }

    private fun <T> read(block: (com.onpath.app.ui.AppViewModel) -> T): T {
        var r: T? = null
        scenario.onActivity { r = block(vm(it)) }
        @Suppress("UNCHECKED_CAST")
        return r as T
    }
}
