package com.onpath.app.navigation

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class NavTextTest {
    @Test fun positionForEmergencyCall() {
        assertEquals("46.54120 N 10.90320 E · ±8 m · 1,234 m", NavText.position(46.5412, 10.9032, 8.2f, 1234.4, 5))
        assertEquals("33.86000 S 151.21000 E", NavText.position(-33.86, 151.21, null, null, 0))
        assertEquals("46.54120 N 10.90320 E · position 4 min old", NavText.position(46.5412, 10.9032, null, null, 250))
    }

    /** One off-route card – "Off route", "120 m northeast (direct)", the state. */
    @Test fun offRouteCardTexts() {
        assertEquals("120 m northeast (direct)", NavText.toRoute(RouteHint(118.0, 44.0, com.onpath.app.routing.GeoPoint(46.0, 11.0))))
        assertEquals("Looking for a way back…", NavText.state(NavPrompt.Searching))
        assertEquals("No way back found", NavText.state(NavPrompt.NoWay(Rerouter.Reason.NO_WAY)))
        assertEquals("No map here to find a way back", NavText.state(NavPrompt.NoWay(Rerouter.Reason.NO_DATA)))
        assertEquals("Following the original route", NavText.state(NavPrompt.Kept))
    }

    /**
     * Owner 2026-10-30: skipping is one of the answers; owner 2026-11-01: the same question shape as without a stop
     * ("You're 120 m off the route" · Keep original · Skip ③ · Via ③ – owner 2026-11-03). Line = what going via the
     * stop costs on top of leaving it out; the stop's name only when short enough for the button.
     */
    private val skipQ = NavPrompt.Question(1, 350.0, 600.0, 20.0, emptyList(), 900.0, 2_000.0, skipStop = 2,
        via = NavPrompt.Question(1, 1_750.0, 600.0, 20.0, emptyList(), 2_300.0, 2_000.0))

    @Test fun replanQuestionTexts() {
        assertEquals("Off route – new route found", NavText.title(skipQ))
        assertEquals("You're 120 m off the route", NavText.title(skipQ.copy(offM = 118.0)))
        assertTrue(listOf(NavText.title(skipQ), NavText.state(skipQ)).none { it.contains("re-plan", ignoreCase = true) })
        assertEquals("Via stop 3: +1.4 km · rejoins in 600 m", NavText.question(skipQ))
        assertEquals("New route", NavText.TAKE)
        // owner 2026-11-03: the map's circle instead of the word – "Via {3}" / "Skip {3}" ({3} = token, StopText draws ③)
        assertEquals("Via {3}", NavText.viaButton(skipQ))
        assertEquals("Skip {3}", NavText.skipButton(skipQ))
        assertEquals("Skip stop 3", com.onpath.app.ui.StopTokens.plain(NavText.skipButton(skipQ)))
        assertEquals("Skip the stop", NavText.SKIP_SHORT)
        // a name that fits; one too long for the button → "stop 3", in the line too
        val named = skipQ.copy(skipName = "Gasthof Hochmuth")
        assertEquals("the button shows the circle, the line the name", "Skip {3}", NavText.skipButton(named))
        assertTrue(NavText.question(named).startsWith("Via Gasthof Hochmuth: +1.4 km"))
        assertTrue(NavText.question(named, NavText.NAME_MAX_LARGE).startsWith("Via stop 3: "))
        val long = skipQ.copy(skipName = "Berggasthof Rifugio Hochmuth")
        assertEquals("Skip {3}", NavText.skipButton(long))
        // the rider moved on: both ways grow alike – the extra stays, "rejoins in" follows (1f66708)
        assertEquals("Via stop 3: +1.4 km · rejoins in 720 m", NavText.question(skipQ.copy(movedM = 120.0, via = skipQ.via!!.copy(movedM = 120.0))))
        // about as long either way; a fresh route (no rejoin) says its length
        assertEquals("Via stop 3: about as long · new route 900 m", NavText.question(skipQ.copy(rejoinInM = Double.NaN, via = skipQ.via!!.copy(extraM = 352.0))))
        // left out without asking: said at the end, with the full name
        assertTrue(NavText.question(long.copy(via = null)).endsWith(" · without Berggasthof Rifugio Hochmuth"))
        assertEquals("Off route – new route found", NavText.title(long.copy(via = null)))
    }

    @Test fun replanQuestionTextsGerman() {
        val old = java.util.Locale.getDefault()
        java.util.Locale.setDefault(java.util.Locale.GERMANY)
        try {
            assertTrue(!NavText.title(skipQ).contains("neu planen"))
            assertEquals("Über Stopp 3: +1,4 km · zurück auf der Route in 600 m", NavText.question(skipQ))
            assertEquals("Neue Route", NavText.TAKE)
            assertEquals("Über {3}", NavText.viaButton(skipQ))
            assertEquals("{3} auslassen", NavText.skipButton(skipQ))
            assertEquals("{3} auslassen", NavText.skipButton(skipQ.copy(skipName = "Gasthof Hochmuth")))
            assertEquals("Über Stopp 3", com.onpath.app.ui.StopTokens.plain(NavText.viaButton(skipQ)))
            assertEquals("Ohne Stopp", NavText.SKIP_SHORT)
            assertEquals("Original behalten", NavText.KEEP)
            assertTrue(NavText.question(skipQ.copy(via = skipQ.via!!.copy(extraM = 352.0))).startsWith("Über Stopp 3: etwa gleich lang · "))
        } finally { java.util.Locale.setDefault(old) }
    }

    /** Owner 2026-10-31: the far start – "Route starts 31 km away" · "southwest (direct) · recording" · Guide me / Just record. */
    @Test fun farStartTexts() {
        val p = NavPrompt.FarStart(1, 30_600.0, 225.0)
        assertEquals("Route starts 31 km away", NavText.title(p))
        assertEquals("southwest (direct) · on the way", NavText.state(p))
        assertEquals("Guide me", NavText.LEAD)
        assertEquals("Go on without a route", NavText.JUST_RECORD)
        assertEquals("Route starts 4.2 km away", NavText.title(p.copy(distanceM = 4_180.0)))
        assertEquals("Route starts 350 m away", NavText.title(p.copy(distanceM = 347.0)))
        assertEquals("Finding a way to the start…", NavText.state(p.copy(searching = true)))
        assertEquals("No way to the route found – the tour goes on", NavText.title(NavPrompt.LeadFailed(2)))
    }

    /**
     * Owner 2026-10-31: never on the route yet, the status card counts from the START – the same number as the
     * far-start box ("Route starts 31 km away"), never the nearest point of the line (28.4 km).
     */
    @Test fun statusCardNotOnRouteYetMatchesTheBox() {
        val p = NavPrompt.FarStart(1, 30_600.0, 225.0)
        assertEquals("Not on the route yet" to "Start 31 km away", NavText.notOnRoute(p.distanceM, 28_400.0))
        assertTrue(NavText.title(p).contains(NavText.farDistance(p.distanceM)))
        assertEquals("Not on the route yet" to "Start 4.2 km away", NavText.notOnRoute(4_180.0, 3_900.0))
        // reached before: off the line, its distance
        assertEquals("Not on the route" to "28.4 km from the route", NavText.notOnRoute(null, 28_400.0))
        assertEquals("Not on the route" to null, NavText.notOnRoute(null, null))
        val old = java.util.Locale.getDefault()
        java.util.Locale.setDefault(java.util.Locale.GERMANY)
        try {
            assertEquals("Noch nicht auf der Route" to "Start 31 km entfernt", NavText.notOnRoute(p.distanceM, 28_400.0))
            assertEquals("Nicht auf der Route" to "28,4 km von der Route entfernt", NavText.notOnRoute(null, 28_400.0))
        } finally { java.util.Locale.setDefault(old) }
    }

    /** Owner 2026-10-31: "You're 120 m off the route", the new route / the way back with "350 m longer" (or shorter). */
    private val fresh = NavPrompt.Question(1, 350.0, Double.NaN, 5.0, emptyList(), 3_400.0, 0.0, offM = 118.0)
    private val back = NavPrompt.Question(1, 350.0, 600.0, 5.0, emptyList(), 900.0, 2_000.0, offM = 118.0)

    @Test fun offRouteQuestionTexts() {
        assertEquals("You're 120 m off the route", NavText.title(fresh))
        assertEquals("New route to the destination: 3.4 km (350 m longer)", NavText.question(fresh))
        assertEquals("New route to the destination: 3.4 km (350 m shorter)", NavText.question(fresh.copy(extraM = -350.0)))
        assertEquals("New route to the destination: 3.4 km (about as long)", NavText.question(fresh.copy(extraM = 3.0)))
        assertEquals("Back on the route after 600 m · 350 m longer", NavText.question(back))
        assertEquals("Back on the route after 600 m · 800 m shorter", NavText.question(back.copy(extraM = -800.0)))
        assertEquals("You're 120 m off the route – turn around", NavText.title(back.copy(turnRound = true)))
        assertEquals("New route", NavText.TAKE)
        assertEquals("Keep original", NavText.KEEP)
    }

    @Test fun farStartAndOffRouteTextsGerman() {
        val old = java.util.Locale.getDefault()
        java.util.Locale.setDefault(java.util.Locale.GERMANY)
        try {
            val p = NavPrompt.FarStart(1, 30_600.0, 225.0)
            assertEquals("Route beginnt 31 km entfernt", NavText.title(p))
            assertEquals("südwestlich (Luftlinie) · unterwegs", NavText.state(p))
            assertEquals("Hinführen", NavText.LEAD)
            assertEquals("Ohne Route weiter", NavText.JUST_RECORD)
            assertEquals("Kein Weg zur Route gefunden – die Tour läuft weiter", NavText.title(NavPrompt.LeadFailed(2)))
            assertEquals("Du bist 120 m von der Route weg", NavText.title(fresh))
            assertEquals("Neue Route bis zum Ziel: 3,4 km (350 m länger)", NavText.question(fresh))
            assertEquals("Neue Route bis zum Ziel: 3,4 km (350 m kürzer)", NavText.question(fresh.copy(extraM = -350.0)))
            assertEquals("Zurück auf der Route nach 600 m · 350 m länger", NavText.question(back))
            assertEquals("Neue Route", NavText.TAKE)
            assertEquals("Original behalten", NavText.KEEP)
        } finally { java.util.Locale.setDefault(old) }
    }

    @Test fun positionCopyIsPlainLatLon() {
        assertEquals("46.54120, 10.90320", NavText.positionCopy(46.5412, 10.9032))
    }
}
