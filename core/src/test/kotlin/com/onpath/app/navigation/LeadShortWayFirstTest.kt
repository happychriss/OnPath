package com.onpath.app.navigation

import com.onpath.app.data.Geo
import com.onpath.app.navigation.Trace.fix
import com.onpath.app.navigation.Trace.line
import com.onpath.app.navigation.Trace.pt
import com.onpath.app.routing.Activity
import com.onpath.app.routing.GeoPoint
import com.onpath.app.routing.RouteLimits
import com.onpath.app.routing.RouteResult
import com.onpath.app.routing.RoutingEngine
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException

/**
 * Field bug (owner test 2026-12-06 16:55): „Hinführen“ over 780 m took ~45 s – the whole tour was routed anew from the
 * position before anything was shown. Owner decision: the short way to the start (position → point ①, spliced in front
 * of the tour) first, so navigation can begin at once; the whole tour is recomputed in the background and swapped in
 * when ready.
 */
class LeadShortWayFirstTest {
    /** 2.7 km west → east, points at 0, 700, 1400, 2000, 2700 m. */
    private val route = line(0.0 to 0.0, 2_700.0 to 0.0)
    private val stops = listOf(pt(0.0, 0.0), pt(700.0, 0.0), pt(1_400.0, 0.0), pt(2_000.0, 0.0), pt(2_700.0, 0.0))
    private fun session() = NavSession.start(NavKind.PLAN, "punkt 3", Activity.BIKE_TOURING, 2, route, stops)

    private val pool = Executors.newSingleThreadExecutor()
    @After fun stop() { pool.shutdownNow() }

    /** Straight legs ([PolyEngine]); a request through more than two points (the whole tour) waits for [gate]. */
    private class SlowWholeTour : RoutingEngine {
        val gate = CountDownLatch(1)
        val poly = PolyEngine()
        /** Waypoint counts of the requests, in order (recorded before waiting). */
        val asked: MutableList<Int> = java.util.Collections.synchronizedList(mutableListOf())
        override fun route(waypoints: List<GeoPoint>, activity: Activity, sacLimit: Int): RouteResult =
            route(waypoints, activity, sacLimit, RouteLimits(30_000))
        override fun route(waypoints: List<GeoPoint>, activity: Activity, sacLimit: Int, limits: RouteLimits): RouteResult {
            asked += waypoints.size
            if (waypoints.size > 2) gate.await(10, TimeUnit.SECONDS)
            return poly.route(waypoints, activity, sacLimit, limits)
        }
    }

    /** Standing 780 m west of point ① (a little GPS drift): the far-start question. */
    private fun farStart(nav: Navigator): NavPrompt.FarStart {
        (0 until 40).forEach { i -> nav.onFix(fix(-780.0 + if (i % 2 == 0) 0.0 else 8.0, 30.0, i * 1000L)) }
        return nav.prompt as NavPrompt.FarStart
    }

    @Test fun guideMe_theShortWayToPointOneIsShownBeforeTheWholeTourIsComputed() {
        val nav = Navigator(session())
        val job = nav.leadThere(farStart(nav).id).job!!
        val engine = SlowWholeTour()
        val run = pool.submit<Rerouter.Outcome> { Rerouter(engine).reroute(job.request) }
        val out = try { run.get(3, TimeUnit.SECONDS) } catch (e: TimeoutException) { null } // expected: the slow whole tour
        engine.gate.countDown()
        assertNotNull("„Hinführen“ shows the short way to point ① at once – it waited for the whole tour " +
            "(waypoints per request: ${engine.asked})", out)
        nav.onResult(job.id, out!!)
        assertNull(nav.prompt)
        val shown = nav.session.active
        assertTrue("the shown line starts at the position", Geo.distance(shown.first(), pt(-780.0, 30.0)) < 20.0)
        assertTrue("and leads to point ①", shown.any { Geo.distance(it, stops[0]) < 15.0 })
    }

    /** "Guide me" with the short way taken (fake router): the step that carries the background whole-tour job. */
    private fun shortTaken(nav: Navigator): Navigator.Job {
        val job = nav.leadThere(farStart(nav).id).job!!
        assertEquals(Rerouter.Lead.SHORT, job.request.lead)
        val step = nav.onResult(job.id, Rerouter(PolyEngine()).reroute(job.request))
        assertTrue(step.lineChanged)
        val whole = step.job!!
        assertEquals("the whole tour is computed next, in the background", Rerouter.Lead.WHOLE, whole.request.lead)
        assertNull("nothing is asked meanwhile – the user rides off on the short way", nav.prompt)
        return whole
    }

    @Test fun theWholeTour_arrivesLater_isSwappedIn() {
        val nav = Navigator(session())
        val whole = shortTaken(nav)
        val short = nav.session.active
        val v = nav.session.version
        val out = Rerouter(PolyEngine()).reroute(whole.request) as Rerouter.Found
        val step = nav.onResult(whole.id, out)
        assertTrue(step.lineChanged)
        assertEquals(out.line, nav.session.active)
        assertTrue(nav.session.version > v)
        assertTrue("still led there", nav.session.lead)
        assertFalse(short == nav.session.active)
        assertNull(nav.prompt)
    }

    @Test fun theWholeTour_fails_theShortWayStays() {
        val nav = Navigator(session())
        val whole = shortTaken(nav)
        val short = nav.session.active
        val step = nav.onResult(whole.id, Rerouter.Failed(Rerouter.Reason.TIMEOUT, "x", 30_000))
        assertFalse(step.lineChanged)
        assertEquals(short, nav.session.active)
        assertNull("no red note – the user is already on the way", nav.prompt)
    }

    @Test fun theWholeTour_cannotEnterAtPointOne_isAFailureNotAFallback() {
        val stopsReq = Rerouter.Request(pt(-780.0, 30.0), NavLine(route), 0.0,
            listOf(NavStop(stops[0], 0.0), NavStop(stops[1], 700.0)), emptySet(), Activity.BIKE_TOURING, 2,
            toStart = true, lead = Rerouter.Lead.WHOLE)
        val engine = PolyEngine()
        val out = Rerouter(engine).reroute(stopsReq)
        assertTrue("found through ① and ②: $out", out is Rerouter.Found)
        assertTrue("one fresh request only, no way to the start", engine.calls.size == 1 && engine.calls[0].size == 3)
    }

    @Test fun aNewerRequest_dropsTheOldWholeTour() {
        val nav = Navigator(session())
        val whole = shortTaken(nav)
        // off the short way: the off-route question computes a new way – the late whole tour belongs to the old request
        val steps = Trace.walk(-760.0 to 30.0, -760.0 to 500.0, speed = 5.0, t0Ms = 100_000).map { nav.onFix(it) }
        val newer = steps.mapNotNull { it.job }.firstOrNull()
        assertNotNull("an off-route search started", newer)
        assertFalse(newer!!.request.toStart)
        val shown = nav.session.active
        val prompt = nav.prompt
        val late = nav.onResult(whole.id, Rerouter(PolyEngine()).reroute(whole.request))
        assertFalse(late.lineChanged)
        assertEquals(shown, nav.session.active)
        assertEquals(prompt, nav.prompt)
    }

    @Test fun reachedMeanwhile_theWholeTourIsNotTaken() {
        val nav = Navigator(session())
        val whole = shortTaken(nav)
        // rode the short way to point ① quickly: reached – the line from the old position is no use any more
        Trace.walk(-780.0 to 30.0, 0.0 to 0.0, 200.0 to 0.0, speed = 6.0, t0Ms = 100_000).forEach { nav.onFix(it) }
        assertTrue(nav.session.reached)
        val shown = nav.session.active
        val late = nav.onResult(whole.id, Rerouter(PolyEngine()).reroute(whole.request))
        assertFalse(late.lineChanged)
        assertEquals(shown, nav.session.active)
    }

    /**
     * Field: one tap on „Zu ① führen“ said „Neue Route“ twice, 10 s apart – once for the short way, once when the whole
     * tour replaced it. One tap = one new route said; a later, real re-route still says it.
     */
    @Test fun oneGuideMeTap_saysNewRouteOnce_aLaterRerouteSaysItAgain() {
        val nav = Navigator(session())
        val g = VoiceGuide()
        val said = mutableListOf<Phrase>()
        var now = 0L
        fun tick(n: Int) = repeat(n) {
            now += 1_000
            val st = nav.state
            g.update(VoiceGuide.Input(now, st.line, st.version, 10.0 + now / 1_000.0, onRoute = true, speedMps = 5.0,
                bike = true, rerouted = st.session?.rerouted == true, wholeLead = st.wholeLead))?.let { said += it }
        }
        tick(15) // the plan's line: the start sentence
        assertTrue("started: $said", said.any { it is Phrase.Start })
        val whole = shortTaken(nav)
        tick(3)
        val out = Rerouter(PolyEngine()).reroute(whole.request) as Rerouter.Found
        assertTrue(nav.onResult(whole.id, out).lineChanged)
        tick(40)
        assertEquals("one tap, one „Neue Route“: $said", 1, said.count { it is Phrase.NewRoute })
        // a later, real re-route (a new line version, not the whole-tour swap) is said again
        val st = nav.state
        repeat(20) {
            now += 1_000
            g.update(VoiceGuide.Input(now, st.line.drop(1), st.version + 1, 60.0 + it, onRoute = true, speedMps = 5.0,
                bike = true, rerouted = true))?.let { p -> said += p }
        }
        assertEquals("a later re-route: $said", 2, said.count { it is Phrase.NewRoute })
    }
}
