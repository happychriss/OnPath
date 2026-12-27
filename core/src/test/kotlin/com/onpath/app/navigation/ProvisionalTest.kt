package com.onpath.app.navigation

import com.onpath.app.routing.ArrivalGate
import com.onpath.app.routing.GeoPoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Core feature C5: a tour started indoors (owner) – the app's Wi-Fi / fused fix stands in until the first GPS fix,
 * with a warning; never recorded (TourGpsOnlyTest), no arrival question on it, gone with the first GPS fix.
 */
class ProvisionalTest {
    private fun of(provider: String? = "network", acc: Float = 80f, ageMs: Long = 3_000, hadGps: Boolean = false,
                   tour: Boolean = true, paused: Boolean = false, hasAcc: Boolean = true) =
        Provisional.of(tour, paused, hadGps, provider, hasAcc, acc, ageMs)

    @Test fun wifiFixBeforeTheFirstGpsFixIsTheProvisionalPosition() =
        assertEquals(Provisional.Fix(Provisional.Source.WIFI, 80), of())

    @Test fun fusedFixCountsAsWifi() = assertEquals(Provisional.Source.WIFI, of(provider = "fused")?.source)

    @Test fun firstGpsFixEndsItSilently() = assertNull(of(hadGps = true))

    @Test fun noTourOrPausedNoProvisional() {
        assertNull(of(tour = false))
        assertNull(of(paused = true))
    }

    @Test fun cellGuessOldFixOrNoAccuracyIsNoStartPoint() {
        assertNull(of(acc = 900f))
        assertNull(of(ageMs = 3 * 60_000L))
        assertNull(of(hasAcc = false))
        assertEquals(150, of(acc = 150f, ageMs = 120_000)?.accuracyM)
    }

    @Test fun gpsFixTheServiceTakesIsNeverProvisional() = assertNull(of(provider = "gps", acc = 12f))

    @Test fun weakGpsTheServiceDropsIsProvisional() =
        assertEquals(Provisional.Fix(Provisional.Source.WEAK_GPS, 80), of(provider = "gps", acc = 80f))

    /** Captain 2026-12-04: the „GPS still weak“ line only for a GPS fix worse than PointFilter's 50 m – never at 50 m. */
    @Test fun weakGpsLineOnlyAboveFiftyMetres() {
        assertEquals(50f, com.onpath.app.recording.PointFilter.MAX_ACCURACY_M)
        assertNull(of(provider = "gps", acc = 50f))
        assertEquals(Provisional.Fix(Provisional.Source.WEAK_GPS, 51), of(provider = "gps", acc = 50.6f))
    }

    // battery: the fused request runs only from the start until the first GPS fix, never while paused or after the end
    @Test fun fusedIsAskedOnlyUntilTheFirstGpsFix() {
        assertTrue(Provisional.asksPosition(tourRunning = true, paused = false, serviceHadGps = false))
        assertFalse(Provisional.asksPosition(tourRunning = true, paused = false, serviceHadGps = true))
        assertFalse(Provisional.asksPosition(tourRunning = true, paused = true, serviceHadGps = false))
        assertFalse(Provisional.asksPosition(tourRunning = false, paused = false, serviceHadGps = false))
    }

    @Test fun farFromTheLineIsNotOnRoute() {
        val fix = Provisional.Fix(Provisional.Source.WIFI, 80)
        assertTrue(Provisional.onRoute(55.0, fix, offRouteM = 40.0)) // 40 m + at most 20 m for the accuracy, as with GPS
        assertFalse(Provisional.onRoute(65.0, fix, offRouteM = 40.0))
        assertFalse(Provisional.onRoute(9_313_000.0, fix, offRouteM = 40.0))
    }

    /** The arrival gate alone lets a ±40 m Wi-Fi fix through – so Navigate does not ask it on a provisional fix. */
    @Test fun noArrivalQuestionOnAProvisionalPosition() {
        val dest = GeoPoint(46.67, 11.20)
        val gate = ArrivalGate()
        gate.onFix(GeoPoint(46.67, 11.21), dest, 800.0, 10.0) // away first (≈ 760 m)
        assertTrue("the gate alone would ask on a ±40 m fix at the end", gate.onFix(dest, dest, 0.0, 40.0))
        assertFalse(Provisional.arrivalCheck(Provisional.Fix(Provisional.Source.WIFI, 40)))
        assertTrue(Provisional.arrivalCheck(null))
    }

    /** The collector of the view model: the fused position is asked on a change only, off with the first fix / a pause / the end (P26 of the old text test). */
    @Test fun theFusedPositionIsAskedOnAChangeOnly() {
        fun rec(paused: Boolean = false, hadGps: Boolean = false) = com.onpath.app.recording.RecState(
            tourId = 1, paused = paused, distanceM = 0.0, ascentM = 0.0, descentM = 0.0, elapsedS = 0, gpsLost = false, offRouteM = null,
            offRouteAlert = false, followName = null, track = emptyList(), hadGpsFix = hadGps)
        val calls = mutableListOf<Boolean>()
        kotlinx.coroutines.runBlocking {
            Provisional.follow(kotlinx.coroutines.flow.flowOf(null, rec(), rec(), rec(hadGps = true), rec(), rec(paused = true), rec(), null)) { calls += it }
        }
        // no tour: nothing; indoors: on once (not again on the next states); first fix: off; (a state without fix again: on); pause: off; resumed: on; end: off
        assertEquals(listOf(true, false, true, false, true, false), calls)
    }
}
