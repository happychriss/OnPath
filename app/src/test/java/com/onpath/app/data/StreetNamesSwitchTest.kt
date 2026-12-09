package com.onpath.app.data

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Developer tools → „Straßennamen ansagen“ (captain 2026-12-09): off unless turned on, and kept once turned on. */
class StreetNamesSwitchTest {
    private val dir = File(System.getProperty("java.io.tmpdir"))

    @Test fun offByDefaultAndKept() {
        val store = MapPrefs()
        assertFalse("off for everyone who never touched it", Prefs(store, dir).announceStreetNames)
        Prefs(store, dir).announceStreetNames = true
        assertTrue(Prefs(store, dir).announceStreetNames)
        Prefs(store, dir).announceStreetNames = false
        assertFalse(Prefs(store, dir).announceStreetNames)
    }
}
