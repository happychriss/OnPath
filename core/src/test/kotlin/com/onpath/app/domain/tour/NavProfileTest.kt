package com.onpath.app.domain.tour

import com.onpath.app.navigation.NavKind
import com.onpath.app.navigation.NavSession
import com.onpath.app.navigation.NavStop
import com.onpath.app.routing.Activity
import com.onpath.app.routing.GeoPoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Navigate's whole-way profile (Chriss 2026-12-12): where the mark stands, how much is pale, which stops it shows. */
class NavProfileTest {
    private val p = GeoPoint(46.6, 11.1)
    private fun session(vararg stops: Double, visited: Set<Int> = emptySet(), skipped: Set<Int> = emptySet(), kind: NavKind = NavKind.PLAN) =
        NavSession(kind, "Plan", Activity.HIKE, 2, listOf(p, p), stops.map { NavStop(p, it, null) },
            visited = visited + skipped, skipped = skipped)

    @Test fun theMarkStandsWhereTheWalkerIsOnTheWholeLine() {
        assertEquals(3_000.0, NavProfile.doneM(totalM = 10_000.0, remainingM = 7_000.0), 0.01)
        assertEquals(0.3f, NavProfile.doneShare(3_000.0, 10_000.0), 0.0001f)
        assertEquals("at the start nothing is pale", 0f, NavProfile.doneShare(NavProfile.doneM(10_000.0, 10_000.0), 10_000.0), 0f)
        assertEquals("at the goal all of it", 1f, NavProfile.doneShare(NavProfile.doneM(10_000.0, 0.0), 10_000.0), 0f)
        // the line's measure and the remaining one disagree by a few metres: never outside the profile
        assertEquals(0.0, NavProfile.doneM(10_000.0, 10_004.0), 0.0)
        assertEquals(1f, NavProfile.doneShare(10_050.0, 10_000.0), 0f)
        assertEquals("no line: nothing done", 0f, NavProfile.doneShare(0.0, 0.0), 0f)
    }

    @Test fun thePlansStopsStayAtTheirPlacesAlsoWhenReachedTheLeftOutOneGoes() {
        val s = session(0.0, 1_200.0, 3_000.0, 5_000.0, visited = setOf(1), skipped = setOf(2))
        val m = NavProfile.marks(s)
        assertEquals("the start is the profile's left end, the left-out stop 3 is not on the line",
            listOf(NavProfile.Mark(1_200.0, 2, false), NavProfile.Mark(5_000.0, 4, true)), m)
    }

    @Test fun aFollowedTrackHasNoStops() {
        assertTrue(NavProfile.marks(session(0.0, 2_000.0, kind = NavKind.TRACK)).isEmpty())
    }
}
