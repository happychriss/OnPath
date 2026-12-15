package com.onpath.app.data

import org.junit.Assert.assertEquals
import org.junit.Test

/** The junction vibration's default and the migration of the old on/off switch. */
class JunctionVibrationTest {
    @Test fun defaultIsAlways() = assertEquals(JunctionVibration.ALWAYS, AppSettings().junctionVibration)
    @Test fun oldSwitchMigrates() {
        assertEquals(JunctionVibration.ALWAYS, JunctionVibration.of(null, oldOn = true))
        assertEquals(JunctionVibration.OFF, JunctionVibration.of(null, oldOn = false))
        assertEquals(JunctionVibration.LOCKED, JunctionVibration.of("LOCKED", oldOn = true))
        assertEquals(JunctionVibration.ALWAYS, JunctionVibration.of("garbage", oldOn = true))
    }
}
