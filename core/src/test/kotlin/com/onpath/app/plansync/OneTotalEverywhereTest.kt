package com.onpath.app.plansync

import com.onpath.app.data.MultiDay
import com.onpath.app.data.Tour
import com.onpath.app.data.TourKind
import com.onpath.app.gpx.GpxWaypoint
import com.onpath.app.routing.Activity
import com.onpath.app.routing.DayFacts
import com.onpath.app.routing.DayTable
import com.onpath.app.routing.GeoPoint
import com.onpath.app.routing.NightMark
import com.onpath.app.routing.PlanCode
import com.onpath.app.routing.PlannedNumbers
import com.onpath.app.routing.TourDay
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.Locale

/**
 * One number everywhere: a trip with days shows the SUM OF THE SHOWN day values – the trip's header, its
 * tile in My routes and the day table's „Gesamt“ say the same, so 13 + 16 is 29 (never 30) and the ↑ adds up as well.
 */
class OneTotalEverywhereTest {
    private val saved = Locale.getDefault()
    @After fun back() = Locale.setDefault(saved)

    private fun day(n: Int, up: Double, s: Double) = TourDay(n, 0.0, 0.0, 40_000.0, up, 0.0, s, null, emptySet())

    private fun text(t: PlannedNumbers.Trip) = PlannedNumbers.shown(t.timeS) to Math.round(t.ascentM)

    @Test fun tripHeaderTileAndTableTotalAreTheSumOfTheShownDays() {
        Locale.setDefault(Locale.GERMANY)
        // days 13 min (780 s) and 16 min (960 s); the whole line is 30.25 min and 1031 m up, the days 520.4 + 510.4 -> 520 + 510
        val days = listOf(day(1, 520.4, 780.0), day(2, 510.4, 960.0))
        val total = DayTable.total(days)
        assertEquals("table total adds the shown days", "29 min", total.time)
        assertEquals("table total adds the shown days", "↑ 1.030 m", total.up)

        // the trip header: the days when it has them
        val header = PlannedNumbers.trip(days, 1815.0, 1031.0)
        assertEquals("29 min" to 1030L, text(header))

        // the tile: a stored trip (whole line 1815 s / 1031 m) whose days came with their numbers
        val a = GeoPoint(48.1, 11.5); val b = GeoPoint(48.8, 10.6); val c = GeoPoint(49.2, 10.2)
        val facts = listOf(DayFacts(40_000, 520, 0, 780), DayFacts(40_000, 510, 0, 960))
        val stops = listOf(a, b, c).map { GpxWaypoint(it.lat, it.lon, null) }
        val bare = Tour(1, TourKind.PLANNED, "MV", 0L, Activity.BIKE_TOURING.name, 2, 80_000.0, 1031.0, 1000.0, 1815.0, "done",
            stops, uuid = "u", days = MultiDay(2, nights = mapOf(1 to NightMark.OVERNIGHT), overviewLine = true))
        val md = bare.days!!.copy(facts = facts, dayKeys = PlanCode.dayKeys(RouteItems.planOf(bare)!!), overviewLine = true)
        val tour = bare.copy(days = md)
        assertEquals("the tile is the same as the header", text(header), text(PlannedNumbers.ofTour(tour)))
        assertEquals("29 min" to 1030L, text(PlannedNumbers.ofTour(tour)))
    }
}
