package com.onpath.app.domain

import com.onpath.app.cells.CellId
import com.onpath.app.cells.CellState
import com.onpath.app.data.Geo
import com.onpath.app.routing.GeoPoint
import com.onpath.app.routing.Rd5Parts
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Owner 2026-11-03 (comparison card 3): the plan's mode pill says whether the route works without a network –
 * "PLANEN · Ohne Netz ✓" (map along the route + the corridor's routing data on the phone), "⟳" (all that is missing is
 * on its way), "⚠" (something missing and not loading). A tap explains it in one line.
 */
class OfflineReadyTest {
    private val a = GeoPoint(51.1673, 6.9274)
    private val b = GeoPoint(51.1700, 6.9350)
    private val line = listOf(a, b)
    private val cellA = CellId.at(a)!!
    private val here = mapOf(cellA to OfflineReady.Cell.HERE)

    @Test fun noRouteNoLabel() {
        assertNull(OfflineReady.of(listOf(a), here, emptyList(), { true }, emptySet()))
    }

    @Test fun mapAndWaysOnThePhoneIsReady() {
        val r = OfflineReady.of(line, here, listOf("E5_N50_1_2"), { true }, emptySet())!!
        assertEquals(OfflineReady.State.READY, r.state)
        assertFalse(r.waysMissing)
    }

    @Test fun everythingMissingOnItsWayIsLoading() {
        val r = OfflineReady.of(line, mapOf(cellA to OfflineReady.Cell.LOADING), listOf("p1", "p2"), { it == "p1" },
            setOf("p2"), loadingBytes = 12L * 1_048_576)!!
        assertEquals(OfflineReady.State.LOADING, r.state)
        assertTrue(r.waysMissing)
        assertEquals(12L * 1_048_576, r.loadingBytes)
    }

    @Test fun somethingMissingAndNotLoadingIsMissing() {
        // a routing part not in the loader's list (no network, Wi-Fi only, failed)
        assertEquals(OfflineReady.State.MISSING,
            OfflineReady.of(line, here, listOf("p1"), { false }, emptySet())!!.state)
        // a map region waiting for Wi-Fi beside one that downloads
        assertEquals(OfflineReady.State.MISSING,
            OfflineReady.of(line, mapOf(cellA to OfflineReady.Cell.MISSING), emptyList(), { true }, emptySet())!!.state)
    }

    @Test fun cellStatesMapToHereLoadingMissing() {
        assertEquals(OfflineReady.Cell.HERE, OfflineReady.cell(null, onPhone = true))
        assertEquals(OfflineReady.Cell.HERE, OfflineReady.cell(CellState.Ready("v1"), onPhone = false))
        // owner 2026-11-06: only what is in the map counts – being joined / joined after the tour is not there yet
        assertEquals(OfflineReady.Cell.LOADING, OfflineReady.cell(CellState.Installing, onPhone = false))
        assertEquals(OfflineReady.Cell.LOADING, OfflineReady.cell(CellState.Downloaded, onPhone = false))
        assertEquals(OfflineReady.Cell.LOADING, OfflineReady.cell(CellState.Downloading(1, 10), onPhone = false))
        assertEquals(OfflineReady.Cell.LOADING, OfflineReady.cell(CellState.Building("base", 0.4, null), onPhone = false))
        assertEquals(OfflineReady.Cell.MISSING, OfflineReady.cell(CellState.WaitingForWifi(null), onPhone = false))
        assertEquals(OfflineReady.Cell.MISSING, OfflineReady.cell(CellState.Offline("no net"), onPhone = false))
        assertEquals(OfflineReady.Cell.MISSING, OfflineReady.cell(null, onPhone = false))
    }

    @Test fun missingMapIsMeasuredAlongTheLine() {
        val r = OfflineReady.of(line, mapOf(cellA to OfflineReady.Cell.MISSING), emptyList(), { true }, emptySet())!!
        assertEquals(Geo.distance(a, b), r.missingMapM, 1.0)
        assertEquals(0.0, OfflineReady.lengthOver(line, emptySet()), 0.0)
    }

    /** Chriss 2026-11-29 22:14: the whole margin counts – a missing area beside the route is „unvollständig“, with its own words. */
    @Test fun aMissingAreaOfTheMarginIsNotReady() {
        val beside = CellId(cellA.x + 1, cellA.y)
        val r = OfflineReady.of(line, here + (beside to OfflineReady.Cell.MISSING), emptyList(), { true }, emptySet())!!
        assertEquals(OfflineReady.State.MISSING, r.state)
        assertEquals("nothing of the line itself", 0.0, r.missingMapM, 0.0)
        assertEquals("Not all maps for this route are loaded yet.", OfflineReady.explain(r))
        val ways = OfflineReady.of(line, here, listOf("p"), { false }, emptySet())!!
        assertTrue("only ways missing: today's words", OfflineReady.explain(ways) != OfflineReady.explain(r))
    }

    /** Owner 2026-12-25: the sign says apart whether the route itself still loads or only what lies beside it – map and ways. */
    @Test fun whatLoadsIsTheRouteOrOnlyItsMargin() {
        val beside = CellId(cellA.x + 1, cellA.y)
        val wayAt = OfflineReady.partsAt(line).single()
        val wayBeside = Rd5Parts.forPoint(GeoPoint(a.lat, a.lon + 1.0), 0.0).single().key
        fun loads(map: Map<CellId, OfflineReady.Cell>, waysMissing: Set<String>, waysLoading: Set<String> = waysMissing) =
            OfflineReady.of(line, map, listOf(wayAt, wayBeside), { it !in waysMissing }, waysLoading)!!.loads
        val margin = here + (beside to OfflineReady.Cell.LOADING)
        assertEquals("the map at the line", OfflineReady.Loads.ROUTE, loads(margin + (cellA to OfflineReady.Cell.LOADING), emptySet()))
        assertEquals("only the ways at the line", OfflineReady.Loads.ROUTE, loads(margin, setOf(wayAt)))
        assertEquals("only the map beside it", OfflineReady.Loads.MARGIN, loads(margin, emptySet()))
        assertEquals("only the ways beside it", OfflineReady.Loads.MARGIN, loads(here, setOf(wayBeside)))
        assertEquals("the line's ways wait, the margin loads", OfflineReady.Loads.MARGIN, loads(margin, setOf(wayAt), waysLoading = emptySet()))
        assertNull("all there", loads(here, emptySet()))
        assertNull("missing, but nothing loads", loads(here + (beside to OfflineReady.Cell.MISSING), setOf(wayAt), waysLoading = emptySet()))
    }

    /** A corridor cut off at its largest size is never „all there“ (captain 2026-11-29 22:20). */
    @Test fun aCutOffCorridorIsNeverReady() {
        assertEquals(OfflineReady.State.MISSING, OfflineReady.of(line, here, emptyList(), { true }, emptySet(), cutOff = true)!!.state)
    }

    @Test fun theTapExplainsInPlainWords() {
        assertEquals("Available offline: map, directions, plan changes and a new route if you stray – around this route.",
            OfflineReady.explain(OfflineReady.Result(OfflineReady.State.READY, 0.0, false, 0)))
        assertTrue(OfflineReady.explain(OfflineReady.Result(OfflineReady.State.LOADING, 0.0, true, 12L * 1_048_576)).contains("12 MB"))
        val missing = OfflineReady.explain(OfflineReady.Result(OfflineReady.State.MISSING, 3_000.0, false, 0))
        assertTrue(missing, missing.contains("3") && missing.contains("map"))
        assertTrue(OfflineReady.explain(OfflineReady.Result(OfflineReady.State.MISSING, 0.0, true, 0)).contains("Trail data"))
    }

    /** The pill's words by state (owner 2026-11-27, was "Ohne Netz"), EN + DE. */
    @Test fun thePillSaysOfflineByState() {
        assertEquals("Available offline", OfflineReady.pillWord(OfflineReady.State.READY))
        assertEquals("Offline: loading …", OfflineReady.pillWord(OfflineReady.State.LOADING))
        assertEquals("Offline: incomplete", OfflineReady.pillWord(OfflineReady.State.MISSING))
        val before = java.util.Locale.getDefault()
        java.util.Locale.setDefault(java.util.Locale.GERMANY)
        try {
            assertEquals("Offline verfügbar", OfflineReady.pillWord(OfflineReady.State.READY))
            assertEquals("Offline: lädt …", OfflineReady.pillWord(OfflineReady.State.LOADING))
            assertEquals("Offline: unvollständig", OfflineReady.pillWord(OfflineReady.State.MISSING))
        } finally {
            java.util.Locale.setDefault(before)
        }
    }

}
