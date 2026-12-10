package com.onpath.app.data

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Developer tools → „Kreuzungen ansagen“ (captain 2026-12-09): off unless turned on, kept, independent of the street names. */
class CrossingsSwitchTest {
    private val dir = File(System.getProperty("java.io.tmpdir"))

    @Test fun offByDefaultKeptAndIndependent() {
        val store = MapPrefs()
        assertFalse("off for everyone who never touched it", Prefs(store, dir).announceCrossings)
        Prefs(store, dir).announceCrossings = true
        assertTrue(Prefs(store, dir).announceCrossings)
        assertFalse("the street names stay as they were", Prefs(store, dir).announceStreetNames)
        Prefs(store, dir).announceStreetNames = true
        Prefs(store, dir).announceCrossings = false
        assertFalse(Prefs(store, dir).announceCrossings)
        assertTrue(Prefs(store, dir).announceStreetNames)
    }
}
