package com.onpath.app.data

import org.junit.Assert.assertEquals
import org.junit.Test

class FormatTest {
    @Test fun shortTimeToGoOverAnHour() = assertEquals("2:05 h", Format.durationShort(2 * 3600.0 + 5 * 60 + 30))
    @Test fun shortTimeToGoUnderAnHour() = assertEquals("25 min", Format.durationShort(25 * 60.0))
    @Test fun shortTimeToGoLongRide() = assertEquals("10:25 h", Format.durationShort(10 * 3600.0 + 25 * 60))

    /** Metres round to the nearest metre like the day table (DayTable.up): 17.6 m is „18 m“, not cut to „17 m“. */
    @Test fun metresRoundToTheNearest() {
        assertEquals("18 m", Format.meters(17.6))
        assertEquals("17 m", Format.meters(17.4))
    }

    /** From 100 km whole km round like the day table's „Gesamt“ (DayTable.kmWhole): 112 958 m is „113 km“. */
    @Test fun wholeKmRoundToTheNearest() {
        assertEquals("113 km", Format.distance(112_958.0))
        assertEquals("112 km", Format.distance(112_400.0))
    }

    /** Thousands are grouped in every metre and whole km text, as the day table always did (2026-12-28: „1.128 m“ beside „5389 m“). */
    @Test fun thousandsAreGroupedLikeTheDayTable() {
        for (m in listOf(999.0, 1000.0, 1128.4, 5389.0, 12_345.0)) assertEquals("↑ " + Format.meters(m), com.onpath.app.routing.DayTable.up(m))
        assertEquals("1,128 m", Format.meters(1128.4))
        assertEquals("1,234 km", Format.distance(1_234_100.0))
        val before = java.util.Locale.getDefault()
        try {
            java.util.Locale.setDefault(java.util.Locale.GERMANY)
            assertEquals("5.389 m", Format.meters(5389.0))
            assertEquals("1.234 km", Format.distance(1_234_100.0))
        } finally { java.util.Locale.setDefault(before) }
    }
}
