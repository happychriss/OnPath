package com.onpath.app.ui

import com.onpath.app.ui.ProfileFill.Run
import com.onpath.app.routing.PlanPointRow
import com.onpath.app.routing.PointRole
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The profile's fill (Chriss 2026-12-26, "Kräftiges Grün"): the four steepness steps as stretches under the line. */
class ProfileFillTest {
    @Test fun equalNeighboursAreOneStretch() =
        assertEquals(listOf(Run(0, 0, 2), Run(3, 2, 4), Run(1, 4, 5)), ProfileFill.runs(intArrayOf(0, 1, 2, 3, 4, 5), listOf(0, 0, 3, 3, 1)))

    @Test fun aShortSteepBitStaysVisibleOnALongRoute() =
        assertEquals(listOf(Run(0, 0, 1), Run(3, 1, 2), Run(0, 2, 3)), ProfileFill.runs(intArrayOf(0, 10, 20, 30), List(30) { if (it == 14) 3 else 0 }))

    @Test fun theStretchesCoverTheWholeWay() {
        val keep = intArrayOf(0, 3, 4, 9, 15, 16, 20)
        val runs = ProfileFill.runs(keep, List(20) { it * 7 % 4 })
        assertEquals(0, runs.first().from); assertEquals(keep.lastIndex, runs.last().to)
        runs.zipWithNext().forEach { (a, b) -> assertEquals(a.to, b.from); assertTrue(a.cls != b.cls) }
    }

    @Test fun tinyProfilesNeverThrow() {
        assertEquals(emptyList<Run>(), ProfileFill.runs(IntArray(0), emptyList()))
        assertEquals(emptyList<Run>(), ProfileFill.runs(intArrayOf(0), emptyList()))
        assertEquals(listOf(Run(0, 0, 1)), ProfileFill.runs(intArrayOf(0, 1), emptyList()))
        // the points on it: none without a route line; start, stops with the map's numbers, the goal – a round trip ends at its flag
        fun row(i: Int, role: PointRole, atM: Double?, loop: Boolean = false) = PlanPointRow(i, role, "x", null, atM == null, loop, atM)
        assertEquals(emptyList<ProfileMark>(), profileMarks(listOf(row(0, PointRole.START, null), row(1, PointRole.GOAL, null))))
        assertEquals(listOf(ProfileMark(700.0, 2, false), ProfileMark(0.0, 1, false, start = true), ProfileMark(2_000.0, 3, true)),
            profileMarks(listOf(row(0, PointRole.START, 0.0), row(1, PointRole.STOP, 700.0), row(2, PointRole.GOAL, 2_000.0))))
        assertEquals(listOf(2 to false, 3 to false, 1 to false, 4 to true),
            profileMarks(listOf(row(0, PointRole.START, 0.0, loop = true), row(1, PointRole.STOP, 700.0), row(2, PointRole.STOP, 900.0))).map { it.number to it.goal })
    }
}
