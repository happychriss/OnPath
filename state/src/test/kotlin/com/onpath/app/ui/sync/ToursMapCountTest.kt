package com.onpath.app.ui.sync

import com.onpath.app.cells.CellId
import com.onpath.app.cells.CellReason
import com.onpath.app.cells.CellSource
import com.onpath.app.data.Tour
import com.onpath.app.data.TourKind
import com.onpath.app.gpx.GpxWaypoint
import com.onpath.app.gpx.TrackPoint
import com.onpath.app.plansync.SyncPassResult
import com.onpath.app.plansync.SyncReport
import com.onpath.app.routing.GeoPoint
import com.onpath.app.sync.SyncRound
import com.onpath.app.testkit.JdbcTours
import com.onpath.app.testkit.ProblemsRule
import com.onpath.app.time.TourTimes
import com.onpath.app.ui.routes.PlannedRow
import com.onpath.app.ui.routes.ToursStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emptyFlow
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/**
 * Browser tours load their maps by themselves, step 1 (captain 2026-12-06): the count goes into the event log after the
 * first pass of the app start and after a pass that changed tours – through the real [SyncDriver] – and counts only browser
 * tours; what is asked for after it (step 2) only for them. The count itself: core `BrowserToursMapsTest`; the queue's rules:
 * core `BrowserToursLoadTest`, its runs: `BrowserToursQueueTest`.
 */
class ToursMapCountTest {
    @get:Rule val problems = ProblemsRule()
    private val db = JdbcTours()
    @After fun close() = db.close()

    private val a = GeoPoint(46.67, 11.16)
    private val b = GeoPoint(46.60, 11.25)

    private fun tour(name: String, kind: TourKind = TourKind.PLANNED, state: String = "done", draft: Boolean = false): Long =
        db.insertTour(kind, name, "HIKE", 2, listOf(listOf(TrackPoint(a.lat, a.lon, 0.0), TrackPoint(b.lat, b.lon, 0.0))),
            listOf(GpxWaypoint(a.lat, a.lon, null), GpxWaypoint(b.lat, b.lon, null)), state = state, draft = draft)

    private val requests = ArrayList<List<CellId>>()
    private val cells = object : CellSource {
        override fun cellsAround(p: GeoPoint, radiusM: Double) = CellId.near(p, radiusM)
        override fun cellsAlong(line: List<GeoPoint>, corridorM: Double) = CellId.alongLine(line, corridorM)
        override fun missing(cells: List<CellId>) = cells
        override fun hasDetailedMap(p: GeoPoint) = false
        override fun request(cells: List<CellId>, reason: CellReason, ownPoint: Boolean): List<CellId> { requests += cells; return cells }
        override fun markUsed(cells: Collection<CellId>) {}
        override val downloadsAvailable = true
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
        override fun listTours(): List<Tour> = db.listTours()
        override fun getTourPlan(id: Long): com.onpath.app.data.TourPlan? = null
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
    private val count = ToursMapCount(store, { cells }, scope, Dispatchers.Unconfined)
    private val driver = SyncDriver(object : SyncEngine {
        override val state = MutableStateFlow(com.onpath.app.plansync.SyncState(paired = true))
        override val marks = MutableStateFlow(emptyMap<String, com.onpath.app.plansync.SyncMark>())
        override fun loadMarks() {}
        override fun markSeen(uuid: String) {}
        override fun start() {}
        override fun quiet() = false
        override fun busy() = false
        override fun request(why: String, manual: Boolean) {}
        override fun poll(why: String) = true
    }, object : SyncHost {
        override val screen = emptyFlow<Pair<Boolean, Boolean>>()
        override val shown = emptyFlow<com.onpath.app.plansync.SyncPoll.Shown>()
        override fun ended() {}
        override fun placesChanged() {}
        override fun toursChanged(toRoute: List<Long>) {}
        override fun newerData(tiles: List<String>) {}
        override fun passEnded(toursChanged: Boolean) = count.afterPass(toursChanged)
    }, emptyFlow(), { false }, scope, Dispatchers.Unconfined, clock = { 0L })

    private fun pass(changed: Boolean) =
        driver.onReport(SyncReport(false, SyncPassResult(SyncRound.Outcome.Done(1, 0, 0), toursChanged = changed)))
    private fun summaries() = problems.traced("cells").filter { it.startsWith("Browser tours' maps") }

    @Test fun theFirstPassAndEveryPassThatChangedToursCountOnlyBrowserToursAndAskNothing() {
        tour("Alm")
        tour("Gemacht", kind = TourKind.RECORDED)
        tour("Zuletzt", draft = true)
        db.setDeleted(tour("Weg"), 9_000L)
        pass(changed = false)
        assertEquals(1, summaries().size)
        assertTrue(summaries()[0], summaries()[0].startsWith("Browser tours' maps (count only, nothing asked): 1 tour(s) (0 multi-day, 1 line = stops)"))
        assertEquals("one detail line for the one tour", listOf(true), problems.traced("cells").filter { it.startsWith("Browser tour ") }.map { it.contains(" missing ") })
        pass(changed = false)
        assertEquals("a pass that brought nothing counts nothing", 1, summaries().size)
        tour("Neu")
        pass(changed = true)
        assertEquals(2, summaries().size)
        assertTrue(summaries()[1], summaries()[1].contains(": 2 tour(s)"))
        // step 2 (owner 2026-12-06): the count asks nothing itself – the queue after it asks for the browser tours' corridors only
        val corridor = CellId.alongLine(listOf(a, b), com.onpath.app.routing.OfflineCorridor.HIKE_M).toSet()
        assertEquals("only the browser tours' corridor, quietly", corridor, requests.flatten().toSet())
        assertTrue(problems.none("cells"))
    }

    @Test fun noMapAreasYetNoCount() {
        tour("Alm")
        ToursMapCount(store, { null }, scope, Dispatchers.Unconfined).afterPass(false)
        assertTrue(summaries().isEmpty())
    }
}
