package com.onpath.app.ui.sync

import com.onpath.app.cells.BrowserToursLoad
import com.onpath.app.cells.BrowserToursLoad.Offline
import com.onpath.app.cells.CellId
import com.onpath.app.cells.CellReason
import com.onpath.app.cells.CellSource
import com.onpath.app.data.Tour
import com.onpath.app.data.TourKind
import com.onpath.app.gpx.GpxWaypoint
import com.onpath.app.gpx.TrackPoint
import com.onpath.app.routing.GeoPoint
import com.onpath.app.testkit.JdbcTours
import com.onpath.app.testkit.ProblemsRule
import com.onpath.app.time.TourTimes
import com.onpath.app.ui.routes.PlannedRow
import com.onpath.app.ui.routes.ToursStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/**
 * Browser tours load their maps by themselves, step 2 (owner + captain 2026-12-06): the queue's runs on fakes – the setting
 * „nur WLAN“, a 300 MB tour only on Wi-Fi unless tapped, 2 GB stay free and it goes on once there is space, 40 areas a day over
 * all tours (the rest the next day, kept over a restart), areas kept beside the plan's corridor, and each row's ✓ / ⟳ / ⚠.
 * Nothing real is loaded: the map areas are a fake that records requests.
 */
class BrowserToursQueueTest {
    @get:Rule val problems = ProblemsRule()
    private val db = JdbcTours()
    @After fun close() = db.close()

    /** The map areas: a corridor per tour (by its first point), what is installed / queued, every request. */
    private class Areas : CellSource {
        val corridors = HashMap<Double, List<CellId>>()
        val installed = HashSet<CellId>()
        val queued = LinkedHashSet<CellId>()
        val requests = ArrayList<List<CellId>>()
        var size: Long? = null
        var keep = emptySet<CellId>(); var wifiOnly = emptySet<CellId>()
        override fun cellsAround(p: GeoPoint, radiusM: Double) = CellId.near(p, radiusM)
        override fun cellsAlong(line: List<GeoPoint>, corridorM: Double) = corridors[line.first().lat] ?: CellId.alongLine(line, corridorM)
        override fun missing(cells: List<CellId>) = cells.filter { it !in queued && it !in installed }
        override fun hasDetailedMap(p: GeoPoint) = false
        override fun installedAmong(cells: List<CellId>) = cells.filter { it in installed }
        override fun knownSize(c: CellId) = size
        override fun request(cells: List<CellId>, reason: CellReason, ownPoint: Boolean): List<CellId> {
            assertEquals(CellReason.CORRIDOR, reason); assertTrue("quietly, never the own point", !ownPoint)
            requests += cells; return cells.filter { queued.add(it) }
        }
        override fun browserTours(keep: Set<CellId>, wifiOnly: Set<CellId>) { this.keep = keep; this.wifiOnly = wifiOnly }
        override fun markUsed(cells: Collection<CellId>) {}
        override val downloadsAvailable = true
        fun asked() = requests.flatten().toSet()
    }

    private val areas = Areas()
    private var nextLat = 40.0
    /** A browser tour (routed: more line points than stops) whose corridor is [n] areas of its own. */
    private fun tour(n: Int): Pair<Long, List<CellId>> {
        val lat = nextLat; nextLat += 1.0
        val corridor = (0 until n).map { CellId.at(GeoPoint(lat + it * 0.01, 5.0 + it * 0.4))!! }.distinct()
        check(corridor.size == n) { "areas not distinct" }
        areas.corridors[lat] = corridor
        val line = (0..4).map { TrackPoint(lat + it * 0.001, 5.0, 0.0) }
        val id = db.insertTour(TourKind.PLANNED, "Tour $lat", "HIKE", 2, listOf(line),
            listOf(GpxWaypoint(line.first().lat, 5.0, null), GpxWaypoint(line.last().lat, 5.0, null)))
        return id to corridor
    }

    private val store = object : ToursStore {
        override fun getTour(id: Long) = db.getTour(id)
        override fun loadSegments(id: Long) = db.loadSegments(id)
        override fun insertPlanned(name: String, row: PlannedRow): Long = error("not used")
        override fun replacePlanned(id: Long, row: PlannedRow): Boolean = error("not used")
        override fun rename(id: Long, name: String) = db.rename(id, name)
        override fun setFavourite(id: Long, favourite: Boolean) = db.setFavourite(id, favourite)
        override fun planPoints(id: Long): List<GpxWaypoint>? = null
        override fun tourTimes(): Map<Long, TourTimes> = emptyMap()
        override fun listTours(): List<Tour> = db.listTours().sortedBy { it.id } // the queue's order: as listed
        override fun getTourPlan(id: Long): com.onpath.app.data.TourPlan? = null
    }

    private var net = BrowserToursLoad.Net(wifiOnly = false, unmetered = true)
    private var free: Long? = null
    private var day = "2026-12-06"
    private val dayCount = BrowserToursLoad.MemoryDayCount()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
    private fun queue() = ToursMapCount(store, { areas }, scope, Dispatchers.Unconfined, { net }, { free }, dayCount, { day })
    private val q = queue()

    private fun state(id: Long) = q.maps[id]?.offline

    @Test fun underTheSettingWifiOnlyNothingLoadsOnMobileDataThenOnWifi() {
        val (id, corridor) = tour(3)
        net = BrowserToursLoad.Net(wifiOnly = true, unmetered = false)
        q.afterPass(true)
        assertTrue("nothing asked on mobile data", areas.requests.isEmpty())
        assertEquals(Offline.MISSING, state(id))
        net = net.copy(unmetered = true)
        q.afterPass(false) // a later pass: it waited, so it looks again
        assertEquals(corridor.toSet(), areas.asked())
        assertEquals(Offline.LOADING, state(id))
        assertEquals("kept beside the plan's corridor", corridor.toSet(), areas.keep)
        areas.installed += corridor; q.recheck() // the areas came (a new map generation)
        assertEquals(Offline.READY, state(id))
    }

    /** Captain 2026-12-06: Wi-Fi arriving starts what waits for it at once – on the network signal MapCells already has, no sync pass, no timer. */
    @Test fun wifiArrivingLoadsWhatWaitsForItWithoutASyncPass() {
        val (id, corridor) = tour(3)
        net = BrowserToursLoad.Net(wifiOnly = true, unmetered = false)
        q.afterPass(true)
        assertTrue(areas.requests.isEmpty())
        q.networkChanged() // a change that is no Wi-Fi (signal, another mobile cell): nothing
        assertTrue(areas.requests.isEmpty())
        net = net.copy(unmetered = true)
        q.networkChanged()
        assertEquals(corridor.toSet(), areas.asked())
        assertEquals(Offline.LOADING, state(id))
        val n = areas.requests.size
        q.networkChanged() // the same Wi-Fi again: nothing waits, nothing runs
        assertEquals(n, areas.requests.size)
    }

    @Test fun theSettingTurnedOffLoadsOnMobileDataWithoutASyncPass() {
        val (_, corridor) = tour(2)
        net = BrowserToursLoad.Net(wifiOnly = true, unmetered = false)
        q.afterPass(true)
        net = net.copy(wifiOnly = false)
        q.networkChanged()
        assertEquals(corridor.toSet(), areas.asked())
    }

    @Test fun aTourOf300MbOrMoreWaitsForWifiUntilTapped() {
        val (big, bigAreas) = tour(2)
        areas.size = 200L * 1_048_576 // 2 × 200 MB
        net = BrowserToursLoad.Net(wifiOnly = false, unmetered = false)
        q.afterPass(true)
        assertTrue("not by itself on mobile data", areas.requests.isEmpty())
        assertEquals(Offline.MISSING, state(big))
        assertEquals("its areas load only on Wi-Fi", bigAreas.toSet(), areas.wifiOnly)
        q.load(big) // „Karten laden“ in the row's box
        assertEquals(bigAreas.toSet(), areas.asked())
        assertEquals(Offline.LOADING, state(big))
        assertTrue("tapped: no longer held to Wi-Fi", areas.wifiOnly.isEmpty())
    }

    @Test fun aTourOf300MbOrMoreLoadsByItselfOnWifiButStaysHeldToIt() {
        val (_, bigAreas) = tour(2)
        areas.size = 200L * 1_048_576
        q.afterPass(true)
        assertEquals(bigAreas.toSet(), areas.asked())
        assertEquals("if the Wi-Fi goes, it waits for it (MapCells)", bigAreas.toSet(), areas.wifiOnly)
    }

    @Test fun twoGigabytesStayFreeAndItGoesOnOnceThereIsSpace() {
        val (id, corridor) = tour(4)
        free = BrowserToursLoad.RESERVE_BYTES + 1
        q.afterPass(true)
        assertTrue(areas.requests.isEmpty())
        assertEquals("the box says how much it would be", BrowserToursLoad.TourMaps(Offline.MISSING, lowStorage = true,
            bytes = corridor.size * com.onpath.app.cells.TourCorridor.CELL_BYTES), q.maps[id])
        q.load(id)
        assertTrue("a tap does not fill the phone either", areas.requests.isEmpty())
        free = 10L * 1024 * 1_048_576
        q.afterPass(false)
        assertEquals(corridor.toSet(), areas.asked())
        assertEquals(BrowserToursLoad.TourMaps(Offline.LOADING), q.maps[id])
    }

    @Test fun fortyAreasADayOverAllToursTheRestTheNextDayAlsoAfterARestart() {
        val (first, a1) = tour(30)
        val (second, a2) = tour(30)
        q.afterPass(true)
        assertEquals("the first tour whole, 10 of the second", a1.toSet() + a2.take(10), areas.asked())
        assertEquals("2026-12-06|40", dayCount.stored)
        assertEquals(Offline.LOADING, state(first))
        assertEquals(Offline.MISSING, state(second))
        // the app restarts the same day: the count is kept
        val again = queue()
        again.afterPass(false)
        assertEquals(a1.toSet() + a2.take(10), areas.asked())
        // the next day: the rest
        day = "2026-12-07"
        again.afterPass(false)
        assertEquals(a1.toSet() + a2.toSet(), areas.asked())
        assertEquals("2026-12-07|20", dayCount.stored)
        assertEquals(Offline.LOADING, again.maps[second]?.offline)
    }

    @Test fun anAreaTwoToursShareIsAskedForOnce() {
        val (_, a1) = tour(3)
        val (_, a2) = tour(1)
        areas.corridors[nextLat - 1.0] = a1.take(1) + a2 // the second tour crosses the first one's first area
        q.afterPass(true)
        assertEquals(a1.toSet() + a2, areas.asked())
        assertEquals("each area once", areas.requests.flatten().size, areas.asked().size)
        assertEquals("2026-12-06|4", dayCount.stored)
    }

    @Test fun nothingMissingNothingAskedEveryRowReady() {
        val (id, corridor) = tour(3)
        areas.installed += corridor
        q.afterPass(true)
        assertTrue(areas.requests.isEmpty())
        assertEquals(Offline.READY, state(id))
        assertTrue(problems.none("cells"))
    }
}
