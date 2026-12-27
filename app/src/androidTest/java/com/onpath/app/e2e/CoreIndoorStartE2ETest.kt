package com.onpath.app.e2e

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import com.onpath.app.data.Geo
import com.onpath.app.data.TourDb
import com.onpath.app.domain.AppMode
import com.onpath.app.routing.GeoPoint
import com.onpath.app.routing.JunctionCue
import com.onpath.strings.Res
import com.onpath.strings.Txt
import com.onpath.strings.nav_far_record
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.util.regex.Pattern
import kotlin.concurrent.thread

/**
 * CORE FEATURE C5 / C4, a tour started indoors (owner): only Wi-Fi / fused fixes (±60 m), no GPS → Navigate shows the
 * amber "Wi-Fi position only – navigation waits for GPS" line on the Wi-Fi position (text since 1df252fb4, Chriss
 * 2026-12-04 „ok 1“; it read "Approximate position" before), nothing is recorded; the first GPS fix (outside, 150 m
 * away) ends it silently and the track holds GPS points only – none at the Wi-Fi position.
 */
@RunWith(AndroidJUnit4::class)
class CoreIndoorStartE2ETest : E2EBase() {
    @Volatile private var feeding = true
    @Volatile private var outside = false
    private val inLat = 46.6714
    private val inLon = 11.1700
    @Volatile private var gpsLat = 46.6714
    private val gpsLon = 11.1720 // ≈ 150 m east of the Wi-Fi position

    private fun sh(cmd: String) = device.executeShellCommand(cmd)

    @Before fun setUp() {
        sh("appops set com.android.shell android:mock_location allow")
        for (p in PROVIDERS) {
            sh("cmd location providers add-test-provider $p")
            sh("cmd location providers set-test-provider-enabled $p true")
        }
        // indoors: Wi-Fi and fused fixes every second; GPS only once "outside"
        thread(isDaemon = true) {
            while (feeding) {
                for (p in listOf("network", "fused")) sh("cmd location providers set-test-provider-location $p --location $inLat,$inLon --accuracy 60")
                if (outside) { gpsLat += 0.00001; sh("cmd location providers set-test-provider-location gps --location $gpsLat,$gpsLon --accuracy 4") }
                pause(1_000, "feeder thread: one fake fix per second")
            }
        }
        launch() // its one GPS fix (start area) goes stale after 30 s: then the Wi-Fi position stands in
        waitUntil("Wi-Fi position in the app", 60_000) {
            var ok = false; scenario.onActivity { ok = vm(it).tracker.location.value?.provider.let { p -> p == "network" || p == "fused" } }; ok
        }
    }

    @After fun stopFeeding() {
        feeding = false
        try { scenario.onActivity { if (vm(it).recState.value != null) vm(it).tourEnd.stopRecording() } } catch (_: Exception) {} // expected: app already closed
        for (p in PROVIDERS) sh("cmd location providers remove-test-provider $p")
    }

    private companion object {
        val PROVIDERS = listOf("gps", "network", "fused")
        /** nav_approx_wifi: "Wi-Fi position only (±60 m) – navigation waits for GPS" / „Nur WLAN-Position (±60 m) – …“. */
        val APPROX: Pattern = Pattern.compile("(?i).*(wi-fi position only|nur wlan-position).*")
    }

    private fun hadGps(): Boolean { var g = true; scenario.onActivity { g = vm(it).recState.value?.hadGpsFix ?: true }; return g }

    private fun followToken(): Long? { var t: Long? = null; scenario.onActivity { t = vm(it).recState.value?.nav?.session?.token }; return t }

    @Test fun indoorStartShowsTheWifiPositionRecordsOnlyGps() {
        scenario.onActivity { vm(it).tourSession.startNavigation(force = true) }
        waitUntil("Navigate (recording started)", 20_000) { var m: AppMode? = null; scenario.onActivity { m = vm(it).tourSession.mode }; m == AppMode.NAVIGATE }
        if (findFresh(By.text(APPROX), 15_000) == null) { shot("no-approx-line"); throw AssertionError("no \"Wi-Fi position only\" line – ${state()}") }
        assertFalse("no GPS fix yet", hadGps())
        pause(4_000, "time for approximate fixes to be recorded")
        var tourId = -1L
        scenario.onActivity { tourId = vm(it).recState.value?.tourId ?: -1L }
        val db = TourDb.get(InstrumentationRegistry.getInstrumentation().targetContext)
        assertTrue("no track point from Wi-Fi fixes", db.loadSegments(tourId).sumOf { it.size } == 0)

        // a route that starts ~650 km away with a roundabout 100 m after its start (Chriss 2026-12-27, Pixel 8: the hint
        // went on and off; the turn card said the far roundabout): the hint stays, no turn before the route
        val far = (0..20).map { GeoPoint(52.5 + it * 0.0002, 13.4, turn = JunctionCue.ROUNDABOUT.takeIf { _ -> it == 5 }, exit = if (it == 5) 3 else 0) }
        scenario.onActivity { vm(it).tourFollow.setFollow("far", far, isTrack = false, stops = listOf(far.first(), far.last())) }
        val hint = By.text(Txt.s(Res.string.nav_far_record))
        assertTrue("„Route beginnt … entfernt“ on the Wi-Fi position – ${state()}", findFresh(hint, 15_000) != null)
        soft("no turn card before the route") { goneFresh(By.descContains(JunctionCue.ROUNDABOUT.text(3)), 2_000) }
        shot("far-start-wifi")

        outside = true
        waitUntil("first GPS fix in the tour", 30_000) { hadGps() }
        soft("the hint stays with the first GPS fix") { (0 until 12).all { pause(300, "stays on: the hint"); device.hasObject(hint) } }
        shot("far-start-gps")
        assertTrue("the approximate line goes with the first GPS fix", goneFresh(By.text(APPROX), 15_000))
        pause(5_000, "time for GPS fixes to be recorded")
        val pts = db.loadSegments(tourId).flatten()
        assertTrue("GPS points recorded: ${pts.size}", pts.isNotEmpty())
        val nearWifi = pts.count { Geo.distance(it.lat, it.lon, inLat, inLon) < 60 }
        assertTrue("no point at the Wi-Fi position ($nearWifi)", nearWifi == 0)

        // Chriss' phone 12:09: GPS there and lost again, the phone lies still; the route read again must not take the hint away
        outside = false
        waitUntil("GPS lost", 40_000) { var l = false; scenario.onActivity { l = vm(it).recState.value?.gpsLost == true }; l }
        val token = followToken()
        scenario.onActivity { vm(it).tourFollow.setFollow("far", far, isTrack = false, stops = listOf(far.first(), far.last())) }
        waitUntil("the route read again", 10_000) { followToken() != token }
        soft("the hint stays when the route is read again without GPS") { (0 until 12).all { pause(300, "stays on: the hint"); device.hasObject(hint) } }
        shot("far-start-gps-lost")
        assertSeen()
    }
}
