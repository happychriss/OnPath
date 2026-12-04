package com.onpath.app.ui

import com.onpath.app.time.Factors
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Navigate status card texts. */
class NavStatusTextTest {
    private val toGo = ToGo(7_420.0, 512.0, 3600.0, 12.0)
    private val nav = NavUi(toGo = toGo, recordedM = 5_320.0, movingS = 72 * 60.0, breakS = 11 * 60.0)

    @Test fun normalNavigationHasNoRecordingLine() {
        assertNull(recordingLine(nav, 5_320.0))
        assertEquals("Moving 1:12 · breaks 0:11", movingLine(nav))
    }

    @Test fun pausedAndOffRouteAndFreeRecordingShowIt() {
        // stopped (owner 2026-11-07, "Anhalten" v5): the head says "Stopped since …"; here a labelled line without seconds
        assertEquals("So far 5.3 km · moving 1:12", recordingLine(nav.copy(paused = true), 5_320.0))
        assertEquals("So far 5.3 km · 1:23 h on the way",
            recordingLine(nav.copy(paused = true, movingS = null, elapsedS = 83 * 60 + 20), 5_320.0))
        assertNull("off the route: no recording line (owner 2026-11-01)", recordingLine(nav, 5_320.0, offRoute = true))
        // a tour without a route (owner 2026-11-27): no line, only time and distance, big
        assertNull(recordingLine(nav.copy(toGo = null), 5_320.0))
        assertEquals("1:12 h" to "5.3 km", freeTourNumbers(nav.copy(toGo = null)))
        assertEquals("30 min" to "5.3 km", freeTourNumbers(nav.copy(toGo = null, movingS = null, elapsedS = 30 * 60)))
        assertNull("with a route", freeTourNumbers(nav))
        assertNull("stopped: the stopped head and line", freeTourNumbers(nav.copy(toGo = null, paused = true)))
    }

    @Test fun noGpsIsOneWarningLine() {
        assertEquals("No GPS", noGpsLine(20))
        assertEquals("No GPS · position 4 min old", noGpsLine(250))
        assertEquals("Time paused", timePausedText(toGo.copy(pausedBecause = "no GPS"), waitingGps = true))
        assertEquals("Time paused · no progress", timePausedText(toGo.copy(pausedBecause = "no progress"), waitingGps = false))
    }

    @Test fun approximatePositionLineSaysHowRough() {
        // Chriss 2026-12-04 („ok 1“): say that navigation waits – a Wi-Fi position is not a GPS fix; a no-break space
        // keeps „±60 m“ on one line at the largest font
        assertEquals("Wi-Fi position only (±80\u00A0m) – navigation waits for GPS",
            approxLine(com.onpath.app.navigation.Provisional.Fix(com.onpath.app.navigation.Provisional.Source.WIFI, 80)))
        assertEquals("GPS still weak (±70\u00A0m) – navigation waits for a better fix",
            approxLine(com.onpath.app.navigation.Provisional.Fix(com.onpath.app.navigation.Provisional.Source.WEAK_GPS, 70)))
    }

    @Test fun approximatePositionLineInGerman() {
        val before = java.util.Locale.getDefault()
        java.util.Locale.setDefault(java.util.Locale.GERMANY)
        try {
            assertEquals("Nur WLAN-Position (±100\u00A0m) – Navigation wartet auf GPS",
                approxLine(com.onpath.app.navigation.Provisional.Fix(com.onpath.app.navigation.Provisional.Source.WIFI, 100)))
            assertEquals("GPS noch schwach (±60\u00A0m) – Navigation wartet auf besseres GPS",
                approxLine(com.onpath.app.navigation.Provisional.Fix(com.onpath.app.navigation.Provisional.Source.WEAK_GPS, 60)))
        } finally { java.util.Locale.setDefault(before) }
    }

    @Test fun paceInPlainWordsOnlyWhenClearlyDifferent() {
        assertNull(paceNote(Factors(down = 1.1, flat = 1.0, up = 0.9)))
        assertEquals("Faster than planned uphill", paceNote(Factors(up = 0.8)))
        assertEquals("Slower than planned downhill", paceNote(Factors(down = 1.25)))
        assertEquals("Faster than planned uphill · slower than planned downhill", paceNote(Factors(down = 1.2, up = 0.8)))
        assertEquals("Faster than planned", paceNote(Factors(0.8, 0.8, 0.8)))
        assertEquals("Slower than planned uphill and on the flat", paceNote(Factors(flat = 1.2, up = 1.3)))
    }
}
