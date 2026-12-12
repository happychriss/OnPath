package com.onpath.app.data

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Developer tools → „Kreuzungen ansagen“: on by default (Chriss 2026-12-10), kept, independent of the street names. */
class CrossingsSwitchTest {
    private val dir = File(System.getProperty("java.io.tmpdir"))

    @Test fun onByDefaultKeptAndIndependent() {
        val store = MapPrefs()
        assertTrue("on for everyone who never touched it", Prefs(store, dir).announceCrossings)
        Prefs(store, dir).announceCrossings = false
        assertFalse(Prefs(store, dir).announceCrossings)
        assertTrue("the street names stay as they were", Prefs(store, dir).announceStreetNames)
        Prefs(store, dir).announceStreetNames = false
        Prefs(store, dir).announceCrossings = true
        assertTrue(Prefs(store, dir).announceCrossings)
        assertFalse(Prefs(store, dir).announceStreetNames)
    }
}
