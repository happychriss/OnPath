package com.onpath.app.cells

import com.onpath.app.routing.Activity
import com.onpath.app.routing.GeoPoint
import com.onpath.app.routing.OfflineCorridor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Browser tours load their maps by themselves, step 1 (captain 2026-12-06): the count – corridor areas per browser tour
 * (T4's corridor, a multi-day tour's 10 km), on the phone / missing / asked for, bytes, the different missing areas over
 * all tours, and the "≈ n days at 40 new a day" – and that it asks for nothing.
 */
class BrowserToursMapsTest {
    private class Cells(val installed: Set<CellId> = emptySet(), val queued: Set<CellId> = emptySet(),
                        val sizes: Map<CellId, Long> = emptyMap()) : CellSource {
        val requests = ArrayList<List<CellId>>()
        override fun cellsAround(p: GeoPoint, radiusM: Double) = CellId.near(p, radiusM)
        override fun cellsAlong(line: List<GeoPoint>, corridorM: Double) = CellId.alongLine(line, corridorM)
        override fun missing(cells: List<CellId>) = cells.filter { it !in installed && it !in queued }
        override fun hasDetailedMap(p: GeoPoint) = CellId.at(p) in installed
        override fun request(cells: List<CellId>, reason: CellReason, ownPoint: Boolean): List<CellId> { requests += cells; return cells }
        override fun installedAmong(cells: List<CellId>) = cells.filter { it in installed }
        override fun knownSize(c: CellId) = sizes[c]
        override fun markUsed(cells: Collection<CellId>) { error("the count marks nothing used") }
        override val downloadsAvailable = true
    }

    /** Meran → Bozen, ~25 km, a point every ~1 km. */
    private val meranBozen = (0..25).map { GeoPoint(46.67 - it * (46.67 - 46.50) / 25, 11.16 + it * (11.35 - 11.16) / 25) }
    /** A short loop in Meran's area. */
    private val meranLoop = listOf(GeoPoint(46.67, 11.16), GeoPoint(46.69, 11.18), GeoPoint(46.67, 11.20), GeoPoint(46.67, 11.16))

    @Test fun aboutFortyNewAreasPerPhoneAndDay() {
        assertEquals(40, BrowserToursMaps.NEW_AREAS_PER_PHONE_DAY)
        assertEquals(0, BrowserToursMaps.daysFor(0))
        assertEquals(1, BrowserToursMaps.daysFor(1))
        assertEquals(1, BrowserToursMaps.daysFor(40))
        assertEquals(2, BrowserToursMaps.daysFor(41))
        assertEquals("flow page §2h: ≈ 300 different areas ≈ 8 days", 8, BrowserToursMaps.daysFor(300))
    }

    @Test fun theCorridorIsT4sForADayAndTenKilometresForAMultiDayTour() {
        val c = Cells()
        val hike = BrowserToursMaps.TourLine(1, meranBozen, Activity.HIKE, multiDay = false)
        assertEquals(CellTriggers(c).corridorOf(meranBozen, Activity.HIKE), BrowserToursMaps.corridorOf(hike, c))
        val bike = hike.copy(activity = Activity.MTB)
        assertEquals(CellId.alongLine(meranBozen, OfflineCorridor.BIKE_M), BrowserToursMaps.corridorOf(bike, c))
        assertEquals("unknown activity = the largest", BrowserToursMaps.corridorOf(bike, c), BrowserToursMaps.corridorOf(hike.copy(activity = null), c))
        assertEquals("a multi-day bike trip: 10 km", CellId.alongLine(meranBozen, TourCorridor.CORRIDOR_M), BrowserToursMaps.corridorOf(bike.copy(multiDay = true), c))
        assertTrue(BrowserToursMaps.corridorOf(hike.copy(line = meranBozen.take(1)), c).isEmpty())
    }

    @Test fun eachTourItsAreasAndTheDifferentMissingOnesOverAllToursAndNothingIsAsked() {
        val day = CellId.alongLine(meranBozen, OfflineCorridor.HIKE_M)
        val loop = CellId.alongLine(meranLoop, OfflineCorridor.HIKE_M)
        assertTrue("the loop shares areas with the day tour", loop.all { it in day })
        val have = day.first()
        val asked = day.last().takeIf { it != have }!!
        val c = Cells(installed = setOf(have), queued = setOf(asked), sizes = mapOf(asked to 3_000_000L))
        val count = BrowserToursMaps.count(listOf(
            BrowserToursMaps.TourLine(7, meranBozen, Activity.HIKE, multiDay = false),
            BrowserToursMaps.TourLine(9, meranLoop, Activity.HIKE, multiDay = false, stopsOnly = true),
        ), c)
        assertTrue("a count asks for nothing", c.requests.isEmpty())
        val t7 = count.tours[0]
        assertEquals(day.size, t7.areas)
        assertEquals(1, t7.onPhone)
        assertEquals(day - have, t7.missing)
        assertEquals(1, t7.asked)
        assertEquals((day.size - 2) * TourCorridor.CELL_BYTES + 3_000_000L, t7.bytes)
        assertEquals(loop.size, count.tours[1].areas)
        // shared areas count once
        assertEquals(day.size, count.differentAreas)
        assertEquals(day.size - 1, count.differentMissing)
        assertEquals(1, count.differentAsked)
        assertEquals(t7.bytes, count.missingBytes)
        assertEquals(1, count.stopsOnly)
        assertEquals(0, count.multiDay)
    }

    @Test fun oneSummaryLineAndAtMostThreeDetailLines() {
        val c = Cells()
        val tours = (1L..5L).map { BrowserToursMaps.TourLine(it, meranBozen.take(2 + it.toInt() * 5), Activity.HIKE, multiDay = it == 5L) }
        val count = BrowserToursMaps.count(tours, c)
        val n = count.differentMissing
        assertEquals("Browser tours' maps (count only, nothing asked): 5 tour(s) (1 multi-day, 0 line = stops) – $n different area(s), " +
            "0 on the phone, $n missing (0 asked for already) ≈ ${(n * TourCorridor.CELL_BYTES + 500_000) / 1_000_000} MB; " +
            "≈ ${BrowserToursMaps.daysFor(n)} day(s) at 40 new/day if none is built yet", BrowserToursMaps.summary(count))
        val details = BrowserToursMaps.details(count)
        assertEquals(BrowserToursMaps.DETAIL_LINES, details.size)
        val most = count.tours.maxBy { it.missing.size }
        assertTrue(details[0], details[0].startsWith("Browser tour ${most.id}"))
        assertTrue("nothing missing, no detail lines", BrowserToursMaps.details(BrowserToursMaps.count(tours, Cells(installed = CellId.alongLine(meranBozen, 20_000.0).toSet()))).isEmpty())
    }
}
