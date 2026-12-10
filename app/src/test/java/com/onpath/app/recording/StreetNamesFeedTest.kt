package com.onpath.app.recording

import android.app.Application
import com.onpath.app.routing.GeoPoint
import com.onpath.app.data.Prefs
import com.onpath.app.navigation.NavState
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * Developer tools → „Straßennamen ansagen“ / „Kreuzungen ansagen“ work at once, also in a running navigation
 * (Chriss 2026-12-10 on test-8c0307b91: switched on, nothing heard until a new route came).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class StreetNamesFeedTest {
    private val app = RuntimeEnvironment.getApplication() as Application
    private val st = NavState(line = listOf(GeoPoint(51.17, 6.93), GeoPoint(51.171, 6.931)), version = 7,
        original = null, prompt = null, toRoute = null, offM = null)

    @Test fun streetNamesSwitchWorksWithoutANewLine() {
        val prefs = Prefs(app)
        prefs.announceStreetNames = false
        val feed = StreetNamesFeed(app)
        assertNull(feed.forLine(st))
        prefs.announceStreetNames = true
        assertNotNull("switched on during the navigation: the same line must get names", feed.forLine(st))
        prefs.announceStreetNames = false
        assertNull("switched off: the same line says no names", feed.forLine(st))
    }

    @Test fun crossingsSwitchWorksWithoutANewLine() {
        val prefs = Prefs(app)
        prefs.announceCrossings = false
        val feed = StreetNamesFeed(app)
        assertFalse(feed.crossings(st))
        prefs.announceCrossings = true
        assertTrue("switched on during the navigation: the same line says crossings", feed.crossings(st))
        prefs.announceCrossings = false
        assertFalse(feed.crossings(st))
    }
}
