package com.onpath.app.ui

import android.app.Application
import androidx.lifecycle.viewModelScope
import com.onpath.app.cells.AppCells
import com.onpath.app.cells.CellApi
import com.onpath.app.cells.CellId
import com.onpath.app.cells.CellState
import com.onpath.app.cells.CellStore
import com.onpath.app.cells.CellTriggers
import com.onpath.app.cells.MapCells
import com.onpath.app.cells.NetworkStatus
import com.onpath.app.data.AppRouting
import com.onpath.app.data.RoutingDataLoader
import com.onpath.app.data.RoutingTiles
import com.onpath.app.data.TourDb
import com.onpath.app.routing.Activity
import com.onpath.app.routing.GeoPoint
import com.onpath.app.routing.OfflineCorridor
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.LooperMode
import org.robolectric.annotation.SQLiteMode

/**
 * One load has one size, wherever it is said (F-OFF-03). Pixel 7, 2026-12-27, a 326 km bike route: the question said „etwa 370 MB“,
 * the window „160 MB“ (the route's own areas), the sign „254 MB“ (the areas beside it) – 414 MB came. The real view model with its
 * real map flow; only the map server and the routing data's download are not there: their states are set as they arrive.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
@LooperMode(LooperMode.Mode.PAUSED)
@SQLiteMode(SQLiteMode.Mode.LEGACY)
class OneMapSizeTest {
    @get:Rule val tmp = TemporaryFolder()
    private val mb = 1_048_576L
    private val net = object : NetworkStatus { override fun connected() = true; override fun unmetered() = true }
    private val scope = CoroutineScope(Job() + Dispatchers.IO)
    private lateinit var cells: MapCells
    private lateinit var routing: RoutingDataLoader
    private var vm: AppViewModel? = null

    private fun <T> field(of: Any, name: String): T {
        @Suppress("UNCHECKED_CAST")
        return of.javaClass.getDeclaredField(name).apply { isAccessible = true }.get(of) as T
    }
    private fun instance(of: Any, value: Any?) = of.javaClass.getDeclaredField("instance").apply { isAccessible = true }.set(null, value)

    @Before fun freshMapsAndRoutingData() {
        TourDb::class.java.getDeclaredField("instance").apply { isAccessible = true }.let { (it.get(null) as TourDb?)?.close(); it.set(null, null) }
        cells = MapCells(CellStore(tmp.newFolder("data")), CellApi("http://127.0.0.1:1", "key", "0.0.0"), net, scope, "0.0.0") // never started: nothing is asked
        routing = RoutingDataLoader(tmp.newFolder("segments"), net, { false }, launch = {}) // wants its parts, they never come
        instance(AppCells, cells); instance(AppRouting, routing)
    }

    @After fun noneOfItStays() {
        vm?.viewModelScope?.cancel(); scope.cancel()
        instance(AppCells, null); instance(AppRouting, null)
        BackgroundAction.counted.ask(emptySet()); BackgroundAction.counted.window(emptySet())
    }

    private fun state(ids: Collection<CellId>, s: (CellId) -> CellState) {
        for ((name, own) in listOf("_states" to false, "_packageStates" to true)) {
            val f = field<MutableStateFlow<Map<CellId, CellState>>>(cells, name)
            f.value = f.value + ids.filter { it.isPackage == own }.associateWith(s)
        }
    }
    private fun sizes(of: Map<CellId, Long>) = field<MutableMap<CellId, Long>>(cells, "sizes").putAll(of)

    /** The whole of „8 von 23 MB“, „etwa 370 MB“, „unter 60 MB“: the last number of it. */
    private fun whole(text: String?): Int = Regex("\\d+").findAll(text ?: error("no size said")).last().value.toInt()

    /** 330 km north from [lon]: the route, its corridor's areas with their packages, those at the line itself. */
    private inner class Trip(lon: Double) {
        val line = (0..330).map { GeoPoint(48.0 + it * 0.009, lon) }
        val areas = cells.cellsAlong(line, OfflineCorridor.marginM(Activity.BIKE_TREKKING))
        val packages = CellId.packagesFor(areas)
        val near = cells.cellsAlong(line, CellTriggers.ROUTE_M).toSet()
        fun size(c: CellId) = if (c.isPackage) 2 * mb else 13 * mb + c.y * 1_000L
        val real = (areas + packages).sumOf(::size) + ROUTING
    }

    @Test fun questionWindowAndSignSayTheSameWhole() {
        val data = AppViewModel(RuntimeEnvironment.getApplication()).also { vm = it }.mapData
        data.viewWithoutDetail = true
        var now = 0L
        fun window() = data.mapLoadUi(cells.states.value, now)?.window?.count
        fun behind() = data.background.windowUi(cells.states.value, now)?.window?.count
        fun sign() = data.background.amount()?.signText
        /** What the question says, then „Laden“. */
        fun ask(t: Trip): Int {
            val parts = RoutingTiles.forLine(t.line, Activity.BIKE_TREKKING)
            field<MutableMap<String, Long>>(routing, "sizes").putAll(parts.associateWith { ROUTING / parts.size })
            data.routingForLine(parts)
            data.routeComputed(t.line, null, t.line.last(), Activity.BIKE_TREKKING)
            val said = whole(routeAskMessage(data.routeAsk!!.bytes, {}, {}).detail)
            data.answerRouteAsk(true)
            state(t.packages) { CellState.Requested }
            return said
        }
        fun same(what: String, all: Int) {
            now += 1_000
            assertEquals("$what: the window", all, whole(window()))
            assertEquals("$what: the sign (${sign()})", all, whole(sign()))
        }

        // the sizes are known before the question: it says the real one
        val a = Trip(8.7)
        assertTrue("areas beside the route too", a.near.size < a.areas.size)
        sizes((a.areas + a.packages).associateWith(a::size))
        val real = ((a.real + mb - 1) / mb).toInt()
        assertEquals("the question", real, ask(a))
        same("asked for", real)
        state(a.near) { CellState.Downloading(a.size(it) / 2, a.size(it)) }
        same("the route loads", real)
        state(a.near.drop(1)) { CellState.Ready("v") }
        same("most of the route is there", real)
        val got = window()!!
        data.cancelLoadModal()
        state(a.near) { CellState.Ready("v") }
        state(a.areas - a.near) { CellState.Downloading(a.size(it) / 2, a.size(it)) }
        val after = sign()
        assertEquals("the areas beside it load: the same whole", real, whole(after))
        assertTrue("what came counts on: $got → $after", got.takeWhile { it.isDigit() }.toInt() < after!!.takeWhile { it.isDigit() }.toInt())
        assertEquals("the window behind the sign", after, behind())
        assertEquals("the notification", after, BackgroundAction.amount(cells.states.value, cells::state, emptySet(), false, cells::knownSize, routing.status).text)

        // no size is known yet: the question's „about“ stands until the real one is known, never less in between
        state(a.areas + a.packages) { CellState.Ready("v") }
        routing.cancel() // the first trip's ways are over
        val b = Trip(20.0)
        val about = ask(b)
        assertEquals((b.areas.size * com.onpath.app.cells.TourCorridor.CELL_BYTES + mb - 1) / mb, about.toLong())
        same("no size known", about)
        sizes(b.near.associateWith(b::size))
        same("some are known", about)
        sizes((b.areas + b.packages).associateWith(b::size))
        assertNotNull(window())
        same("all are known", ((b.real + mb - 1) / mb).toInt())
        state(b.areas + b.packages) { CellState.Ready("v") }
        routing.cancel(); data.cancelLoadModal()

        // „Abbrechen“ at a new map with a route (Chriss 2026-12-27): also while the built map loads; the window goes, nothing of the
        // route's maps comes by itself again, „Laden“ brings them. A route whose maps are built has „OK“ alone.
        val t = Trip(14.0)
        fun ui() = data.mapLoadUi(cells.states.value, 1_000L.let { now += it; now })
        data.routeComputed(t.line, null, t.line.last(), Activity.BIKE_TREKKING); data.answerRouteAsk(true)
        state(t.near) { CellState.Downloading(1 * mb, 9 * mb) }
        assertEquals("built maps along a route", false, ui()!!.stoppable)
        state(t.near) { CellState.Building("", 0.2, 300) }
        assertTrue("the server builds", ui()!!.let { it.newMap && it.stoppable })
        state(t.near) { CellState.Downloading(1 * mb, 9 * mb) }
        assertTrue("the built map loads", ui()!!.let { !it.newBuild && it.newMap && it.stoppable })
        data.stopMap(first = false)
        assertNull("the window goes", ui())
        assertTrue("nothing of the route loads", t.areas.all { cells.state(it) == CellState.None })
        data.routeComputed(t.line.dropLast(1), null, t.line.last(), Activity.BIKE_TREKKING)
        assertTrue("nor with the next change of the plan", t.areas.all { cells.state(it) == CellState.None })
        assertNull(ui())
        data.loadMissingMaps(t.line, Activity.BIKE_TREKKING, yes = true)
        assertTrue("„Laden“", ui() != null)
        data.stopMap(first = false)

        // two places one after the other, both built by the server (Chriss 2026-12-27): „Abbrechen“ at the second leaves the first,
        // sent behind the sign with „OK“, alone; in the sign's window it stops what loads behind it – also back at the first place
        val (one, two) = GeoPoint(16.60, -22.90) to GeoPoint(53.80, -1.55)
        fun own(p: GeoPoint) = CellId.at(p)!!
        fun first() { data.placeSearched(one, "Sal"); state(listOf(own(one))) { CellState.Building("", 0.2, 300) }; assertNotNull(ui()); data.cancelLoadModal() }
        for ((how, ask) in listOf<Pair<String, () -> Unit>>("a point set" to { data.pointsSet(emptyList(), listOf(two)) }, "a search" to { data.placeSearched(two, "Leeds") })) {
            first(); ask(); state(listOf(own(two))) { CellState.Building("", 0.2, 300) }
            assertNotNull("$how: its window", ui())
            data.stopMap(first = false)
            assertEquals("$how: the second stops", CellState.None, cells.state(own(two)))
            assertTrue("$how: the first loads on", cells.state(own(one)) is CellState.Building && own(one) in data.background.areas)
        }
        // back at the first one, still being built (Chriss 2026-12-27): its window comes again, once; after „OK“ not again while the map stays
        first(); routing.cancel()
        data.mapRests(own(one)); assertNull("never left: no window", ui())
        data.mapRests(own(two)); assertNull("away", ui())
        data.mapRests(own(one)); assertTrue("back: its window", ui()!!.let { it.newMap && it.stoppable })
        data.cancelLoadModal(); data.mapRests(own(one)); assertNull("after „OK“ not again there", ui())
        data.mapRests(own(two)); data.mapRests(own(one)); assertNotNull("the next time", ui())
        data.stopMap(first = false)
        assertTrue("its „Abbrechen“ stops it", cells.state(own(one)) == CellState.None && own(one) !in data.background.areas)
        // „OK“ while it still waits for its turn, then away: the window comes too – then, or once the server builds; loading only: the sign alone
        for (waits in listOf(CellState.Requested, CellState.Queued(3, 600))) for (later in listOf(waits, CellState.Building("", 0.1, 300))) {
            first(); state(listOf(own(one))) { waits }; routing.cancel()
            data.mapRests(own(two)); assertNull("$waits, away", ui())
            state(listOf(own(one))) { CellState.Offline("no connection") }; data.mapRests(own(one)); assertNull("$waits, no connection", ui())
            data.mapRests(own(two)); state(listOf(own(one))) { later }
            data.mapRests(own(one)); assertNotNull("$waits, then $later: its window", ui())
            data.stopMap(first = false)
        }
        first(); routing.cancel(); data.mapRests(own(two))
        state(listOf(own(one))) { CellState.Downloading(1 * mb, 9 * mb) }; data.mapRests(own(one)); assertNull("only loading: the sign", ui())
        data.stopMap(first = false)
        first(); data.placeSearched(one, "Sal"); routing.cancel()
        assertNull("asked for already: no window", ui())
        data.stopMap(first = false)
        assertEquals("the sign's window stops it", CellState.None, cells.state(own(one)))
    }

    /**
     * What stands there is what loads. Pixel 7, 2026-12-27: 505 MB came evenly, but from the half on the window said „dauert etwas
     * länger…“ – its time counted the route's own areas only, those beside it load in between. A trip's window waits for the opened day and says that day's number (MD-11); the sign counts every day.
     */
    @Test fun theTimeCountsAllAndATripsWindowItsDay() {
        val data = AppViewModel(RuntimeEnvironment.getApplication()).also { vm = it }.mapData
        data.viewWithoutDetail = true
        val t = Trip(8.7)
        sizes((t.areas + t.packages).associateWith(t::size))
        data.routeComputed(t.line, null, t.line.last(), Activity.BIKE_TREKKING)
        data.answerRouteAsk(true)
        routing.status!!.names.let { n -> field<MutableMap<String, Long>>(routing, "sizes").putAll(n.associateWith { mb }) }
        state(t.packages) { CellState.Ready("v") }
        // one area after the other in the order of the route, 11 MB in a second
        val all = t.areas.sumOf(t::size)
        val need = (all / (11 * mb)).toInt()
        var before = Int.MAX_VALUE
        for (s in 0..need) {
            var left = s * 11 * mb
            for (c in t.areas) {
                val got = left.coerceIn(0, t.size(c)); left -= got
                state(listOf(c)) { if (got >= t.size(c)) CellState.Downloaded else if (got > 0) CellState.Downloading(got, t.size(c)) else CellState.Queued(1, 0) }
            }
            val ui = data.mapLoadUi(cells.states.value, s * 1_000L)!!
            assertNull("second $s of $need, ${ui.count}", ui.line)
            val says = ui.secondsLeft ?: continue
            assertTrue("second $s of $need: says $says s", says >= need - s)
            assertTrue("it only counts down: $before, $says", says <= before)
            before = says
        }
        assertTrue("a time was said", before < Int.MAX_VALUE)
        // all there: the last picture still says the whole load (Pixel 7: „505 von 505 MB“, then „242 von 242 MB“)
        val whole1 = data.background.amount()!!.known
        state(t.areas) { CellState.Ready("v") }
        routing.cancel()
        assertNull(data.background.amount())
        data.mapLoadUi(cells.states.value, (need + 1) * 1_000L)?.amount!!.let { assertEquals(whole1 to whole1, it.got to it.known) }
        data.cancelLoadModal()

        // a trip: its first day opened, the other days load behind the window
        val trip = Trip(20.0)
        val day = trip.areas.take(6)
        sizes((trip.areas + trip.packages).associateWith(trip::size))
        data.loadTourMaps(day, trip.areas - day.toSet(), trip.line.take(60), trip.line)
        state(trip.packages) { CellState.Requested }
        val ui = data.mapLoadUi(cells.states.value, 200_000L)!!
        assertTrue("the trip's window", ui.multiDay)
        val whole = data.background.amount()!!
        assertTrue("all days: $whole", whole.known >= (trip.areas + trip.packages).sumOf(trip::size))
        val days = trip.areas.take(6) + CellId.packagesFor(day)
        val routingLeft = routing.status?.let { it.totalBytes + it.unsized * ROUTING } ?: 0L
        assertTrue("the day only: ${ui.amount}, all: $whole", ui.amount!!.known in day.sumOf(trip::size)..days.sumOf(trip::size) + routingLeft)
        assertTrue("less than all days: ${ui.amount}, $whole", ui.amount!!.known < whole.known)
        assertEquals(MapLoadUi.MULTIDAY_TEXT, ui.window.note)
        // the day is there, the other days not yet: the sign goes on with them
        state(days) { CellState.Ready("v") }
        assertTrue("the other days still load", data.background.amount()!!.let { it.got < it.known })
    }

    private companion object { /** The routing data of a trip, all of its parts. */ const val ROUTING = 30L * 1_048_576 }
}
