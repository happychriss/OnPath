package com.onpath.app.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Chriss 2026-12-10 („Hinweise entlang der Route“): „Warnen nach“ and „Vibrieren abseits der Route“ are no settings any
 * more – whoever changed them before must not keep a hidden value: the defaults (40 m, vibrate) are read.
 */
class HintsAlongRoutePrefsTest {
    private val dir = File(System.getProperty("java.io.tmpdir"))

    @Test fun oldOffRouteValuesAreNotReadAnyMore() {
        val store = MapPrefs()
        store.edit().putBoolean("offRouteVibrate", false).putInt("offRouteM", 75).commit()
        val s = Prefs(store, dir).settings
        assertTrue("vibrate off the route: the default", s.offRouteVibrate)
        assertEquals("warn after: the default", 40, s.offRouteM)
    }
}
