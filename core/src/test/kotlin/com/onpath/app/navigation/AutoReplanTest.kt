package com.onpath.app.navigation

import com.onpath.app.navigation.Trace.line
import com.onpath.app.navigation.Trace.pt
import com.onpath.app.navigation.Trace.walk
import com.onpath.app.routing.Activity
import com.onpath.app.routing.GeoPoint
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Locale

/**
 * Settings → Navigation „Abseits der Route automatisch neu planen“ (owner + captain 2026-12-10, default off): on, a
 * found way back is taken at once – exactly what a tap on „Neue Route“ does – with the line „Neue Route · 300 m länger“
 * and the sentence „Neue Route, 300 Meter länger.“; no way found, a stop in question, or a Keep → today's question.
 */
class AutoReplanTest {
    private val saved = Locale.getDefault()
    @After fun back() = Locale.setDefault(saved)

    /** East 1 km, then north 1 km; stops at the start, the corner and the end. */
    private val route = line(0.0 to 0.0, 1000.0 to 0.0, 1000.0 to 1000.0)
    private fun session() = NavSession.start(NavKind.PLAN, "Test", Activity.HIKE, 3, route,
        listOf(pt(0.0, 0.0), pt(1000.0, 0.0), pt(1000.0, 1000.0)))

    private class Run(val nav: Navigator) {
        val steps = mutableListOf<Navigator.Step>()
        val jobs get() = steps.mapNotNull { it.job }
        fun feed(fixes: List<OffRouteDetector.Fix>) { fixes.forEach { steps += nav.onFix(it) } }
    }

    private fun found(from: Pair<Double, Double>, extra: Double = 300.0): Rerouter.Found {
        val leg = line(from, 1000.0 to 0.0, 1000.0 to 200.0)
        val resume = 1200.0
        val l = RerouteTargets.splice(leg, NavLine(route), resume)
        return Rerouter.Found(l, com.onpath.app.data.Geo.length(leg), resume, extra, 110.0, 5.0, null, emptySet(), 2, 15)
    }

    private fun offRoute(auto: Boolean): Run {
        val r = Run(Navigator(session()).apply { this.auto.on = auto })
        r.feed(walk(0.0 to 0.0, 1000.0 to 0.0, 1150.0 to 0.0))
        assertEquals(NavPrompt.Searching, r.nav.prompt)
        return r
    }

    @Test fun onAFoundWayIsTakenAtOnceLikeTheTap() {
        val r = offRoute(auto = true)
        val v0 = r.nav.session.version
        val f = found(1150.0 to 0.0)
        val s = r.nav.onResult(r.jobs.last().id, f)
        assertTrue("the new line is followed", s.lineChanged)
        assertNull("no question", r.nav.prompt)
        assertTrue(r.nav.session.rerouted)
        assertEquals(v0 + 1, r.nav.session.version)
        assertEquals(f.line, r.nav.session.active)
        assertNotNull("the plan stays as the grey original", r.nav.state.original)
        assertEquals(route, r.nav.session.original)
        val taken = r.nav.state.autoReplan
        assertNotNull("the line for the screen", taken)
        assertEquals(300.0, taken!!.extraM, 0.1)
        assertEquals(r.nav.session.version, taken.version)
    }

    /** The same as a tap: the taken line, session and original are what [Navigator.take] makes of the question. */
    @Test fun autoEqualsTheTap() {
        val auto = offRoute(auto = true)
        auto.nav.onResult(auto.jobs.last().id, found(1150.0 to 0.0))
        val tap = offRoute(auto = false)
        tap.nav.onResult(tap.jobs.last().id, found(1150.0 to 0.0))
        tap.nav.take((tap.nav.prompt as NavPrompt.Question).id)
        assertEquals(tap.nav.session.copy(token = 0), auto.nav.session.copy(token = 0))
        assertEquals(tap.nav.state.uTurnAt, auto.nav.state.uTurnAt)
        assertNull("a tap shows no auto line", tap.nav.state.autoReplan)
    }

    @Test fun offAsksAsToday() {
        val r = offRoute(auto = false)
        r.nav.onResult(r.jobs.last().id, found(1150.0 to 0.0))
        assertTrue(r.nav.prompt is NavPrompt.Question)
        assertFalse(r.nav.session.rerouted)
        assertNull(r.nav.state.autoReplan)
    }

    @Test fun noWayFoundIsTodaysBox() {
        val r = offRoute(auto = true)
        r.nav.onResult(r.jobs.last().id, Rerouter.Failed(Rerouter.Reason.NO_WAY, "none", 10))
        assertTrue(r.nav.prompt is NavPrompt.NoWay)
        assertNull(r.nav.state.autoReplan)
    }

    /** B1: „Einen Halt auslassen fragt weiter.“ */
    @Test fun aStopInQuestionStillAsks() {
        val r = offRoute(auto = true)
        r.nav.onResult(r.jobs.last().id, found(1150.0 to 0.0).copy(skipStop = 1))
        assertTrue(r.nav.prompt is NavPrompt.Question)
        assertFalse(r.nav.session.rerouted)
    }

    @Test fun offByDefault() = assertFalse(com.onpath.app.data.AppSettings().autoReplan)

    @Test fun decision() {
        val q = NavPrompt.Question(1, 300.0, 600.0, 5.0, listOf(GeoPoint(0.0, 0.0), GeoPoint(0.0, 0.001)), 100.0, 1200.0)
        assertTrue(AutoReplan.takes(on = true, navigating = true, before = NavPrompt.Searching, q = q))
        assertTrue("a way found after none", AutoReplan.takes(true, true, NavPrompt.NoWay(Rerouter.Reason.NO_WAY), q))
        assertFalse("switch off", AutoReplan.takes(false, true, NavPrompt.Searching, q))
        assertFalse("in Plan nothing changes under the editor", AutoReplan.takes(true, false, NavPrompt.Searching, q))
        assertFalse("the user said keep", AutoReplan.takes(true, true, NavPrompt.Kept, q))
        assertFalse("a question on screen is refreshed, not taken", AutoReplan.takes(true, true, q, q))
        assertFalse("a stop left out asks", AutoReplan.takes(true, true, NavPrompt.Searching, q.copy(skipStop = 1)))
        assertFalse("via a stop asks", AutoReplan.takes(true, true, NavPrompt.Searching, q.copy(via = q)))
    }

    /** Under 50 m „about as long“; under 1 km 50 m steps; from 1 km 0.1 km – screen and voice say the same number. */
    @Test fun rounding() {
        assertEquals(0.0, AutoReplan.roundedM(49.0), 0.0)
        assertEquals(0.0, AutoReplan.roundedM(-49.0), 0.0)
        assertEquals(50.0, AutoReplan.roundedM(51.0), 0.0)
        assertEquals(300.0, AutoReplan.roundedM(312.0), 0.0)
        assertEquals(350.0, AutoReplan.roundedM(337.0), 0.0)
        assertEquals(-300.0, AutoReplan.roundedM(-288.0), 0.0)
        assertEquals(1000.0, AutoReplan.roundedM(980.0), 0.0)
        assertEquals(1200.0, AutoReplan.roundedM(1234.0), 0.0)
    }

    @Test fun lineEnglish() {
        Locale.setDefault(Locale.UK)
        assertEquals("New route · 300 m longer", AutoReplan.line(312.0))
        assertEquals("New route · 300 m shorter", AutoReplan.line(-300.0))
        assertEquals("New route · 1.2 km longer", AutoReplan.line(1234.0))
        assertEquals("New route · about as long", AutoReplan.line(20.0))
    }

    @Test fun lineGerman() {
        Locale.setDefault(Locale.GERMANY)
        assertEquals("Neue Route · 300 m länger", AutoReplan.line(300.0))
        assertEquals("Neue Route · 350 m kürzer", AutoReplan.line(-337.0))
        assertEquals("Neue Route · 1,2 km länger", AutoReplan.line(1234.0))
        assertEquals("Neue Route · etwa gleich lang", AutoReplan.line(-20.0))
    }

    @Test fun voice() {
        Locale.setDefault(Locale.GERMANY)
        assertEquals("Neue Route, 300 Meter länger.", VoiceText.of(Phrase.NewRoute(null, extraM = 300.0)))
        assertEquals("Neue Route, 350 Meter kürzer.", VoiceText.of(Phrase.NewRoute(null, extraM = -337.0)))
        assertEquals("Neue Route, 1,2 Kilometer länger.", VoiceText.of(Phrase.NewRoute(null, extraM = 1234.0)))
        assertEquals("Neue Route, etwa gleich lang.", VoiceText.of(Phrase.NewRoute(null, extraM = 10.0)))
        assertEquals("Neue Route, 300 Meter länger. Bitte umdrehen.", VoiceText.of(Phrase.NewRoute(null, turnRound = true, extraM = 300.0)))
        assertEquals("a tap stays as today", "Neue Route. Bitte umdrehen.", VoiceText.of(Phrase.NewRoute(null, turnRound = true)))
        Locale.setDefault(Locale.UK)
        assertEquals("New route, 300 meters longer.", VoiceText.of(Phrase.NewRoute(null, extraM = 300.0)))
        assertEquals("New route, one kilometer shorter.", VoiceText.of(Phrase.NewRoute(null, extraM = -1000.0)))
    }

    /** The voice's new-route sentence carries the difference when the line was taken by itself. */
    @Test fun voiceGuideSaysTheDifference() {
        val g = VoiceGuide()
        val old = (0..300).map { GeoPoint(46.0, 11.0 + it * 0.000_13) }
        val new = (0..300).map { GeoPoint(46.0001, 11.0 + it * 0.000_13) }
        val base = VoiceGuide.Input(0, old, 1, 100.0, onRoute = true, speedMps = 5.0, bike = true)
        g.update(base)
        g.update(base.copy(nowMs = 2_000, onRoute = false, offRoute = true))
        val p = g.update(VoiceGuide.Input(30_000, new, 2, 20.0, onRoute = true, speedMps = 5.0, bike = true, rerouted = true,
            newRouteExtraM = 300.0))
        assertTrue("$p", p is Phrase.NewRoute)
        assertEquals(300.0, (p as Phrase.NewRoute).extraM!!, 0.1)
    }
}
