package com.onpath.app.recording

import com.onpath.app.navigation.NavState
import com.onpath.app.navigation.StreetNameSource
import com.onpath.app.routing.GeoPoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Developer tools → „Straßennamen ansagen“ / „Kreuzungen ansagen“ work at once, also in a running navigation
 * (Chriss 2026-12-10 on test-8c0307b91: switched on, nothing heard until a new route came). Plain JVM – no Robolectric
 * (a Robolectric run in the same fork broke the Paparazzi bridge, train 2125).
 */
class StreetNamesFeedTest {
    private val st = NavState(line = listOf(GeoPoint(51.17, 6.93), GeoPoint(51.171, 6.931)), version = 7,
        original = null, prompt = null, toRoute = null, offM = null)
    private val source = StreetNameSource { _, _, _ -> "Wehrstraße" }

    @Test fun streetNamesSwitchWorksWithoutANewLine() {
        var on = false
        var warmed = 0
        val feed = StreetNamesFeed({ on }, { false }, { warmed++ }, source)
        assertNull(feed.forLine(st))
        on = true
        assertNotNull("switched on during the navigation: the same line must get names", feed.forLine(st))
        assertEquals("read ahead once when switched on", 1, warmed)
        feed.forLine(st)
        assertEquals("not again for the same line", 1, warmed)
        on = false
        assertNull("switched off: the same line says no names", feed.forLine(st))
    }

    @Test fun crossingsSwitchWorksWithoutANewLine() {
        var on = false
        val feed = StreetNamesFeed({ false }, { on }, { }, source)
        assertFalse(feed.crossings(st))
        on = true
        assertTrue("switched on during the navigation: the same line says crossings", feed.crossings(st))
        on = false
        assertFalse(feed.crossings(st))
    }
}
