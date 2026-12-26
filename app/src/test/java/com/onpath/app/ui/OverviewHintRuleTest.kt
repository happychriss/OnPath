package com.onpath.app.ui

import com.onpath.app.cells.CellId
import com.onpath.app.cells.CellState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Field test 0.8.7: centre inside a downloaded area, half the screen overview only – the hint must show. */
class OverviewHintRuleTest {
    private val cell = CellId(543, 361)
    private val b = cell.bbox // west, south, east, north

    private fun detailed(south: Double, west: Double, north: Double, east: Double) =
        OverviewHintRule.samples(south, west, north, east).map { (lat, lon) -> CellId.at(lat, lon) == cell }

    @Test fun samplesCoverTheView() {
        val s = OverviewHintRule.samples(0.0, 0.0, 10.0, 10.0)
        assertEquals(OverviewHintRule.GRID * OverviewHintRule.GRID, s.size)
        assertTrue(s.all { (lat, lon) -> lat in 0.0..10.0 && lon in 0.0..10.0 })
    }

    @Test fun viewInsideTheCellHasNoHint() {
        val h = (b[3] - b[1]) / 4; val w = (b[2] - b[0]) / 4
        val c = cell.center
        assertFalse(OverviewHintRule.show(11.0, detailed(c.lat - h, c.lon - w, c.lat + h, c.lon + w)))
    }

    @Test fun centreInTheCellButHalfTheViewOutsideShowsTheHint() {
        // view centred a little inside the west edge: the left half is overview only
        val h = (b[3] - b[1]) / 4; val w = (b[2] - b[0]) / 4
        val lat = cell.center.lat; val lon = b[0] + w * 0.2
        val d = detailed(lat - h, lon - w, lat + h, lon + w)
        assertTrue(CellId.at(lat, lon) == cell)
        assertTrue(OverviewHintRule.show(10.2, d))
    }

    @Test fun aThinStripOfOverviewHasNoHint() {
        val h = (b[3] - b[1]) / 4; val w = (b[2] - b[0]) / 4
        val lat = cell.center.lat; val lon = b[0] + w * 0.9  // only ~5 % of the view west of the edge
        assertFalse(OverviewHintRule.show(10.5, detailed(lat - h, lon - w, lat + h, lon + w)))
    }

    /** Below zoom 10 none – only after „Abbrechen“ on the first map already at the far view, where the map stands then. */
    @Test fun belowZoomTenNeverAHint() {
        assertFalse(OverviewHintRule.show(9.9, List(25) { false }))
        fun near(zoom: Double, stopped: Boolean) = OverviewHintRule.near(OverviewHintRule.nearness(zoom), stopped)
        val far = com.onpath.app.domain.FarView.ZOOM
        assertEquals(listOf(false, true), listOf(near(far, false), near(OverviewHintRule.MIN_ZOOM, false)))
        assertEquals(listOf(false, true, true), listOf(near(far - 1, true), near(far, true), near(OverviewHintRule.MIN_ZOOM, true)))
    }

    @Test fun noDetailedMapAtAllShowsTheHint() = assertTrue(OverviewHintRule.show(12.0, List(25) { false }))

    // "Detailkarte laden" asks for the map centre (owner 2026-11-06)
    @Test fun loadAsksForTheCentreOfTheVisibleBox() {
        val box = listOf(51.0, 6.0, 52.0, 7.0, 1.0)
        val c = OverviewHintRule.centre(box)!!
        assertEquals(51.5, c.lat, 1e-9); assertEquals(6.5, c.lon, 1e-9)
        val here = CellId.at(c)!!; val east = CellId(here.x + 1, here.y); val far = CellId(here.x + 3, here.y)
        assertEquals(c, OverviewHintRule.target(box, setOf(here, east)))
        assertEquals("the centre has its map: the tap loads the nearest area without one", east, OverviewHintRule.target(box, setOf(far, east))?.let { CellId.at(it) })
    }

    @Test fun noVisibleBoxNoLoad() {
        assertEquals(null, OverviewHintRule.centre(null))
        assertEquals(null, OverviewHintRule.centre(listOf(51.0, 6.0)))
    }

    // the pill covers nothing: it starts under the loading sign, whose block grows where the font or a narrow phone wraps it
    @Test fun pillSitsUnderTheLoadingSign() {
        for (w in listOf(320, 360, 412)) for (f in listOf(1f, 1.3f, 2f)) {
            val signLines = if (w == 320 && f > 1.2f || f > 1.5f) 2 else 1
            val signBottom = CreditPlace.TOP_DP + 15 * f + 6 + 4 + 15 * f * signLines + 6
            assertTrue("$w dp, font $f", OverviewPillPlace.topDp(MessagePlacement.topDp(MessageScreen.PLAN, planTopDp = CreditPlace.blockDp(f, w)), null) >= signBottom)
        }
        assertTrue("a full tap target", OverviewPillPlace.HEIGHT_DP >= 48)
    }

    /** Chriss 2026-11-29: „oben, mittig fester Platz“ – the sign that starts and stops moved the pill up and down. */
    @Test fun pillStaysWhereItIsWhenTheLoadingSignComes() {
        val screen = java.io.File("src/main/java/com/onpath/app/ui/MapScreen.kt").readText()
        val pill = screen.substringAfter("            OverviewPill(").substringBefore("\n        }")
        assertTrue(pill, pill.contains("Alignment.TopCenter"))
        assertTrue("only a box in its place moves it", pill.contains("vm.mapData.topBoxShown") && !pill.contains("backgroundStripShown"))
        assertTrue(screen.contains("vm.mapData.topBoxShown = placed.boxStands"))
        assertTrue("the loading sign alone moves nothing", !PlanTop.of<Any, Any>(false, null, null, strip = true).boxStands)
    }

    /** Chriss 2026-11-29 „2b“: a tap on the pill loads at once, the size stands in the loading window – no question. */
    @Test fun aTapOnThePillLoadsWithoutAQuestion() {
        val screen = java.io.File("src/main/java/com/onpath/app/ui/MapScreen.kt").readText()
        assertTrue(screen.contains("OverviewPill(onLoad = { OverviewHintRule.target(cam.hintKey, viewMissing)?.let(vm.mapData::loadArea) }"))
        val flow = java.io.File("src/main/java/com/onpath/app/ui/MapDataFlow.kt").readText()
        assertTrue(flow.substringAfter("fun loadArea(").substringBefore("\n    }").contains("CellWhy.TAPPED"))
        assertTrue("a tap on the map still asks", flow.substringAfter("fun mapTapped(").substringBefore("\n    }").contains("loadAsk = LoadAsk("))
    }

    /** Chriss 2026-12-26: × puts the pill away for this area; a small pan does not bring it back, another area has its own. */
    @Test fun closedForThisAreaOnly() {
        val far = CellId(cell.x + 3, cell.y)
        val closed = OverviewHintRule.around(setOf(cell))
        assertFalse(OverviewHintRule.closed(setOf(cell), emptySet()))
        assertTrue(OverviewHintRule.closed(setOf(cell, CellId(cell.x + 1, cell.y - 1)), closed))
        assertFalse(OverviewHintRule.closed(setOf(cell, far), closed))
        assertEquals("the edge of the grid", 6, OverviewHintRule.around(setOf(CellId(0, 0))).size)
    }

    @Test fun pillGoesBelowTheDownloadStrip() {
        assertEquals(120, OverviewPillPlace.topDp(rowTopDp = 120, stripBottomDp = null))
        assertEquals(150 + MessagePlacement.GAP_DP, OverviewPillPlace.topDp(rowTopDp = 120, stripBottomDp = 150))
        assertEquals(120, OverviewPillPlace.topDp(rowTopDp = 120, stripBottomDp = 90)) // a short strip: the row stays
    }

    /** Field bug 2026-11-27: „Nur Übersichtskarte · Detailkarte laden“ while those very areas were loading (Rabland, Madrid). */
    @Test fun noOfferToLoadWhatIsAlreadyOnItsWay() {
        val other = CellId(542, 361)
        val missing = setOf(cell, other)
        assertTrue(OverviewHintRule.coming(missing, mapOf(cell to CellState.Downloading(1, 10), other to CellState.Queued(2, 60))))
        assertTrue("a busy server: still on its way",
            OverviewHintRule.coming(missing, mapOf(cell to CellState.Offline("busy", serverSide = true), other to CellState.Requested)))
        // Chriss 2026-12-25: the pill flashed up beside the turning sign – a neighbour at the edge of the view was not asked for
        for (s in listOf(CellState.Requested, CellState.Queued(2, 60), CellState.Building("base", 0.4, 60), CellState.Downloading(1, 10), CellState.Installing))
            assertTrue("$s: the view's map is loading", OverviewHintRule.coming(missing, mapOf(cell to s)))
        assertFalse("one waits for Wi-Fi, nobody asked for the other: the offer is real", OverviewHintRule.coming(missing, mapOf(cell to CellState.WaitingForWifi(1))))
        assertFalse("nothing loads: the offer is real", OverviewHintRule.coming(missing, emptyMap()))
        assertFalse("failed: the offer comes back", OverviewHintRule.coming(missing, mapOf(cell to CellState.Failed("x"))))
        assertFalse("nothing missing: nothing to say", OverviewHintRule.coming(emptySet(), emptyMap()))
    }
}
