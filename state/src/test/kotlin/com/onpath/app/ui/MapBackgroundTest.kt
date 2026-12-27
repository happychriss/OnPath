package com.onpath.app.ui

import com.onpath.app.cells.CellId
import com.onpath.app.cells.CellState
import com.onpath.app.domain.OfflineReady
import com.onpath.app.ui.MapBackground.Look
import com.onpath.app.ui.MapBackground.Sign
import com.onpath.strings.*
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.After
import org.junit.Before
import org.junit.Test
import java.util.Locale

/** A map sent to the background (Chriss 2026-11-30 21:12): the one sign top right in Plan – F-PLAN-33. */
class MapBackgroundTest {
    private val a = CellId(543, 361)
    private val b = CellId(544, 361)
    private val before = Locale.getDefault()
    @Before fun lang() = Locale.setDefault(Locale.GERMANY)
    @After fun back() = Locale.setDefault(before)

    private fun sign(vararg s: Pair<CellId, CellState>, phone: Set<CellId> = emptySet(), areas: Set<CellId> = setOf(a, b)) =
        MapBackground.sign(areas, { s.toMap()[it] ?: CellState.None }, { it in phone })

    @Test fun loadsWhileTheServerBuildsDownloadsOrJoins() {
        for (s in listOf(CellState.Requested, CellState.Queued(1, 300), CellState.Building("base", .2, null), CellState.Downloading(0, 0), CellState.Installing))
            assertEquals("$s", Sign.LOADING, sign(a to s, b to CellState.Ready("1")))
        assertEquals("one loads, one waits", Sign.LOADING, sign(a to CellState.Downloading(1, 2), b to CellState.WaitingForWifi(1)))
    }

    @Test fun saysWhyItWaits() {
        assertEquals(Sign.WIFI, sign(a to CellState.WaitingForWifi(1), b to CellState.Ready("1")))
        assertEquals(Sign.OFFLINE, sign(a to CellState.Offline("x"), b to CellState.Offline("x")))
        assertEquals(Sign.SERVER, sign(a to CellState.Offline("x", serverSide = true), b to CellState.Ready("1")))
        assertEquals(Sign.FAILED, sign(a to CellState.Failed("x"), b to CellState.Ready("1")))
    }

    /**
     * Karasjok 2026-12-05 (Pixel 7, 13 areas of a route held by the doorman's day limit; no network the same evening): the pill said
     * „Offline: lädt …“ and turned although nothing ran. Now it says what it waits for; a tap still opens the window.
     */
    @Test fun heldByTheServerOrWithoutANetworkItSaysSoAndDoesNotTurn() {
        val day = CellState.Queued(1, null, wait = "day", retryAtMs = 1L)
        val off = CellState.Queued(1, null, wait = "off")
        val noNet = CellState.Offline("x")
        for (s in listOf(day, off)) assertEquals("$s", Sign.SERVER, MapBackground.holding(listOf(s, day)))
        assertEquals("without a network the server's limit is not what it waits for", Sign.OFFLINE, MapBackground.holding(listOf(day, noNet, CellState.Requested)))
        for (runs in listOf(CellState.Downloading(1, 9), CellState.Installing, CellState.Requested, CellState.Building("base", .2, null),
            CellState.Queued(1, 300), CellState.Queued(1, 300, wait = "hour"))) assertNull("$runs runs", MapBackground.holding(listOf(day, runs)))
        assertNull("what is on its way still comes", MapBackground.holding(listOf(noNet, CellState.Downloading(1, 9))))
        assertNull(MapBackground.holding(emptyList()))
        assertNull("other waits have their own sign", MapBackground.holding(listOf(CellState.WaitingForWifi(1), CellState.Failed("x"))))
        assertEquals(Sign.SERVER, sign(a to day, b to CellState.Ready("1")))
        assertEquals(Sign.OFFLINE, sign(a to day, b to noNet))

        fun route(held: Sign?) = MapBackground.label(OfflineReady.State.LOADING, null, trip = false, notice = false, held = held)!!
        assertEquals(listOf("Karte wartet auf Server", false, true, Look.ORANGE), route(Sign.SERVER).let { listOf(it.text, it.turning, it.opens, it.look) })
        assertEquals("Karte wartet auf Netz", route(Sign.OFFLINE).text)
        assertEquals(says(Res.string.maps_sign_route), route(null).text)
    }

    @Test fun doneOnlyWhenAllIsThere_andDroppedAreasAreNoLonger() {
        assertEquals(Sign.DONE, sign(a to CellState.Ready("1"), phone = setOf(b)))
        assertEquals("dropped (None) does not count", Sign.DONE, sign(a to CellState.Ready("1")))
        assertNull("all dropped", sign())
        assertNull(sign(areas = emptySet()))
        // × on „Detailkarte laden“ (Chriss 2026-12-26): away for this area, a small pan keeps it away, another area has its own
        val closed = OverviewClosed()
        assertFalse(closed.covers(setOf(a)))
        closed.close(setOf(a))
        assertTrue(closed.covers(setOf(a, CellId(a.x + 1, a.y - 1))))
        assertFalse(closed.covers(setOf(a, CellId(a.x + 3, a.y))))
        assertFalse("nothing missing in view: nothing closed", closed.covers(emptySet()))
    }

    private fun label(route: OfflineReady.State? = null, s: Sign? = null, trip: Boolean = false, notice: Boolean = false,
                      loads: OfflineReady.Loads? = null, amount: String? = null) =
        MapBackground.label(route, s, trip, notice, loads = loads, amount = amount)
    private fun says(word: org.jetbrains.compose.resources.StringResource, amount: String? = null) = Txt.s(word) + if (amount == null) " …" else " · $amount"

    /** Green while a map loads, with and without a route, and says what and how much (owner); grey when it is there; never two. */
    @Test fun oneSign() {
        assertEquals(says(Res.string.maps_sign_loading) to Look.GREEN, label(s = Sign.LOADING)!!.let { it.text to it.look })
        val size = LoadAmount(23L * 1_048_576, 8L * 1_048_576).signText
        assertEquals(Txt.s(Res.string.maps_bytes_count, 8, 23), size)
        assertEquals("the whole is not known yet: its most, never only what is here", Txt.s(Res.string.maps_bytes_under, 60), LoadAmount(0, 4L * 1_048_576, unknownAreas = 1).signText)
        assertEquals("nothing here yet either", Txt.s(Res.string.maps_bytes_under, 60), LoadAmount(0, unknownAreas = 1).signText)
        val building = listOf("a", "b").map { BesideLoad(it, 0L, null, 0L, area = true) } + BesideLoad("p", 2L * 1_048_576, 3L * 1_048_576, 0L, pack = true)
        assertEquals("two new areas: the same most as in the window", Txt.s(Res.string.maps_bytes_under, 85), BesideSum().next(building).signText)
        assertEquals(says(Res.string.maps_sign_route, size) to Look.GREEN,
            label(OfflineReady.State.LOADING, Sign.LOADING, loads = OfflineReady.Loads.ROUTE, amount = size)!!.let { it.text to it.look })
        assertEquals(says(Res.string.maps_sign_around, size), label(OfflineReady.State.LOADING, loads = OfflineReady.Loads.MARGIN, amount = size)!!.text)
        assertEquals("the route is there, another map still loads", says(Res.string.maps_sign_loading), label(OfflineReady.State.READY, Sign.LOADING)!!.text)
        assertEquals("only routing data still loads: the map too", says(Res.string.maps_sign_loading), label(s = MapBackground.withRouting(Sign.DONE, loads = true))!!.text)
        assertEquals(listOf(Sign.LOADING, null, Sign.WIFI), listOf(MapBackground.withRouting(null, true), MapBackground.withRouting(null, false), MapBackground.withRouting(Sign.WIFI, true)))
        assertNull("the route's own grey label", label(OfflineReady.State.READY, Sign.DONE))
        assertNull("the trip's label stands there", label(OfflineReady.State.READY, Sign.LOADING, trip = true))
        assertEquals(Look.GREY, label(s = Sign.DONE)!!.look)
        assertNull(label())
    }

    /**
     * Field 2026-12-06 17:50 (Pixel, 673 km route „Offline: unvollständig“, 4 areas sent to the background, 3 of them still
     * built): the tap only toggled the route's line „… mit Netz wird sie geladen“ – nothing said that maps were loading.
     * Captain's rule: while something loads, the sign says what and a tap opens the loading window; when
     * nothing loads any more the route's own „Offline: unvollständig“ comes back.
     */
    @Test fun incompleteRouteWhileMapsLoad_thePillSaysLoadingAndOpensTheWindow() {
        val l = label(OfflineReady.State.MISSING, Sign.LOADING, loads = OfflineReady.Loads.MARGIN)
        assertEquals(says(Res.string.maps_sign_around), l?.text)
        assertEquals(Look.GREEN, l!!.look)
        assertTrue("a tap opens the loading window", l.opens)
        assertTrue(l.turning)
        assertNull("nothing loads: the route's own label says the worse", label(OfflineReady.State.MISSING, Sign.DONE))
        assertNull(label(OfflineReady.State.MISSING, null))
        for (s in listOf(Sign.WIFI, Sign.OFFLINE, Sign.SERVER, Sign.FAILED)) assertNull("$s", label(OfflineReady.State.MISSING, s))
    }

    /**
     * Owner 2026-12-06 (the pill „Offline: lädt …“ did not react): the sign's window found nothing to show while an area was
     * downloaded but not joined yet (the join waits for its batch while others are built, up to a minute) or while only routing
     * data loaded – the window closed at once. Rule: what the pill calls loading, the window shows – until it is in the map.
     */
    @Test fun downloadedButNotJoinedAndRoutingDataCountAsLoading() {
        val states = mapOf(a to CellState.Downloaded, b to CellState.Ready("1"))
        assertEquals("downloaded, not in the map yet", setOf(a), MapBackground.loading(states, installed = setOf(b), held = false))
        assertEquals("a tour holds the join: downloaded is all there is", emptySet<CellId>(), MapBackground.loading(states, setOf(b), held = true))
        assertEquals("in the map", emptySet<CellId>(), MapBackground.loading(states, setOf(a, b), held = false))
        assertTrue("routing data alone", MapBackground.hasWork(emptySet(), routingLoading = true))
        assertTrue(MapBackground.hasWork(setOf(a), routingLoading = false))
        assertFalse("nothing loads: no window", MapBackground.hasWork(emptySet(), routingLoading = false))
    }

    /** A wait or a failure that a pill or a box already says is not said again. */
    @Test fun neverSaidTwice() {
        for (s in listOf(Sign.WIFI, Sign.OFFLINE, Sign.SERVER, Sign.FAILED)) {
            assertNull("$s", label(s = s, notice = true))
            assertFalse("$s does not turn", label(s = s)!!.turning)
        }
        assertTrue(label(s = Sign.LOADING, notice = true)!!.turning)
    }

    @Test fun onlyWhatLoadsOrWaitsOpensTheProgress() {
        assertTrue(label(s = Sign.LOADING)!!.opens)
        assertTrue(label(OfflineReady.State.LOADING)!!.opens)
        assertFalse(label(s = Sign.DONE)!!.opens)
    }

    /** Done: green for ten seconds, with and without a route, then grey (Chriss 2026-11-30 21:56). */
    @Test fun greenForTenSecondsThenGrey() {
        assertEquals(10_000L, MapBackground.GREEN_MS)
        fun at(route: OfflineReady.State?, s: Sign?, green: Boolean) = MapBackground.label(route, s, trip = false, notice = false, green = green)
        assertEquals(Look.GREEN, at(null, Sign.DONE, true)!!.look)
        assertEquals(Look.GREY, at(null, Sign.DONE, false)!!.look)
        assertEquals(Look.GREEN, at(OfflineReady.State.READY, null, true)!!.look)
        assertEquals(OfflineReady.pillWord(OfflineReady.State.READY), at(OfflineReady.State.READY, null, true)!!.text)
        assertNull("then the route's own grey label", at(OfflineReady.State.READY, null, false))
        assertTrue("loading again wins", at(OfflineReady.State.READY, Sign.LOADING, true)!!.turning)
        assertNull("nothing to be done with", at(null, null, true))
        assertNull(at(OfflineReady.State.MISSING, Sign.DONE, true))
    }

    /** Only what was seen loading turns green; a plan that is there already, or one that was cleared, does not. */
    @Test fun greenOnlyAfterLoading() {
        val d = MapBackground.Done()
        d.seen(loading = false, done = true, now = 0)
        assertFalse("never loaded", d.green(1))
        d.seen(loading = true, done = false, now = 1_000)
        assertFalse(d.green(2_000))
        d.seen(loading = false, done = true, now = 5_000)
        assertTrue(d.green(5_000)); assertTrue(d.green(14_999)); assertFalse(d.green(15_000))
        d.seen(loading = false, done = true, now = 9_000)
        assertFalse("not again and again", d.green(15_500))
        d.seen(loading = true, done = false, now = 20_000)
        assertFalse("loading again", d.green(20_000))
        d.seen(loading = false, done = false, now = 21_000) // the plan was cleared
        d.seen(loading = false, done = true, now = 22_000)
        assertFalse(d.green(22_000))
    }
}
