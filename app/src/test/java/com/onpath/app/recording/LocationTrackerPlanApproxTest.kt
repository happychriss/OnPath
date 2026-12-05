package com.onpath.app.recording

import android.Manifest
import android.app.Application
import android.content.Context
import android.location.Location
import android.location.LocationManager
import android.os.Looper
import android.os.SystemClock
import com.onpath.app.domain.FromMe
import com.onpath.app.routing.GeoPoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.LooperMode
import org.robolectric.annotation.SQLiteMode
import java.time.Duration

/**
 * The tracker's plan-only Wi-Fi fix (owner 2026-12-04, „mit WLAN-Position planen“; captain's go for case 4 of
 * NoGpsFixFlowTest): indoors after a GPS fix at the door, a Wi-Fi fix ±200 m is rejected by the unchanged FixRules
 * (NET_MAX_ACCURACY_M) – it must still be a start for „Als Ziel“, but NEVER a track point ([LocationTracker.onFix], what the
 * recording listens to) and never the map's dot ([LocationTracker.location]). A real fix replaces it; it ages out.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
@LooperMode(LooperMode.Mode.LEGACY)
@SQLiteMode(SQLiteMode.Mode.LEGACY) // as the other Robolectric tests in this JVM (Paparazzi)
class LocationTrackerPlanApproxTest {
    private val app: Application get() = RuntimeEnvironment.getApplication()
    private val lm get() = app.getSystemService(Context.LOCATION_SERVICE) as LocationManager
    private val door = GeoPoint(51.2004, 6.8)
    private val home = GeoPoint(51.2, 6.8)

    private fun fix(provider: String, p: GeoPoint, acc: Float) = Location(provider).apply {
        latitude = p.lat; longitude = p.lon; accuracy = acc
        time = System.currentTimeMillis(); elapsedRealtimeNanos = SystemClock.elapsedRealtimeNanos()
    }
    private fun send(loc: Location) { shadowOf(lm).simulateLocation(loc); shadowOf(Looper.getMainLooper()).idle() }
    private fun passS(s: Long) = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(s))

    @Test fun aWifiFixAfterGpsIsAPlanStartOnlyNeverATrackPointOrTheDot() {
        shadowOf(app).grantPermissions(Manifest.permission.ACCESS_FINE_LOCATION)
        val tracker = LocationTracker(app)
        val recorded = mutableListOf<Location>()
        tracker.onFix = { recorded += it }
        tracker.start()
        try {
            passS(3_600) // an hour after boot: elapsed time 0 means "GPS never seen"
            val gps = fix(LocationManager.GPS_PROVIDER, door, 8f)
            send(gps)
            assertEquals("the GPS fix at the door is recorded", listOf(gps), recorded)
            passS(30)
            val wifi = fix(LocationManager.NETWORK_PROVIDER, home, 200f)
            send(wifi)
            assertEquals("a Wi-Fi fix ±200 m after GPS is no track point", listOf(gps), recorded)
            assertEquals("the map's dot does not jump to the Wi-Fi fix", gps, tracker.location.value)
            assertEquals("it is kept as a plan start only", wifi, tracker.planApprox)
            assertEquals("„Als Ziel“ starts from it (the GPS fix is 30 s old)", FromMe.Start(home, 200), tracker.fromMeStart())

            passS(FromMe.MAX_AGE_MS / 1000 + 1)
            assertNull("it ages out (${FromMe.MAX_AGE_MS / 1000} s): no start from an old Wi-Fi fix", tracker.fromMeStart())

            send(fix(LocationManager.NETWORK_PROVIDER, home, 200f))
            assertNotNull(tracker.planApprox)
            val gps2 = fix(LocationManager.GPS_PROVIDER, door, 6f)
            send(gps2)
            assertNull("a real fix replaces the plan-only fix", tracker.planApprox)
            assertEquals(listOf(gps, gps2), recorded)
            assertEquals(FromMe.Start(door, null), tracker.fromMeStart())
        } finally { tracker.stop() }
    }
}
