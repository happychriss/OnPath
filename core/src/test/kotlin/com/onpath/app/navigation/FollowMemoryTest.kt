package com.onpath.app.navigation

import com.onpath.app.data.FollowFile
import com.onpath.app.data.TourPlan
import com.onpath.app.gpx.GpxWaypoint
import com.onpath.app.gpx.TrackPoint
import com.onpath.app.navigation.Trace.line
import com.onpath.app.navigation.Trace.pt
import com.onpath.app.routing.Activity
import com.onpath.app.testkit.ProblemsRule
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * Captain 2026-12-14: the navigation's files are no longer waited for, so the phone going off in the moment after a write can
 * lose them. After the restart that is never silent: the followed plan / track is saved → guidance from it again; else the
 * recording goes on and `lost` says so. A guidance the user ended, or an app that only crashed, never brings a route back.
 */
class FollowMemoryTest {
    @get:Rule val tmp = TemporaryFolder()
    @get:Rule val problems = ProblemsRule()

    private val store get() = FollowStore(tmp.root)
    private val points = listOf(pt(0.0, 0.0), pt(500.0, 0.0), pt(1000.0, 0.0))
    private val session = NavSession.start(NavKind.PLAN, "Höhenweg", Activity.MTB, 2, line(0.0 to 0.0, 1000.0 to 0.0), points,
        listOf("Start", "Hütte", null), setOf(1), trails = 1).copy(token = 7, reached = true, visited = setOf(0, 1))
    private val plan = TourPlan("Höhenweg", "MTB", 2, points.mapIndexed { i, p -> GpxWaypoint(p.lat, p.lon, listOf("Start", "Hütte", null)[i]) },
        setOf(1), session.original.map { TrackPoint(it.lat, it.lon, it.ele) }, distanceM = 1000.0, trails = 1)

    /** The trip file after the service followed [s] in boot [boot]. */
    private fun tripFile(s: NavSession?, boot: Int? = 4): String = JSONObject().also { o -> FollowMemory(boot).apply { follows(s) }.write(o) }.toString()

    private fun after(trip: String, boot: Int? = 5) = FollowMemory(boot).apply { read(JSONObject(trip)) }

    private fun FollowMemory.take(plan: TourPlan? = null, track: List<com.onpath.app.routing.GeoPoint>? = null) =
        take(store, { plan }, { n, c -> track?.takeIf { n == "Runde" && it.size == c } }) { n, l -> NavSession(NavKind.TRACK, n, Activity.HIKE, 1, l) }

    private fun lose() { File(tmp.root, NavSession.FILE).delete(); File(tmp.root, FollowFile.NAME).delete() }

    @Test fun phoneWentOff_fileGone_planSaved_guidanceIsBuiltAgainAndWritten() {
        val m = after(tripFile(session))
        val got = m.take(plan).session!!
        assertEquals(session.copy(version = 1), got)
        assertFalse(m.lost)
        assertEquals("both files are there again", got.token to got.active.size, store.load().let { it.session!!.token to it.follow!!.second.size })
        assertTrue("said in the problem log", problems.said("navigation").any { "saved plan" in it })
    }

    @Test fun anEmptyFileCountsAsLostToo_andOneOfTheTwoAlone() {
        store.appFollows(session, session.name, session.active)
        File(tmp.root, NavSession.FILE).writeText(""); File(tmp.root, FollowFile.NAME).writeText("")
        assertEquals(7L, after(tripFile(session)).take(plan).session!!.token)
        File(tmp.root, NavSession.FILE).delete() // the line alone: not "a track without stops", the plan is saved
        assertEquals(3, after(tripFile(session)).take(plan).session!!.stops.size)
        File(tmp.root, FollowFile.NAME).delete() // the session alone: it has the line
        assertEquals("Höhenweg", after(tripFile(session)).take(null).follow!!.first)
    }

    @Test fun notSaved_recordsOnAndSaysSo_untilTheNextRoute() {
        for (p in listOf(null, plan.copy(line = plan.waypoints.map { TrackPoint(it.lat, it.lon) }, distanceM = 0.0))) {
            lose()
            val m = after(tripFile(session))
            assertNull("no route, or never worked out (straight lines are none)", m.take(p).session)
            assertTrue(m.lost)
            store.appFollows(session, session.name, session.active)
            assertEquals(7L, m.take(p).session!!.token); assertFalse("a new route: over", m.lost)
        }
    }

    @Test fun aFollowedTrackIsFoundByItsNameAndPoints_neverThePlanBefore() {
        val t = NavSession(NavKind.TRACK, "Runde", Activity.HIKE, 1, line(0.0 to 0.0, 300.0 to 0.0), token = 9)
        assertEquals(t.original, after(tripFile(t)).take(plan, t.original).session!!.original)
        lose()
        val m = after(tripFile(t))
        assertNull(m.take(plan).session); assertTrue(m.lost)
    }

    @Test fun endedByTheUser_orOnlyCrashed_orRecordedOnly_orAnOlderVersion_bringsNothingBackAndSaysNothing() {
        for ((what, m) in listOf("ended / recorded only" to after(tripFile(null)), "a crash: no file = ended a moment ago" to after(tripFile(session), boot = 4),
            "an older version's trip file" to after("{\"tour\":1}"), "a new tour" to FollowMemory(5))) {
            assertNull(what, m.take(plan).session); assertFalse(what, m.lost); assertTrue(what, store.load().session == null)
        }
        assertTrue(problems.none())
    }

    /** Off within the first moment: not even what is followed was noted – the saved plan is proof enough, nothing else is said. */
    @Test fun offBeforeTheFirstNote_theSavedPlanIsFollowed() {
        val justStarted = JSONObject().also { FollowMemory(4).write(it) }.toString()
        assertEquals(1000.0, after(justStarted).take(plan).session!!.stops.last().alongM, 5.0)
        lose()
        val m = after(justStarted)
        assertNull(m.take(null).session); assertFalse(m.lost)
    }

    /** "Position → the points ahead": the tour's stop 0 is the plan's point 3 – the points before it are behind the rider. */
    @Test fun theStopsPassedAreThePlansPoints() {
        val ahead = session.copy(stops = session.stops.drop(2), firstNumber = 3, visited = emptySet())
        assertEquals(setOf(0, 1), after(tripFile(ahead)).take(plan).session!!.visited)
    }

    @Test fun theTripFileIsWrittenAgainOnlyWhenSomethingChanged() {
        val m = FollowMemory(4)
        assertTrue(m.follows(session)); assertFalse(m.follows(session.copy(version = 9)))
        assertTrue(m.follows(session.copy(visited = setOf(0, 1, 2)))); assertTrue(m.follows(null)); assertFalse(m.follows(null))
    }
}
