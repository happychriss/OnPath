package com.onpath.app.navigation

import com.onpath.app.data.Geo
import com.onpath.app.navigation.Trace.fix
import com.onpath.app.navigation.Trace.line
import com.onpath.app.navigation.Trace.pt
import com.onpath.app.navigation.Trace.walk
import com.onpath.app.routing.Activity
import com.onpath.app.routing.GeoPoint
import com.onpath.app.routing.RouteResult
import com.onpath.app.routing.Share
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ActivityCheckTest {
    /** East 1 km, then north 1 km; stops at the start, the corner and the end. */
    private val route = line(0.0 to 0.0, 1000.0 to 0.0, 1000.0 to 1000.0)
    /** On the route already (the rest starts at the position). */
    private fun session() = fresh().copy(reached = true)
    /** Just started, never on the route yet (NavSession.start: reached = false). */
    private fun fresh() = NavSession.start(NavKind.PLAN, "Test", Activity.HIKE, 3, route,
        listOf(pt(0.0, 0.0), pt(1000.0, 0.0), pt(1000.0, 1000.0)), names = listOf(null, "Hut", "Peak"))
    /** Field bug 2026-11-07: at home, ~700 km from the plan. */
    private val home = GeoPoint(51.16985, 6.92581) // Hilden, a bus stop

    private fun result(points: List<GeoPoint>, ways: List<Share> = emptyList(), surfaces: List<Share> = emptyList()) =
        RouteResult(points, Geo.length(points), 0.0, 0.0, 0.0, ways, surfaces)

    // ---- what is routed --------------------------------------------------------------------------------------

    @Test fun restAtTheStartGoesThroughAllStopsAhead() {
        val r = ActivityCheck.rest(session(), 0.0, pt(0.0, 0.0))!!
        assertEquals(3, r.waypoints.size) // position, corner, end – the start is passed
        assertEquals(listOf("Hut", "Peak"), r.stops.map { it.name })
        assertEquals(2000.0, Geo.length(r.line), 5.0)
    }

    @Test fun restAfterTheCornerDropsThePassedStop() {
        val r = ActivityCheck.rest(session(), 1300.0, pt(1000.0, 300.0))!!
        assertEquals(listOf("Peak"), r.stops.map { it.name })
        assertEquals(2, r.waypoints.size)
        assertEquals(700.0, Geo.length(r.line), 5.0)
    }

    @Test fun visitedStopsStayPassedAndNothingLeftAtTheEnd() {
        val s = session().copy(visited = setOf(1))
        assertEquals(listOf("Peak"), ActivityCheck.rest(s, 500.0, pt(500.0, 0.0))!!.stops.map { it.name })
        assertNull(ActivityCheck.rest(session(), 1990.0, pt(1000.0, 990.0)))
    }

    @Test fun onAWayBackTheSkippedStopStaysSkipped() {
        // a new route was taken that rejoins north of the corner (the "Hut" stop is skipped)
        val leg = line(800.0 to 200.0, 1000.0 to 300.0)
        val s = session().copy(current = RerouteTargets.splice(leg, NavLine(route), 1300.0), spliceAtM = Geo.length(leg),
            resumeAlongM = 1300.0, leftAtM = 800.0)
        val r = ActivityCheck.rest(s, 50.0, pt(850.0, 220.0))!!
        assertEquals(listOf("Peak"), r.stops.map { it.name })
    }

    @Test fun aTrackKeepsItsShapeThroughVias() {
        val long = line(0.0 to 0.0, 10_000.0 to 0.0, stepM = 50.0)
        val s = NavSession.start(NavKind.TRACK, "GPX", Activity.HIKE, 3, long).copy(reached = true)
        val r = ActivityCheck.rest(s, 1000.0, pt(1000.0, 0.0))!!
        // 9 km left: vias every 2 km (3, 5, 7 km – none within 1 km of the end) and the end
        assertEquals(1 + 3 + 1, r.waypoints.size)
        assertTrue(r.stops.isEmpty())
    }

    // ---- never on the route yet (field bug 2026-11-07, tour 207: Hilden, plan in Meran) ----------------------------

    @Test fun farFromARouteNeverReachedTheRestIsTheWholePlanNotFromThePosition() {
        // the owner at home 700 km away, Los geht's pressed, then Hike T1 → T5: every row routed Hilden → Meran (15 s
        // timeout each) – the position must never be the first waypoint while the route was never reached
        val r = ActivityCheck.rest(fresh(), 0.0, home)!!
        assertEquals("the plan's start first, not the position", pt(0.0, 0.0), r.waypoints.first())
        assertFalse(r.waypoints.contains(home))
        assertEquals(3, r.waypoints.size)
        assertEquals(listOf(null, "Hut", "Peak"), r.stops.map { it.name })
        assertEquals(2000.0, Geo.length(r.line), 5.0)
    }

    @Test fun neverReachedButAStopVisitedStartsAtTheFirstStopNotVisited() {
        val r = ActivityCheck.rest(fresh().copy(visited = setOf(0)), 0.0, home)!!
        assertEquals(listOf("Hut", "Peak"), r.stops.map { it.name })
        assertEquals(pt(1000.0, 0.0), r.waypoints.first())
        assertEquals(1000.0, Geo.length(r.line), 10.0)
    }

    @Test fun neverReachedOnlyTheDestinationLeftRoutesFromTheStopBefore() {
        val r = ActivityCheck.rest(fresh().copy(visited = setOf(0, 1)), 0.0, home)!!
        assertEquals(listOf(pt(1000.0, 0.0), pt(1000.0, 1000.0)), r.waypoints)
    }

    @Test fun ledThereTheRestIsThePlansOwnLineNotTheWayThere() {
        // "Guide me": the followed line is position → start → the plan; the check still routes only the plan
        val lead = line(-5000.0 to 0.0, 0.0 to 0.0, 1000.0 to 0.0, 1000.0 to 1000.0)
        val s = fresh().copy(current = lead, lead = true)
        val r = ActivityCheck.rest(s, 100.0, pt(-4900.0, 0.0))!!
        assertEquals(pt(0.0, 0.0), r.waypoints.first())
        assertEquals(2000.0, Geo.length(r.line), 5.0)
    }

    @Test fun aTrackNeverReachedStartsAtItsStart() {
        val long = line(0.0 to 0.0, 10_000.0 to 0.0, stepM = 50.0)
        val r = ActivityCheck.rest(NavSession.start(NavKind.TRACK, "GPX", Activity.HIKE, 3, long), 0.0, home)!!
        assertEquals(pt(0.0, 0.0), r.waypoints.first())
        assertEquals(10_000.0, Geo.length(r.line), 20.0)
    }

    @Test fun onTheRouteFarOffTheRestStillStartsAtThePosition() {
        // reached once, then far off: the way back from where one is stays the rule (re-route)
        val off = pt(500.0, 400.0)
        val r = ActivityCheck.rest(session(), 500.0, off)!!
        assertEquals(off, r.waypoints.first())
    }

    // ---- does it fit -----------------------------------------------------------------------------------------

    @Test fun sameWayFits() {
        val rest = NavLine(route).restFrom(500.0)
        val f = ActivityCheck.evaluate(rest, Activity.MTB, 3, result(rest))
        assertTrue(f.fits)
        assertEquals(0.0, f.extraM, 1.0)
        assertTrue(f.timeS > 0)
    }

    @Test fun aDetourMeansThePartIsNotSuitedForThatActivity() {
        val rest = NavLine(route).restFrom(0.0)
        // the bike router takes another way: most of both legs (~1.5 km) are not used by it
        val bike = line(0.0 to 0.0, 300.0 to 0.0, 1300.0 to 300.0, 1300.0 to 1000.0, 1000.0 to 1000.0)
        assertEquals(1500.0, ActivityCheck.avoidedM(rest, bike), 150.0)
        val f = ActivityCheck.evaluate(rest, Activity.BIKE_TREKKING, 3, result(bike))
        assertFalse(f.fits)
        assertTrue(f.problems.first(), f.problems.first().endsWith("not suited for gravelbikes"))
        assertTrue(f.extraM > 0)
    }

    @Test fun smallDifferencesAreNoise() {
        val rest = NavLine(route).restFrom(0.0)
        val almost = line(0.0 to 0.0, 1000.0 to 0.0, 1000.0 to 900.0, 1040.0 to 940.0, 1000.0 to 1000.0)
        assertTrue(ActivityCheck.evaluate(rest, Activity.MTB, 3, result(almost)).fits)
    }

    @Test fun stepsAreAProblemForBikesOnly() {
        val rest = NavLine(route).restFrom(0.0)
        val ways = listOf(Share("path", 1960.0), Share("steps", 40.0))
        val mtb = ActivityCheck.evaluate(rest, Activity.MTB, 3, result(rest, ways))
        assertEquals(listOf("steps 40 m"), mtb.problems)
        assertTrue(ActivityCheck.evaluate(rest, Activity.HIKE, 3, result(rest, ways)).fits)
    }

    @Test fun roadBikesWarnAboutUnpavedHikersAboutBusyRoads() {
        val rest = NavLine(route).restFrom(0.0)
        val surf = listOf(Share("asphalt", 1200.0), Share("gravel", 800.0))
        assertEquals(listOf("800 m unpaved"), ActivityCheck.evaluate(rest, Activity.BIKE_TOURING, 3, result(rest, surfaces = surf)).problems)
        // E-bike routes with touring.brf, so it is checked like the touring bike
        assertEquals(listOf("800 m unpaved"), ActivityCheck.evaluate(rest, Activity.EBIKE, 3, result(rest, surfaces = surf)).problems)
        // gravel is fine for a trekking bike
        assertTrue(ActivityCheck.evaluate(rest, Activity.BIKE_TREKKING, 3, result(rest, surfaces = surf)).fits)
        val ways = listOf(Share("busy_road", 1500.0), Share("path", 500.0))
        assertEquals(listOf("1.5 km busy road"), ActivityCheck.evaluate(rest, Activity.HIKE, 3, result(rest, ways)).problems)
    }

    @Test fun hikingNamesTheSacLimit() {
        assertEquals("hiking (T4)", ActivityCheck.who(Activity.HIKE, 4))
        assertEquals("Hike T3", NavText.activityName(Activity.HIKE, 3))
        assertEquals("MTB", NavText.activityName(Activity.MTB, 3))
    }

    // ---- the switch question (Navigator) ---------------------------------------------------------------------

    private fun proposal(from: Pair<Double, Double>): NavSession {
        val l = line(from, 1000.0 to 300.0, 1000.0 to 1000.0)
        return NavSession.start(NavKind.PLAN, "Test", Activity.BIKE_TREKKING, 3, l, listOf(l.first(), pt(1000.0, 1000.0)))
    }

    @Test fun switchQuestionStaysOnTheRouteUntilAnsweredThenTheTourIsForTheNewActivity() {
        val nav = Navigator(fresh())
        walk(0.0 to 0.0, 600.0 to 0.0).forEach { nav.onFix(it) }
        nav.proposeSwitch(proposal(600.0 to 0.0), 1800.0)
        val q = nav.prompt as NavPrompt.Question
        assertNotNull(q.switch)
        assertEquals("New route for Gravelbike", NavText.title(q))
        assertTrue(NavText.question(q), NavText.question(q).startsWith("Rest of the route"))
        // walking on along the route (on route!) does not clear it – nothing disappears by itself
        walk(600.0 to 0.0, 700.0 to 0.0, t0Ms = 1_000_000).forEach { nav.onFix(it) }
        assertEquals(q, nav.prompt)
        val v0 = nav.session.version
        val step = nav.take(q.id)
        assertTrue(step.lineChanged && step.activityChanged)
        assertNull(nav.prompt)
        assertEquals(Activity.BIKE_TREKKING, nav.session.activity)
        assertEquals(Activity.BIKE_TREKKING, nav.state.session?.activity)
        assertFalse(nav.session.rerouted) // the new line is the original now: no grey line of the wrong activity
        assertEquals(v0 + 1, nav.session.version)
        assertEquals(q.line, nav.state.line)
    }

    /**
     * Field bug 2026-11-06 (owner: Bike → Hike during a tour, "Take new route" – the navigation stayed as it was): the
     * proposal comes from the app without a session token, the service then saw the taken switch as a re-route of an
     * older line (NavSession.mayOverwrite) and loaded the old session back. The switch keeps the running session's token.
     */
    @Test fun aTakenSwitchKeepsTheRunningSessionsTokenSoTheServiceSavesIt() {
        val running = fresh().copy(token = 1_762_000_000_000L)
        val nav = Navigator(running)
        walk(0.0 to 0.0, 600.0 to 0.0).forEach { nav.onFix(it) }
        nav.proposeSwitch(proposal(600.0 to 0.0), 1800.0)
        val q = nav.prompt as NavPrompt.Question
        assertTrue(nav.take(q.id).activityChanged)
        assertEquals(Activity.BIKE_TREKKING, nav.session.activity)
        assertEquals(running.token, nav.session.token)
        // what RecordingService.handle asks before it writes nav-session.json (the file holds the running session)
        assertTrue(NavSession.mayOverwrite(running.token, nav.session.token))
    }

    /** Chriss 2026-12-27: the same way for the new activity is no question – switched at once, a calm line says so. */
    @Test fun theSameWayIsSwitchedWithoutAQuestion() {
        val nav = Navigator(fresh())
        walk(0.0 to 0.0, 600.0 to 0.0).forEach { nav.onFix(it) }
        val step = nav.proposeSwitch(proposal(600.0 to 0.0), 1800.0, sameWay = true)
        assertTrue(step.lineChanged && step.activityChanged)
        assertNull(nav.prompt)
        assertEquals(Activity.BIKE_TREKKING, nav.session.activity)
        assertEquals("Gravelbike · same route", AutoReplan.line(nav.state.autoReplan!!))
        assertFalse("no „New route“ from the voice", nav.session.rerouted)
    }

    @Test fun keepClosesTheSwitchQuestionAndNothingChanges() {
        val nav = Navigator(fresh())
        walk(0.0 to 0.0, 600.0 to 0.0).forEach { nav.onFix(it) }
        nav.proposeSwitch(proposal(600.0 to 0.0), 1800.0)
        val q = nav.prompt as NavPrompt.Question
        val s = nav.keep(q.id)
        assertFalse(s.lineChanged)
        assertNull(nav.prompt)
        assertEquals(Activity.HIKE, nav.session.activity)
    }

    @Test fun keepWhileOffRouteGoesBackToTheWayBackQuestion() {
        val nav = Navigator(fresh())
        walk(0.0 to 0.0, 1000.0 to 0.0, 1150.0 to 0.0).forEach { nav.onFix(it) }
        assertEquals(NavPrompt.Searching, nav.prompt)
        nav.proposeSwitch(proposal(1150.0 to 0.0), 1800.0)
        val q = nav.prompt as NavPrompt.Question
        // a stale way-back result does not replace the switch question
        val stale = nav.onResult(1, Rerouter.Failed(Rerouter.Reason.NO_WAY, "x", 1))
        assertFalse(stale.vibrate)
        assertEquals(q, nav.prompt)
        val s = nav.keep(q.id)
        assertNotNull(s.job)
        assertEquals(NavPrompt.Searching, nav.prompt)
    }

    @Test fun switchedSessionSurvivesJson() {
        val nav = Navigator(fresh())
        nav.onFix(fix(0.0, 0.0, 0))
        nav.proposeSwitch(proposal(0.0 to 0.0), 1800.0)
        nav.take((nav.prompt as NavPrompt.Question).id)
        val back = NavSessionStore.fromJson(NavSessionStore.toJson(nav.session))!!
        assertEquals(Activity.BIKE_TREKKING, back.activity)
        assertEquals(2, back.stops.size)
    }
}
