package com.onpath.app.cells

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * Field / E2E 2026-12-02 (run 46983792388, Chriss 2026-12-03 „das mit den 99 % müssen wir lösen, ist der erste
 * Eindruck“): the very first map stood 19.5 s at 99 % – every map layer was in, the POIs were still encoded as tiles
 * ([PoiTiles]) and that part said nothing. The join reports its progress through every part, POI tiles included, in
 * steps no larger than a small part of the whole: on a slow phone the time between two steps is that part of the join's
 * time (measured on donald, 10-531-342: the POI part is more than half the join's time – it is weighted by its cost).
 */
class JoinProgressPoiTest {
    @get:Rule val tmp = TemporaryFolder()

    @Test fun thePoiTilesPartMovesTheBarInSmallStepsUpToTheEnd() {
        val data = tmp.newFolder("data")
        val cell = CellId(543, 361)
        val dl = tmp.newFolder("dl")
        val m = CellFixtures.cell(dl, cell, "v1", pois = 4000)
        val ticks = ArrayList<Pair<Long, Long>>()
        CellStore(data).apply(listOf(CellStore.Download(m, dl))) { done, total -> ticks += done to total }
        val total = ticks.last().second
        assertTrue("no progress at all", ticks.size > 2)
        assertEquals("ends at the whole", total, ticks.last().first)
        ticks.zipWithNext().forEach { (a, b) -> assertTrue("went back: ${a.first} → ${b.first}", b.first >= a.first) }
        // the largest step: at most 10 % of the whole join (before: the POI tiles' 15–60 % in one jump at the end)
        val jump = ticks.zipWithNext().maxOf { (a, b) -> b.first - a.first }
        assertTrue("a step of ${jump * 100 / total} % of the join – ${ticks.map { it.first * 100 / total }.distinct()}", jump * 10 <= total)
        // the POI part has steps of its own: values strictly between where the tile layers end and the end
        val distinct = ticks.map { it.first * 100 / total }.distinct()
        assertTrue("the POI part said nothing on its way – $distinct", distinct.count { it in 60..99 } >= 4)
    }

    @Test fun poiTilesBuildReportsItsWayFromZeroToOne() {
        val dl = tmp.newFolder("dl2")
        CellFixtures.cell(dl, CellId(543, 361), "v1", pois = 2000)
        val seen = ArrayList<Double>()
        PoiTiles.build(listOf(PoiTiles.Input(File(dl, "pois.geojson")) { _, _ -> true }), File(tmp.root, "p.pmtiles"),
            File(tmp.root, "w")) { seen += it }
        assertTrue("reported ${seen.size} times", seen.size >= 5)
        seen.zipWithNext().forEach { (a, b) -> assertTrue("went back: $a → $b", b >= a) }
        assertEquals(1.0, seen.last(), 1e-9)
        assertTrue("never above 1: $seen", seen.all { it in 0.0..1.0 })
    }
}
