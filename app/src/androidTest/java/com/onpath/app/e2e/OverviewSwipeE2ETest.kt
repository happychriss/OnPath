package com.onpath.app.e2e

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import com.onpath.app.data.TourDb
import com.onpath.app.data.TourKind
import com.onpath.app.gpx.GpxWaypoint
import com.onpath.app.gpx.TrackPoint
import com.onpath.strings.Res
import com.onpath.strings.Txt
import com.onpath.strings.plan_bar_go
import com.onpath.strings.routes_overview_position
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.math.cos
import kotlin.math.sin

/**
 * Swiping through My routes' large overviews (owner 2026-11-15): a row tap opens the overview with „1 of 3“, a swipe
 * shows the next tour („2 of 3“), and the overview's map picture is kept on the phone (files/overviews/<uuid>.webp) – a
 * second opening shows the stored one, nothing is drawn again.
 */
@RunWith(AndroidJUnit4::class)
class OverviewSwipeE2ETest : E2EBase() {
    @Before fun setUp() = launch()

    /** „n von <any>“: in a full run other tests' tours share the list, so the total is not always 3 (seen 2026-11-19). */
    private fun position(n: Int): java.util.regex.Pattern =
        java.util.regex.Pattern.compile(java.util.regex.Pattern.quote(Txt.s(Res.string.routes_overview_position, n, 987654))
            .replace("987654", "\\E\\d+\\Q"))

    @Test fun swipesThroughTheListAndKeepsThePictures() {
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        val db = TourDb.get(ctx)
        val uuids = (1..3).map { n ->
            val line = (0..120).map { i ->
                val a = i / 120.0 * 1.8 * Math.PI
                TrackPoint(MERAN_LAT + 0.01 * n * sin(a), MERAN_LON + 0.014 * cos(a + n), 400.0 + i)
            }
            val id = db.insertTour(TourKind.PLANNED, "Swipe $n", "HIKE", 2, 5_000.0 * n, 200.0, 200.0, 3600.0, listOf(line),
                listOf(GpxWaypoint(line.first().lat, line.first().lon, null), GpxWaypoint(line.last().lat, line.last().lon, null)))
            db.getTour(id)!!.uuid
        }
        // the last overview opened was that of a list of one, without page dots: its picture was higher. The background starts with
        // that size before the row is tapped (GitHub 2026-12-27: such a picture was stored and drawn anew at the second opening)
        lateinit var pics: com.onpath.app.map.OverviewPictures
        scenario.onActivity { pics = vm(it).pictures.overviewPictures }
        pics.setSize(device.displayWidth - 84, device.displayHeight - 950, 63)
        val old = pics.size()
        scenario.onActivity { vm(it).routesGo.openRoutes() }
        // newest first: „Swipe 3“ is the first row
        val row = findFresh(By.text("Swipe 3"), 15_000)
        assertNotNull("the newest row", row)
        row!!.click()
        assertNotNull("the pill on the first page", findFresh(By.text(position(1)), 10_000))
        val file = pics.file(uuids[2])
        fun size() = pics.size()!!.let { (w, h) -> " ${w}x$h " }
        waitUntil("the first overview's picture stored", 60_000, { "${pics.meta(uuids[2])?.key}, wanted ${size()}, before $old" }) {
            pics.size() != old && file.length() > 0 && size() in pics.meta(uuids[2])?.key.orEmpty()
        }
        // the key file is written only when a picture is made (a stored one read marks just the picture as used)
        val keyFile = java.io.File(file.parentFile, "${uuids[2]}.key")
        val made = keyFile.lastModified()
        shot("overview-1")
        // swipe left: the next tour
        val (w, h) = device.displayWidth to device.displayHeight
        device.swipe((w * 0.85).toInt(), (h * 0.45).toInt(), (w * 0.15).toInt(), (h * 0.45).toInt(), 20)
        assertNotNull("the pill on the second page", findFresh(By.text(position(2)), 10_000))
        assertNotNull("the second tour's name", findFresh(By.text("Swipe 2"), 5_000))
        shot("overview-2")
        // back to the list, open the first again: the stored picture, not a new one
        device.pressBack()
        val again = findFresh(By.text("Swipe 3"), 10_000)
        assertNotNull("the list again", again)
        // the background makes these pictures too, beside the opened overview's own: whoever is second keeps the stored one
        waitUntil("the background is done with the first tour", 60_000) { pics.usage().keys.containsAll(uuids) }
        again!!.click()
        assertNotNull(findFresh(By.text(position(1)), 10_000))
        pause(3_000, "the map picture")
        shot("overview-1-again")
        assertEquals("the stored picture is shown again, not drawn anew", made, keyFile.lastModified())
    }

    /**
     * The search's keyboard goes when a row opens its overview or its day sheet (emulator round 0.18.18, 2026-12-04): it stayed
     * over the foot, „Let’s go“ took no tap before Back had closed it. The words typed stay for the list behind.
     */
    @Test fun theSearchKeyboardGoesWhenARowOpens() {
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        // the emulator has a hardware keyboard: Android shows its own one only when asked to
        val before = device.executeShellCommand("settings get secure show_ime_with_hard_keyboard").trim()
        device.executeShellCommand("settings put secure show_ime_with_hard_keyboard 1")
        try {
            val line = (0..40).map { i -> TrackPoint(MERAN_LAT + 0.0002 * i, MERAN_LON + 0.0003 * i, 400.0 + i) }
            TourDb.get(ctx).insertTour(TourKind.PLANNED, "Keyboardtour", "HIKE", 2, 1_200.0, 40.0, 0.0, 1200.0, listOf(line),
                listOf(GpxWaypoint(line.first().lat, line.first().lon, null), GpxWaypoint(line.last().lat, line.last().lon, null)))
            scenario.onActivity { vm(it).routesGo.openRoutes() }
            val field = findFresh(By.clazz("android.widget.EditText"), 15_000)
            assertNotNull("the search box", field)
            field!!.click()
            waitUntil("the keyboard is up", 15_000) { keyboardUp() }
            device.executeShellCommand("input text Keyboardt")
            waitUntil("the words typed", 5_000) { read { it.routes.query } == "Keyboardt" }
            val row = findFresh(By.text("Keyboardtour"), 10_000)
            assertNotNull("the row found", row)
            row!!.click()
            pause(2_000, "the overview is drawn, the keyboard had the time to go")
            shot("keyboard-overview")
            assertTrue("the keyboard goes when the overview opens", !keyboardUp())
            assertEquals("the words typed stay", "Keyboardt", read { it.routes.query })
            clickText(Txt.s(Res.string.plan_bar_go))
            waitUntil("„Let’s go“ takes the first tap", 10_000) { read { !it.routes.open } }
        } finally {
            device.executeShellCommand(if (before == "null") "settings delete secure show_ime_with_hard_keyboard"
                else "settings put secure show_ime_with_hard_keyboard $before")
        }
    }

    private fun <T> read(f: (com.onpath.app.ui.AppViewModel) -> T): T { var r: T? = null; scenario.onActivity { r = f(vm(it)) }; @Suppress("UNCHECKED_CAST") return r as T }

    private fun keyboardUp(): Boolean {
        var up = false
        scenario.onActivity { a ->
            up = androidx.core.view.ViewCompat.getRootWindowInsets(a.window.decorView)
                ?.isVisible(androidx.core.view.WindowInsetsCompat.Type.ime()) == true
        }
        return up
    }
}
