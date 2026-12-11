package com.onpath.app.domain

import com.onpath.app.recording.GPS_STALE_MS
import com.onpath.app.recording.GpsStatus
import com.onpath.app.recording.NET_MAX_ACCURACY_M
import com.onpath.app.routing.GeoPoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * „Als Ziel“ from my position (owner 2026-12-04, S10 indoors: „Ja, mit WLAN-Position planen“): the tracker's plan-only
 * Wi-Fi fix ([FromMe.network] → PLAN_ONLY) and the one rule [FromMe.start] the menus and the place card ask.
 */
class FromMeTest {
    private val door = GeoPoint(51.2004, 6.8)
    private val home = GeoPoint(51.2, 6.8)
    private fun gps(ageMs: Long, acc: Float = 8f) = FromMe.Seen(door, FromMe.Fix("gps", true, acc, ageMs))
    private fun wifi(ageMs: Long, acc: Float = 200f) = FromMe.Seen(home, FromMe.Fix("network", true, acc, ageMs))
    private val searching = GpsStatus.SEARCHING

    /**
     * The border to recording: GPS was seen (a tour records, he walked in), a Wi-Fi fix ±200 m comes → never PUBLISH
     * (PUBLISH is the only way to the map's dot and the track's listener, LocationTracker.publish). Only a plan start.
     */
    @Test fun aWifiFixAfterGpsNeverReachesTheTrackOrTheDot() {
        val gpsAt = 3_600_000L
        for (after in listOf(1_000L, GPS_STALE_MS, GPS_STALE_MS + 1, 120_000L, 3_600_000L))
            assertEquals("±200 m, $after ms after GPS", FromMe.Route.PLAN_ONLY, FromMe.network(gpsAt, gpsAt + after, true, 200f, 8f))
        // a weak GPS (station roof) and a Wi-Fi fix not twice as good / not Wi-Fi accurate: still never shown
        assertEquals(FromMe.Route.PLAN_ONLY, FromMe.network(gpsAt, gpsAt + 1_000, true, 200f, 40f))
        // the old rule is unchanged: Wi-Fi accurate and GPS stale → shown (and recorded where the tracker records)
        assertEquals(FromMe.Route.PUBLISH, FromMe.network(gpsAt, gpsAt + GPS_STALE_MS + 1, true, NET_MAX_ACCURACY_M, 8f))
        assertEquals(FromMe.Route.PUBLISH, FromMe.network(0L, 5_000, true, 1500f, 0f)) // before any GPS fix, as before
        // coarse or no accuracy: not even a plan start
        assertEquals(FromMe.Route.DROP, FromMe.network(gpsAt, gpsAt + 60_000, true, FromMe.APPROX_MAX_M + 1, 8f))
        assertEquals(FromMe.Route.DROP, FromMe.network(gpsAt, gpsAt + 60_000, false, 0f, 8f))
        assertEquals(FromMe.Route.PLAN_ONLY, FromMe.network(gpsAt, gpsAt + 60_000, true, FromMe.APPROX_MAX_M, 8f))
    }

    /** Field case 04.12. after the door: the dot's GPS fix is 125 s old, a plan-only Wi-Fi fix 5 s → the start is that Wi-Fi point. */
    @Test fun indoorsAfterTheDoorThePlanOnlyWifiFixIsTheStart() =
        assertEquals(FromMe.Start(home, 200), FromMe.start(searching, gps(125_000), wifi(5_000)))

    /** A current GPS fix wins; the plan-only fix is read only when the dot's fix is older than 20 s. */
    @Test fun aFreshGpsFixWinsOverThePlanOnlyFix() {
        assertEquals(FromMe.Start(door, null), FromMe.start(GpsStatus.GOOD, gps(1_000), wifi(500)))
        // a weak GPS fix (±40 m, the chip's WEAK) is the start too – approximate, the sheet says ±40 m (owner 2026-12-05)
        assertEquals(FromMe.Start(door, 40), FromMe.start(GpsStatus.WEAK, gps(FromMe.GPS_FRESH_MS, acc = 40f), wifi(500)))
        assertEquals(FromMe.Start(door, null), FromMe.start(GpsStatus.GOOD, gps(1_000, acc = FromMe.EXACT_GPS_M), wifi(500)))
        // a fresh but unusable published fix (no accuracy): the plan-only fix is not read
        assertNull(FromMe.start(GpsStatus.WEAK, FromMe.Seen(home, FromMe.Fix("network", false, 0f, 1_000)), wifi(500)))
    }

    /** The plan-only fix ages out by itself ([FromMe.MAX_AGE_MS]) and never stands in when coarse. */
    @Test fun thePlanOnlyFixAgesOut() {
        assertEquals(FromMe.Start(home, 200), FromMe.start(searching, gps(600_000), wifi(FromMe.MAX_AGE_MS)))
        assertNull(FromMe.start(searching, gps(600_000), wifi(FromMe.MAX_AGE_MS + 1)))
        assertNull(FromMe.start(searching, gps(600_000), wifi(1_000, acc = FromMe.APPROX_MAX_M + 1)))
        assertNull(FromMe.start(searching, gps(600_000), null))
        assertNull(FromMe.start(GpsStatus.NO_PERMISSION, null, wifi(1_000)))
        assertNull(FromMe.start(GpsStatus.OFF, gps(600_000), wifi(1_000)))
        // no published fix at all, a plan-only one: used (the tracker had one before and the demo ended)
        assertEquals(FromMe.Start(home, 200), FromMe.start(searching, null, wifi(1_000)))
    }

    /** The menus' line follows the same start: enabled exactly when [FromMe.start] gives one. */
    @Test fun theMenuLineFollowsTheStart() {
        assertNull(MapGestures.fromMeBlockedAt(searching, FromMe.start(searching, gps(125_000), wifi(5_000))))
        assertEquals("Looking for GPS…", MapGestures.fromMeBlockedAt(searching, FromMe.start(searching, gps(125_000), wifi(FromMe.MAX_AGE_MS + 1))))
        assertEquals("No location permission", MapGestures.fromMeBlockedAt(GpsStatus.NO_PERMISSION, null))
        assertEquals("Location off", MapGestures.fromMeBlockedAt(GpsStatus.OFF, null))
    }

    /** The sheet's ±m: to the nearest 10 m, at least 10 (owner 2026-12-05 „Start ungefähr (±%d m)“). */
    @Test fun theHintRoundsToTenMetres() {
        assertEquals(200, FromMe.shownM(203))
        assertEquals(210, FromMe.shownM(205))
        assertEquals(40, FromMe.shownM(35))
        assertEquals(10, FromMe.shownM(3))
        assertEquals(300, FromMe.shownM(300))
        assertNull(FromMe.hint(null))
        assertEquals("Approximate start (±200 m)", FromMe.hint(198))
    }

    /** The line only above ±50 m (captain 2026-12-05): a GPS start ±40 m says nothing, ±60 m says so. */
    @Test fun theHintOnlyAboveFiftyMetres() {
        val at40 = FromMe.start(GpsStatus.WEAK, gps(1_000, acc = 40f), null)
        assertEquals(FromMe.Start(door, 40), at40)
        assertNull("a GPS start ±40 m: no line", FromMe.hint(at40!!.approxM))
        val at60 = FromMe.start(GpsStatus.WEAK, gps(1_000, acc = 60f), null)
        assertEquals("a GPS start ±60 m: the line", "Approximate start (±60 m)", FromMe.hint(at60!!.approxM))
        assertNull(FromMe.hint(FromMe.HINT_ABOVE_M))
        assertEquals("Approximate start (±50 m)", FromMe.hint(FromMe.HINT_ABOVE_M + 1))
        // the Wi-Fi case of the field (±200 m) says so
        assertEquals("Approximate start (±200 m)", FromMe.hint(FromMe.start(GpsStatus.SEARCHING, null, wifi(5_000))!!.approxM))
    }
}
