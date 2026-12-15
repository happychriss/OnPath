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

    @Test fun oldOffRouteValuesAreNotReadAnyMoreAndStoredSettingsReadAndWriteBackKeyForKey() {
        val store = MapPrefs()
        store.edit().putBoolean("offRouteVibrate", false).putInt("offRouteM", 75).commit()
        val s = Prefs(store, dir).settings
        assertTrue("vibrate off the route: the default", s.offRouteVibrate)
        assertEquals("warn after: the default", 40, s.offRouteM)

        // Class 1 (users' stored settings): every stored key and value is read as before and written back byte for byte
        val current = mutableMapOf<String, Any?>(
            "poiHidden" to hashSetOf("shop"), "poiDefaultsVer" to 3, "contours" to false, "hillshade" to false,
            "offRouteOn" to false, "offRouteVibrate" to true, "autoReplan" to true, "junctionVibration" to "LOCKED",
            "offRouteM" to 40, "planVibrate" to false, "keepScreenOn" to false, "bikeScreen" to "ALWAYS",
            "junctionGuide" to "VIBRATION", "positionOnRoute" to false, "navHoldMs" to 1500, "mapTheme" to "dark",
            "navHeadingUp" to false, "hikePaceLevel" to "EASY", "bikePaceLevel" to "FIT", "mapsWifiOnly" to true,
            "markedTrails" to 2)
        val seed = current.toMap()
        val p = Prefs(MapPrefs(current), dir)
        val cs = p.settings
        assertEquals(JunctionVibration.LOCKED, cs.junctionVibration)
        assertEquals(JunctionGuide.VIBRATION, cs.junctionGuide)
        assertEquals(1500, cs.navHoldMs); assertTrue(cs.mapsWifiOnly); assertEquals(2, cs.markedTrails)
        assertEquals(com.onpath.app.time.Pace.FIT, cs.bikePace)
        p.settings = cs
        assertEquals("written back: the same keys, the same values", seed, current)

        // an old install: junctionVibrate / voiceBike / voiceHike / navLock / hikePace / bikePace are read, then moved on
        val old = mutableMapOf<String, Any?>("junctionVibrate" to false, "voiceBike" to false, "voiceHike" to false,
            "navLock" to false, "hikePace" to "FIT", "bikePace" to "RELAXED", "keepScreenOn" to false)
        val o = Prefs(MapPrefs(old), dir)
        val os = o.settings
        assertEquals(JunctionVibration.OFF, os.junctionVibration)
        assertEquals(JunctionGuide.OFF, os.junctionGuide)
        assertEquals(0, os.navHoldMs)
        assertEquals(com.onpath.app.time.Pace.VERY_FIT, os.hikePace)
        assertEquals(com.onpath.app.time.Pace.RELAXED, os.bikePace)
        assertEquals(BikeScreen.PHONE, os.bikeScreen)
        o.settings = os
        assertEquals("OFF", old["junctionVibration"])
        assertEquals(emptyList<String>(), listOf("junctionVibrate", "navLock", "hikePace", "bikePace").filter { it in old })
        assertEquals("VERY_FIT", old["hikePaceLevel"]); assertEquals("RELAXED", old["bikePaceLevel"])
        assertEquals(0, old["navHoldMs"])
        // not touched by the settings write: they stay for the file's older readers
        assertEquals(false, old["voiceBike"]); assertEquals(false, old["voiceHike"])
    }
}
