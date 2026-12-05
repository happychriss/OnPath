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
}
