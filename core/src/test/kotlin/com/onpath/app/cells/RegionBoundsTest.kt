package com.onpath.app.cells

import com.onpath.app.routing.GeoPoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * „There is a map here“ from an imported map package counts only where its base map really has detail tiles (field
 * 2026-12-13, Chriss' Pixel 7: one empty world tile said „covered“ everywhere – no map was loaded and nothing said so).
 */
class RegionBoundsTest {
    @get:Rule val tmp = TemporaryFolder()
    private val meran = CellId(543, 361)
    private val tile = PmTiles.gzip(byteArrayOf(1, 2, 3))

    private fun base(vararg tiles: Triple<Int, Int, Int>): RegionBounds {
        val dir = tmp.newFolder()
        PmTiles.write(tiles.associateWith { tile }, File(dir, "base.pmtiles"))
        return RegionBounds(dir)
    }

    @Test fun aWorldMapWithoutDetailCoversNothing() {
        val r = base(Triple(0, 0, 0), Triple(1, 1, 0), Triple(10, meran.x, meran.y))
        assertFalse(r.covers(meran.center))
        assertNull("no area either: the overview stays visible there", r.get())
    }

    @Test fun onlyTheCellsWithDetailTilesAreCovered() {
        val far = CellId(560, 340); val third = CellId(700, 900)
        val r = base(Triple(0, 0, 0), Triple(14, meran.x * 16 + 5, meran.y * 16 + 9), Triple(13, far.x * 8 + 7, far.y * 8), Triple(12, third.x * 4 + 3, third.y * 4 + 3))
        for (c in listOf(meran, far, third)) assertTrue(c.id, r.covers(c.center))
        for (c in listOf(CellId(551, 350), CellId(542, 361), CellId(544, 361), CellId(543, 360), CellId(543, 362))) assertFalse(c.id, r.covers(c.center))
        assertNotNull(r.get())
    }

    @Test fun everyCellOfAFullPackageAndNoneBeside() {
        val inside = (540..546).flatMap { x -> (358..364).map { CellId(x, it) } }
        val r = base(*inside.flatMap { c -> (0 until 4).flatMap { x -> (0 until 4).map { y -> Triple(12, c.x * 4 + x, c.y * 4 + y) } } }.toTypedArray())
        for (x in 536..550) for (y in 354..368) CellId(x, y).let { assertEquals(it.id, it in inside, r.covers(it.center)) }
    }

    @Test fun oneRunOverTheWorldCoversEverything() { // the E2E tests' placeholder (E2EBase.writeTinyMapPackage)
        val dir = tmp.newFolder(); val world = Triple(12, 0, 0)
        PmTiles.write(mapOf(Triple(0, 0, 0) to tile, world to tile, Triple(14, 0, 0) to tile), File(dir, "base.pmtiles"), runs = mapOf(world to (1L shl 24)))
        assertTrue(File(dir, "base.pmtiles").length() < 1_024)
        assertTrue(listOf(meran, CellId(0, 0), CellId(1023, 1023)).all { RegionBounds(dir).covers(it.center) })
    }

    @Test fun noFileOrABrokenOneCoversNothing() {
        assertFalse(RegionBounds(tmp.newFolder()).covers(meran.center))
        val dir = tmp.newFolder(); File(dir, "base.pmtiles").writeText("not a map")
        assertFalse(RegionBounds(dir).covers(meran.center)); assertNull(RegionBounds(dir).get())
    }
}
