package com.onpath.app.cells

import com.onpath.app.routing.Activity
import com.onpath.app.routing.GeoPoint
import com.onpath.app.routing.OfflineCorridor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Trigger rules T1/T3/T4/T5/T6 (map-cells.md) against a fake [CellSource]. */
class CellTriggersTest {

    private class FakeCells(
        val installed: MutableSet<CellId> = mutableSetOf(),
        /** Region package bbox [w, s, e, n] or null. */
        val region: DoubleArray? = null,
        override var downloadsAvailable: Boolean = true,
    ) : CellSource {
        val queued = LinkedHashMap<CellId, Pair<CellReason, Boolean>>()
        val requests = ArrayList<Triple<List<CellId>, CellReason, Boolean>>()
        val used = HashSet<CellId>()

        override fun cellsAround(p: GeoPoint, radiusM: Double) = CellId.near(p, radiusM)
        override fun cellsAlong(line: List<GeoPoint>, corridorM: Double) = CellId.alongLine(line, corridorM)
        override fun missing(cells: List<CellId>) = cells.filter { it !in installed && it !in queued }
        override fun hasDetailedMap(p: GeoPoint): Boolean =
            CellId.at(p) in installed || region?.let { b -> p.lon >= b[0] && p.lat >= b[1] && p.lon <= b[2] && p.lat <= b[3] } == true
        override fun request(cells: List<CellId>, reason: CellReason, ownPoint: Boolean): List<CellId> {
            requests += Triple(cells, reason, ownPoint)
            val added = cells.filter { (it !in installed || reason == CellReason.REFRESH) && it !in queued }
            added.forEach { queued[it] = reason to ownPoint }
            return added
        }
        override fun installedAmong(cells: List<CellId>) = cells.filter { it in installed }
        var size: Long? = null
        override fun knownSize(c: CellId): Long? = size
        override fun noMapYet() = installed.isEmpty() && region == null
        override fun markUsed(cells: Collection<CellId>) { used += cells.filter { it in installed } }
        val kept = ArrayList<Set<CellId>>()
        override fun keepCorridor(keep: Collection<CellId>): List<CellId> {
            kept += keep.toSet()
            val drop = queued.filter { (c, r) -> r.first == CellReason.CORRIDOR && c !in keep }.keys.toList()
            drop.forEach { queued.remove(it) }
            return drop
        }
    }

    private val meran = CellId(543, 361)
    private val east = CellId(544, 361)
    /** Close to Meran's east border (≈ 1 km): own cell + the eastern neighbour within 5 km. */
    private val nearEdge = GeoPoint(46.67, 11.24)
    private val middle = meran.center

    @Test fun t1PointWithoutMapAsksOwnCellAsPointAndNeighboursAsNear() {
        val f = FakeCells()
        val job = CellTriggers(f).pointSet(nearEdge)!!
        assertEquals(listOf(meran, east), job.cells)
        assertEquals(meran, job.own)
        assertEquals(CellWhy.PLANNED, job.why)
        assertEquals(Triple(listOf(meran), CellReason.POINT, true), f.requests[0])
        assertEquals(Triple(listOf(east), CellReason.NEAR, false), f.requests[1])
    }

    /** A tap asks first (owner): the preview requests nothing; where the detailed map is, nothing to ask. */
    @Test fun tapPreviewAsksTheServerNothing() {
        val f = FakeCells()
        val want = CellTriggers(f).preview(nearEdge)
        assertEquals(listOf(meran, east), want.take(2))
        assertTrue(f.requests.isEmpty())
        assertTrue(CellTriggers(FakeCells(installed = mutableSetOf(meran))).preview(middle).isEmpty())
        // after "Load": the same regions are asked for, the job is about the tapped point
        val job = CellTriggers(f).pointSet(nearEdge, CellWhy.TAPPED)!!
        assertEquals(want.toSet(), job.cells.toSet())
        assertEquals(CellWhy.TAPPED, job.why)
        assertTrue(CellTriggers(f).preview(nearEdge).isEmpty()) // all asked for already
    }

    /** Modal → Cancel drops the cells: searching there again starts loading again normally. */
    @Test fun searchAgainAfterCancelLoadsAgain() {
        val f = FakeCells()
        val t = CellTriggers(f)
        val first = t.pointSet(nearEdge, CellWhy.SEARCHED)!!
        assertEquals(CellWhy.SEARCHED, first.why)
        first.cells.forEach { f.queued.remove(it) } // MapCells.cancel
        val again = t.pointSet(nearEdge, CellWhy.SEARCHED)!!
        assertEquals(first.cells, again.cells)
        assertEquals(meran, again.own)
    }

    @Test fun t1PointWithDetailedMapAsksNothing() {
        val f = FakeCells(installed = mutableSetOf(meran))
        assertNull(CellTriggers(f).pointSet(middle))
        // region package covers the point: nothing either
        val g = FakeCells(region = doubleArrayOf(10.70, 46.30, 11.60, 46.85))
        assertNull(CellTriggers(g).pointSet(nearEdge))
        assertTrue(f.requests.isEmpty() && g.requests.isEmpty())
    }

    @Test fun t1NeighbourInsideRegionPackageIsNotFetched() {
        // region covers only the east cell; the point is in Meran (outside the region box)
        val f = FakeCells(region = doubleArrayOf(11.25, 46.30, 11.60, 46.85))
        val job = CellTriggers(f).pointSet(nearEdge)!!
        assertEquals(listOf(meran), job.cells)
    }

    @Test fun t1SecondPointInSameAreaAsksNothingNew() {
        val f = FakeCells()
        val t = CellTriggers(f)
        t.pointSet(middle)
        assertNull(t.pointSet(GeoPoint(middle.lat + 0.01, middle.lon)))
        assertEquals(1, f.requests.size)
    }

    @Test fun withoutAppKeyNothingIsRequestedButTheCardCanSaySo() {
        val f = FakeCells(downloadsAvailable = false)
        val job = CellTriggers(f).pointSet(middle)!!
        assertEquals(listOf(meran), job.cells)
        assertTrue(f.requests.isEmpty())
        assertTrue(CellTriggers(f).onTour(middle).isEmpty())
    }

    @Test fun t3NeedsAUsableFix() {
        val f = FakeCells()
        val t = CellTriggers(f)
        assertNull(t.appOpened(middle, 5000f))
        val job = t.appOpened(middle, 40f)!!
        assertEquals(CellWhy.HERE, job.why)
        assertEquals(listOf(meran), job.cells)
        assertEquals(CellReason.POINT, f.requests.single().second)
        // no accuracy known (some network fixes): still enough to pick the cell
        assertEquals(CellWhy.HERE, CellTriggers(FakeCells()).appOpened(middle, null)!!.why)
    }

    /**
     * The first map (Chriss 2026-11-29 22:10: „drinnen reicht auch der ungefähre Standort“): nothing on the phone yet and only
     * Android's approximate position (±2 km) → the own area and its neighbours are asked for.
     */
    @Test fun theFirstMapComesOnAnApproximatePosition() {
        val f = FakeCells()
        val job = CellTriggers(f).appOpened(nearEdge, 2000f)!!
        assertEquals(listOf(meran, east), job.cells)
        assertEquals(CellWhy.HERE, job.why)
        // near a corner the area across it comes along (CellId.nearBox): one request in the fixed order, the same list as the
        // status asks for before – but nobody waits for it: it is the job's quiet part
        val across = CellId(544, 362); val south = CellId(543, 362); val corner = GeoPoint(meran.bbox[1] + 0.036, meran.bbox[2] - 0.052)
        val g = FakeCells(); val t = CellTriggers(g); val want = t.preview(corner, CellWhy.HERE)
        val c = t.appOpened(corner, 40f)!!
        assertEquals(listOf(Triple(listOf(meran), CellReason.POINT, true), Triple(listOf(east, south, across), CellReason.NEAR, false)), g.requests)
        assertEquals(want, g.requests.flatMap { it.first })
        assertEquals(listOf(meran, east, south), c.cells)
        assertEquals(listOf(across), c.margin)
        assertTrue("its request stays while the position does", CellTriggers.nearAny(across, listOf(corner)))
        // only the first map: a point set, a later place and the areas ahead on a tour stay with the close neighbours
        val close = listOf(meran, east, south); val far = CellId(540, 350)
        assertEquals(close, CellTriggers(FakeCells()).pointSet(corner)!!.let { it.cells + it.margin })
        assertEquals(close, CellTriggers(FakeCells(installed = mutableSetOf(far))).appOpened(corner, 40f)!!.let { it.cells + it.margin })
        assertEquals(close, CellTriggers(FakeCells()).onTour(corner))
        assertNull("beyond the limit the neighbours are not sure to cover the place",
            CellTriggers(FakeCells()).appOpened(nearEdge, CellTriggers.FIRST_MAP_MAX_ACCURACY_M + 1))
    }

    /** With a map on the phone the usual limit holds: only the FIRST map may come on an approximate position. */
    @Test fun laterMapsStillNeedAUsableFix() =
        assertNull(CellTriggers(FakeCells(installed = mutableSetOf(CellId(540, 350)))).appOpened(nearEdge, 2000f))

    /**
     * The limit covers the place: an accuracy is the 68 % radius (Android), twice it about 95 % – from the limit on, that
     * circle would reach past the neighbours the app asks for ([CellTriggers.NEAR_M]).
     */
    @Test fun withinTheLimitTheAreasCoverTheWholeCircle() {
        val r = 2 * CellTriggers.FIRST_MAP_MAX_ACCURACY_M.toDouble()
        for (p in listOf(nearEdge, middle, GeoPoint(meran.bbox[1] + 0.001, meran.bbox[0] + 0.001))) {
            val got = CellTriggers(FakeCells()).appOpened(p, CellTriggers.FIRST_MAP_MAX_ACCURACY_M)!!.cells
            for (deg in 0 until 360 step 5) {
                val a = Math.toRadians(deg.toDouble())
                val at = GeoPoint(p.lat + r * 0.99 * Math.cos(a) / 111_320, p.lon + r * 0.99 * Math.sin(a) / (111_320 * Math.cos(Math.toRadians(p.lat))))
                assertTrue("$deg°", CellId.at(at) in got)
            }
        }
    }

    /**
     * The very first place (Chriss 2026-11-29 22:28: „allererster Ort baut immer die Detailkarte“): no detailed map on the phone
     * → built and loaded at once, whatever the server says; at a later foreign place only what is ready comes unasked.
     */
    @Test fun theVeryFirstPlaceIsNeverAsked() {
        val first = CellTriggers(FakeCells())
        assertTrue("must be built", first.hereUnasked(listOf(meran, east), emptySet()))
        assertTrue("server status unknown", first.hereUnasked(listOf(meran), null))
        val later = CellTriggers(FakeCells(installed = mutableSetOf(CellId(540, 350))))
        assertFalse(later.hereUnasked(listOf(meran, east), setOf(meran)))
        assertFalse(later.hereUnasked(listOf(meran), null))
        assertTrue(later.hereUnasked(listOf(meran), setOf(meran)))
    }

    @Test fun t4AsksTheMissingCorridorAndMarksUsed() {
        val f = FakeCells(installed = mutableSetOf(meran))
        val line = listOf(middle, GeoPoint(46.67, 11.40)) // Meran → into the eastern cell
        val job = CellTriggers(f).routeComputed(line)!!
        assertTrue(east in job.cells && meran !in job.cells)
        assertNull(job.own)
        assertTrue(f.requests.all { it.second == CellReason.CORRIDOR && !it.third })
        assertEquals(setOf(meran), f.used)
        // computed again: nothing new
        assertNull(CellTriggers(f).routeComputed(line))
    }

    /**
     * "New route – even without signal" (field 0.13.3, emulator shoot A-019): a route ~1.5 km from an area border
     * brings the neighbouring area too – the margin of [OfflineCorridor.HIKE_M] either side (a hike), start and destination
     * included – so a hut or a detour just over the border routes offline later.
     */
    @Test fun t4RouteNearAnAreaBorderAsksTheNeighbourWithinTheMargin() {
        val f = FakeCells(installed = mutableSetOf(meran))
        // ≈ 1.5 km west of Meran's east border (lon 11.25), the whole route inside Meran
        val line = listOf(GeoPoint(46.70, 11.20), GeoPoint(46.69, 11.23))
        assertEquals(meran, CellId.at(line[0])); assertEquals(meran, CellId.at(line[1]))
        val job = CellTriggers(f).routeComputed(line, activity = Activity.HIKE)!!
        assertTrue("the eastern neighbour is within the margin", east in f.queued)
        assertEquals(CellReason.CORRIDOR to false, f.queued[east])
        // the route itself has the detailed map: the neighbour loads quietly (download chip), no "No detailed map" card
        assertEquals(emptyList<CellId>(), job.cells)
        assertEquals(listOf(east), job.margin)
    }

    /**
     * The field case: Vellau → Leiteralm lies > 10 km from every border of Meran (one area); appending Gasthof Hochmuth
     * (~7.5 km from the east border) brings the eastern area into the margin. Offline the card said
     * "No detailed map – loads when you're online" although the route and Hochmuth had the map: the margin is quiet.
     */
    @Test fun fieldVellauLeiteralmThenHochmuth() {
        val f = FakeCells(installed = mutableSetOf(meran))
        val t = CellTriggers(f)
        val vellau = GeoPoint(46.6956, 11.10935); val leiteralm = GeoPoint(46.70605, 11.11125)
        val hochmuth = GeoPoint(46.7035, 11.1515)
        assertNull("one area covers the planned hike and its margin", t.routeComputed(listOf(vellau, leiteralm), activity = Activity.HIKE))
        val job = t.routeComputed(listOf(vellau, leiteralm, hochmuth), activity = Activity.HIKE)!!
        assertEquals(listOf(east), job.margin)
        assertTrue("Hochmuth has the detailed map: no card", job.cells.isEmpty())
    }

    /** A cell the route itself crosses stays on the card (the user waits for it); margin cells beside it are quiet. */
    @Test fun t4CellsUnderTheRouteAreOnTheCardTheMarginIsQuiet() {
        val f = FakeCells(installed = mutableSetOf(meran))
        val line = listOf(middle, GeoPoint(46.60, 11.40)) // into the eastern cell, ~5 km from its south border
        val job = CellTriggers(f).routeComputed(line)!!
        assertEquals(listOf(east), job.cells)
        assertTrue(job.margin.isNotEmpty() && east !in job.margin && job.margin.all { it in f.queued })
    }

    /**
     * A tour starts on the planned route (F-OFF-02 "started route"): what of its corridor is still missing – the user
     * cancelled the loading, the server failed, the corridor was capped – is asked for again, quietly.
     */
    @Test fun tourStartAsksTheMissingCorridorAgain() {
        val f = FakeCells(installed = mutableSetOf(meran))
        val t = CellTriggers(f)
        val line = listOf(GeoPoint(46.70, 11.20), GeoPoint(46.69, 11.23))
        t.routeComputed(line, activity = Activity.HIKE)
        f.queued.clear() // cancelled / failed: dropped from the queue
        assertEquals(listOf(east), t.tourStarted(line, activity = Activity.HIKE))
        assertEquals(Triple(listOf(east), CellReason.CORRIDOR, false), f.requests.last())
        // everything there or asked for: nothing new; no key / no line: nothing
        assertEquals(emptyList<CellId>(), t.tourStarted(line, activity = Activity.HIKE))
        assertEquals(emptyList<CellId>(), CellTriggers(FakeCells(downloadsAvailable = false)).tourStarted(line))
        assertEquals(emptyList<CellId>(), t.tourStarted(listOf(middle)))
    }

    @Test fun t4FullyCoveredRouteAsksNothing() {
        for (a in listOf(Activity.HIKE, Activity.MTB, null)) {
            val f = FakeCells(installed = CellId.alongLine(listOf(middle, GeoPoint(46.67, 11.20)), OfflineCorridor.marginM(a)).toMutableSet())
            assertNull("$a", CellTriggers(f).routeComputed(listOf(middle, GeoPoint(46.67, 11.20)), activity = a))
            assertTrue("$a", f.requests.isEmpty())
        }
        // a hike's corridor installed is not enough for a bike plan: the wider margin loads
        val f = FakeCells(installed = CellId.alongLine(listOf(middle, GeoPoint(46.67, 11.20)), OfflineCorridor.HIKE_M).toMutableSet())
        assertTrue(CellTriggers(f).routeComputed(listOf(middle, GeoPoint(46.67, 11.20)), activity = Activity.MTB)!!.margin.isNotEmpty())
    }

    @Test fun t5NearTheEdgeAsksTheNextCellWithOwnPointRuleAndNotAgainAtOnce() {
        var now = 1_000_000L
        val f = FakeCells(installed = mutableSetOf(meran))
        val t = CellTriggers(f) { now }
        // middle of an installed cell: nothing
        assertTrue(t.onTour(middle).isEmpty())
        // 1 km from the east edge: the eastern cell, own-point rule (loads on mobile data)
        assertEquals(listOf(east), t.onTour(nearEdge))
        assertEquals(Triple(listOf(east), CellReason.NEAR, true), f.requests.last())
        // server failed → dropped from the queue; not asked again on the next fixes …
        f.queued.clear()
        assertTrue(t.onTour(nearEdge).isEmpty())
        // … but after half an hour
        now += CellTriggers.AHEAD_RETRY_MS
        assertEquals(listOf(east), t.onTour(nearEdge))
    }

    @Test fun mergeJoinsAnOpenCardAndReplacesAFinishedOne() {
        val a = CellJob(listOf(meran), meran, CellWhy.HERE)
        val b = CellJob(listOf(east, meran), null, CellWhy.PLANNED)
        assertEquals(CellJob(listOf(meran, east), meran, CellWhy.HERE), CellTriggers.merge(a, b, openDone = false))
        assertEquals(b, CellTriggers.merge(a, b, openDone = true))
        assertEquals(b, CellTriggers.merge(null, b, openDone = false))
    }

    @Test fun newPointsAreThoseNotInTheOldList() {
        val p1 = GeoPoint(46.6, 11.1); val p2 = GeoPoint(46.7, 11.2); val p3 = GeoPoint(46.8, 11.3)
        assertEquals(listOf(p3), CellTriggers.newPoints(listOf(p1, p2), listOf(p1, p3, p2)))
        // reverse / round trip add no new values
        assertTrue(CellTriggers.newPoints(listOf(p1, p2), listOf(p2, p1, p2)).isEmpty())
    }

    /** After routing, the installed areas along the route are checked for a newer version (quiet). */
    @Test fun afterRoutingInstalledCorridorCellsAreCheckedOncePerHour() {
        var t = 1_000_000L
        val f = FakeCells(installed = mutableSetOf(meran))
        val tr = CellTriggers(f) { t }
        val line = listOf(GeoPoint(46.67, 11.15), GeoPoint(46.68, 11.17))
        assertEquals(listOf(meran), tr.freshenAlong(line))
        assertEquals(Triple(listOf(meran), CellReason.REFRESH, false), f.requests.last())
        f.queued.clear()
        assertEquals(emptyList<CellId>(), tr.freshenAlong(line)) // within the hour: no second check
        t += CellTriggers.FRESH_CHECK_MS
        assertEquals(listOf(meran), tr.freshenAlong(line))
        // nothing installed along the route / no key: nothing
        assertEquals(emptyList<CellId>(), CellTriggers(FakeCells()).freshenAlong(line))
        assertEquals(emptyList<CellId>(), CellTriggers(FakeCells(installed = mutableSetOf(meran), downloadsAvailable = false)).freshenAlong(line))
    }

    /** The corridor belongs to the current plan – a new route drops the old corridor first. */
    @Test fun t4NewRouteDropsTheOldCorridor() {
        val f = FakeCells()
        val t = CellTriggers(f)
        val east2 = listOf(middle, GeoPoint(46.67, 11.70)) // Meran → two cells east
        t.routeComputed(east2)!!
        val far = CellId.alongLine(east2, OfflineCorridor.MAX_M) - CellId.alongLine(listOf(middle, GeoPoint(46.67, 11.20)), OfflineCorridor.MAX_M).toSet()
        assertTrue(far.isNotEmpty() && far.all { it in f.queued })
        // undo: the route is short again → the far cells go
        t.routeComputed(listOf(middle, GeoPoint(46.67, 11.20)))
        assertTrue(far.none { it in f.queued })
    }

    /** No route (cleared, long-route question, Cancel, not routed): no corridor, nothing requested. */
    @Test fun planWithoutRouteKeepsNoCorridor() {
        val f = FakeCells()
        val t = CellTriggers(f)
        t.routeComputed(listOf(middle, GeoPoint(46.67, 11.70)))
        val before = f.requests.size
        t.planRoute(null)
        assertTrue(f.queued.isEmpty())
        assertEquals(emptySet<CellId>(), f.kept.last())
        assertEquals(before, f.requests.size)
    }

    /** Meran → Hamburg, ~900 km straight: far more corridor cells than 300 MB. */
    private val far = (0..90).map { GeoPoint(46.67 + it * 0.0894, 11.16 - it * 0.0127) }

    /** Chriss 2026-11-29 22:18 / 22:28 (a1, 300 MB): the 30-region cap falls; a large route asks once, then loads ALL of its corridor. */
    @Test fun aLargeRouteAsksOnceAndThenLoadsEverything() {
        val f = FakeCells()
        val t = CellTriggers(f)
        val corridor = CellId.alongLine(far, OfflineCorridor.MAX_M, max = CellTriggers.CORRIDOR_LIMIT)
        assertNull("nothing loads before the answer", t.routeComputed(far, corridor))
        assertTrue(f.requests.isEmpty())
        val ask = t.routeAsk!!
        assertEquals(corridor.size * TourCorridor.CELL_BYTES, ask.bytes)
        val job = t.answerRouteAsk(load = true)!!
        assertEquals(corridor.toSet(), (job.cells + job.margin).toSet())
        assertNull(t.routeAsk)
        f.queued.clear() // the same route, a little changed: not asked again
        assertNotNull(t.routeComputed(far.dropLast(1), activity = null))
        assertNull(t.routeAsk)
    }

    @Test fun laterLoadsNothingAndIsNotAskedAgainForThisRoute() {
        val f = FakeCells()
        val t = CellTriggers(f)
        t.routeComputed(far)
        assertNull(t.answerRouteAsk(load = false))
        assertNull(t.routeComputed(far.dropLast(1)))
        assertNull("once", t.routeAsk)
        assertTrue(f.requests.isEmpty())
        assertTrue("a tour on it keeps the answer", t.tourStarted(far).isEmpty())
        val other = far.map { GeoPoint(it.lat, it.lon - 8.0) }
        t.routeComputed(other)
        assertNotNull("another route asks again", t.routeAsk)
        t.planRoute(null)
        assertNull("the plan was cleared: no question", t.routeAsk)
    }

    /** Pixel 7, 2026-11-30 (Göttingen → Dresden): after "Später" and a restart of the app the question came again for the same route. */
    @Test fun theAnswerSurvivesARestart() {
        for (load in listOf(false, true)) {
            var kept: String? = null
            val memory = object : RouteAnswers { override var stored: String? get() = kept
                set(v) { kept = v } }
            CellTriggers(FakeCells(), answers = memory).also { it.routeComputed(far); it.answerRouteAsk(load) }
            val f = FakeCells()
            val again = CellTriggers(f, answers = memory) // the app was started again
            again.routeComputed(far.dropLast(1))
            assertNull("not asked again", again.routeAsk)
            assertEquals("Später stays Später, Laden loads on", load, f.requests.isNotEmpty())
            again.routeComputed(far.map { GeoPoint(it.lat, it.lon - 8.0) })
            assertNotNull("another route is asked about", again.routeAsk)
        }
    }

    /** Field, Chriss 2026-12-26: „Später“ was kept for good and no place loaded the maps any more – a dead end before the start. */
    @Test fun laterIsNeverADeadEnd() {
        var kept: String? = null
        val memory = object : RouteAnswers { override var stored: String? get() = kept
            set(v) { kept = v } }
        CellTriggers(FakeCells(), answers = memory).also { it.routeComputed(far); it.answerRouteAsk(false) }
        val f = FakeCells()
        val t = CellTriggers(f, answers = memory) // started again
        val corridor = t.corridorOf(far, null)
        assertNull("Los geht's alone loads nothing", t.routeComputed(far))
        assertEquals("what the button names", corridor.size * TourCorridor.CELL_BYTES, t.routeLoad(far, null))
        t.allowRoute(far, null) // „Karten laden“
        assertNotNull(t.routeComputed(far))
        assertEquals("all of it", corridor.toSet(), f.queued.keys.toSet())
        assertNull("on its way: no button", t.routeLoad(far, null))
        f.queued.clear()
        assertNotNull("the yes holds after a restart", CellTriggers(f, answers = memory).routeComputed(far))
    }

    @Test fun theSignOpensTheQuestionAgainWhateverWasAnswered() {
        val f = FakeCells()
        val t = CellTriggers(f)
        t.routeComputed(far); t.answerRouteAsk(load = false)
        assertNotNull(t.askRoute(far, null))
        assertNotNull(t.routeAsk)
        assertTrue("asking loads nothing", f.requests.isEmpty())
        assertNotNull(t.answerRouteAsk(load = true))
        assertTrue(f.queued.isNotEmpty())
        assertNull("nothing left to ask for", t.askRoute(far, null))
        val small = FakeCells()
        val s = CellTriggers(small)
        val line = listOf(GeoPoint(46.67, 11.16), GeoPoint(46.70, 11.16))
        assertNotNull("a small route whose load was cancelled or failed", s.askRoute(line, null))
        s.answerRouteAsk(load = true)
        assertTrue(small.queued.isNotEmpty())
        assertNull("a build that cannot load", CellTriggers(FakeCells(downloadsAvailable = false)).routeLoad(far, null))
    }

    @Test fun anUnreadableStoredAnswerIsNoAnswer() {
        for (bad in listOf("", "later", "later|x,10-1", "whatever|10-543-361")) {
            val t = CellTriggers(FakeCells(), answers = object : RouteAnswers { override var stored: String? = bad })
            t.routeComputed(far)
            assertNotNull(bad, t.routeAsk)
        }
    }

    /** Below 300 MB everything loads without a word; known sizes count, an area on its way or on the phone does not. */
    @Test fun aNormalRouteNeverAsks() {
        val line = (0..40).map { GeoPoint(46.67 + it * 0.02, 11.16) } // ~90 km
        val f = FakeCells()
        assertNotNull(CellTriggers(f).routeComputed(line))
        val small = FakeCells().apply { size = 1_000_000L }
        val t = CellTriggers(small)
        t.routeComputed(far.take(60))
        assertNull("many small areas stay below", t.routeAsk)
    }

    /** MD-11: a day of a multi-day trip is never asked about. */
    @Test fun aTripsDayIsNeverAsked() {
        val f = FakeCells()
        val t = CellTriggers(f)
        assertNotNull(t.routeComputed(far, ask = false))
        assertNull(t.routeAsk)
    }

    /** A followed track (GPX, recording) is asked like a route – one rule, never silently a part (captain 2026-11-29 22:50). */
    @Test fun aLargeFollowedTrackIsAskedLikeARouteAndLoadsAllOfIt() {
        val f = FakeCells()
        val t = CellTriggers(f)
        assertTrue("never a silent part", t.tourStarted(far).isEmpty())
        assertTrue(f.requests.isEmpty())
        t.routeComputed(far)
        assertNotNull(t.routeAsk)
        t.answerRouteAsk(load = true)
        f.queued.clear()
        assertEquals(CellId.alongLine(far, OfflineCorridor.MAX_M).toSet(), t.tourStarted(far).toSet())
        assertEquals("its requests belong to what is followed now", CellId.alongLine(far, OfflineCorridor.MAX_M).toSet(), f.kept.last())
    }

    /**
     * Owner 2026-11-07 (F-OFF-02): the corridor is 10 km on foot and 20 km for every bike activity. The Vellau → Leiteralm
     * line has areas 10–20 km away: a bike plan asks for them (quietly, as margin), a hike plan does not, a plan whose
     * activity is not known gets the bike's corridor (robust first).
     */
    @Test fun t4CorridorWidthFollowsTheActivity() {
        val line = listOf(GeoPoint(46.6956, 11.10935), GeoPoint(46.70605, 11.11125))
        val band = CellId.alongLine(line, 20_000.0) - CellId.alongLine(line, 10_000.0).toSet()
        assertTrue("areas between 10 and 20 km", band.isNotEmpty())
        val hike = FakeCells(installed = mutableSetOf(meran))
        assertNull(CellTriggers(hike).routeComputed(line, activity = Activity.HIKE))
        assertTrue(band.none { it in hike.queued })
        for (a in Activity.entries.filter { it != Activity.HIKE } + listOf(null)) {
            val bike = FakeCells(installed = mutableSetOf(meran))
            val job = CellTriggers(bike).routeComputed(line, activity = a)!!
            assertTrue("$a", band.all { it in bike.queued })
            // the route itself has the detailed map: the wider margin is quiet, never "No detailed map"
            assertTrue("$a", job.cells.isEmpty())
            assertEquals("$a", job.margin.toSet(), bike.queued.keys)
        }
        // the same corridor through corridorOf (the precomputed one the ViewModel passes)
        assertEquals(CellId.alongLine(line, 20_000.0), CellTriggers(FakeCells()).corridorOf(line, Activity.MTB))
        assertEquals(CellId.alongLine(line, 10_000.0), CellTriggers(FakeCells()).corridorOf(line, Activity.HIKE))
    }

    /** The activity changes on a plan (bike → hike): the next computed route's corridor drops the bike's wider margin. */
    @Test fun t4ActivityChangeNarrowsTheCorridorOnTheNextRoute() {
        val line = listOf(GeoPoint(46.6956, 11.10935), GeoPoint(46.70605, 11.11125))
        val band = CellId.alongLine(line, 20_000.0) - CellId.alongLine(line, 10_000.0).toSet()
        val f = FakeCells(installed = mutableSetOf(meran))
        val t = CellTriggers(f)
        t.routeComputed(line, activity = Activity.EBIKE)
        assertTrue(band.all { it in f.queued })
        t.routeComputed(line, activity = Activity.HIKE)
        assertTrue(band.none { it in f.queued })
        // the plan settles without a new route but with its line: the hike corridor is kept, the bike's band stays gone
        t.routeComputed(line, activity = Activity.MTB)
        t.planRoute(line, Activity.HIKE)
        assertTrue(band.none { it in f.queued })
    }

    /** A tour started on a bike route secures the 20 km corridor; on foot 10 km. */
    @Test fun tourStartedUsesTheActivityCorridor() {
        val line = listOf(GeoPoint(46.6956, 11.10935), GeoPoint(46.70605, 11.11125))
        val band = CellId.alongLine(line, 20_000.0) - CellId.alongLine(line, 10_000.0).toSet()
        val hike = FakeCells(installed = mutableSetOf(meran))
        assertTrue(CellTriggers(hike).tourStarted(line, activity = Activity.HIKE).none { it in band })
        val bike = FakeCells(installed = mutableSetOf(meran))
        assertTrue(CellTriggers(bike).tourStarted(line, activity = Activity.BIKE_TREKKING).containsAll(band))
    }
}
