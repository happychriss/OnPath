package com.onpath.app.e2e

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.onpath.app.cells.PmTiles
import com.onpath.app.cells.PmTilesAppend
import com.onpath.app.cells.PoiTiles
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.maps.Style
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * The bearing assumption of the append-only map store (docs/team/items/2026-12-04-map-join-append-spec.md §1, §9, captain
 * 2026-12-04): MapLibre Native draws a PMTiles source addressed through `g…/../data-…/x.pmtiles` (a), reads the NEW
 * header under a NEW url string after an append to the same file without an app restart (b), and the old url string
 * keeps working from its cached header (c). Area A and B lie in different z10 tiles; the source is a POI tile archive
 * ([PoiTiles], real MVT) drawn as big circles.
 */
@RunWith(AndroidJUnit4::class)
class MapStoreAppendPathE2ETest : E2EBase() {

    private val aLat = MERAN_LAT; private val aLon = MERAN_LON
    private val bLat = 46.60; private val bLon = 11.62 // another z10 tile (x 545 vs 543)

    private fun poiArchive(dir: File, name: String, lat: Double, lon: Double, id: String): File {
        val gj = File(dir, "$name.geojson")
        gj.writeText("""{"type":"FeatureCollection","features":[""" +
            """{"type":"Feature","geometry":{"type":"Point","coordinates":[$lon,$lat]},"properties":{"kind":"restaurant","name":"$id","id":"$id"}}]}""")
        val out = File(dir, "$name.pmtiles")
        PoiTiles.build(listOf(PoiTiles.Input(gj) { _, _ -> true }), out, File(dir, "$name-work")) ?: error("no tiles for $name")
        return out
    }

    private fun style(url: String) = """{"version":8,"sources":{"probe":{"type":"vector","url":"$url"}},
        "layers":[{"id":"bg","type":"background","paint":{"background-color":"#ffffff"}},
        {"id":"probe-dots","type":"circle","source":"probe","source-layer":"${PoiTiles.LAYER}",
         "paint":{"circle-radius":40,"circle-color":"#d00000"}}]}"""

    private fun setStyle(json: String) {
        val loaded = CountDownLatch(1)
        onMap { m -> m.setStyle(Style.Builder().fromJson(json)) { loaded.countDown() } }
        assertTrue("style loaded", loaded.await(15, TimeUnit.SECONDS))
    }

    /** Names of the probe features drawn when the camera sits on [lat]/[lon] (z12), after the tiles came in. */
    private fun drawnAt(lat: Double, lon: Double): Set<String> {
        onMap { m -> m.moveCamera(CameraUpdateFactory.newLatLngZoom(LatLng(lat, lon), 14.0)) }
        val (w, h) = mapSize()
        var names = emptySet<String>()
        val end = System.currentTimeMillis() + 10_000
        while (System.currentTimeMillis() < end) {
            val done = CountDownLatch(1)
            onMap { m ->
                names = m.queryRenderedFeatures(android.graphics.RectF(0f, 0f, w, h), "probe-dots")
                    .mapNotNull { it.getStringProperty("name") }.toSet()
                done.countDown()
            }
            done.await(5, TimeUnit.SECONDS)
            if (names.isNotEmpty()) break
            pause(250, "poll: tiles load asynchronously")
        }
        pause(1_000, "let a late tile land before the screenshot")
        return names
    }

    /** Exactly the probe's own folder goes again – nothing else on the phone is touched. */
    @org.junit.After fun removeProbe() {
        if (!File(dataDir, "cells-probe").deleteRecursively()) android.util.Log.w("MapStoreAppendPath", "cells-probe not fully removed")
    }

    @Test fun appendedTilesShowUnderANewUrlAndTheOldUrlStaysValid() {
        // a phone with real maps (S10 run, captain 2026-12-04) is never wiped: the probe lives in its own folder
        // (cells-probe), the real store and the settings are not touched; a bare emulator gets the clean start
        if (File(dataDir, "cells/store").isDirectory) launchKeepingData() else launch()
        val root = File(dataDir, "cells-probe/store").apply { deleteRecursively(); mkdirs() }
        val g1 = File(root, "g000001").apply { mkdirs() }
        val data = File(root, "data-000001").apply { mkdirs() }
        val work = File(dataDir, "cells-probe/work").apply { mkdirs() }
        val archive = File(data, "base.pmtiles")
        poiArchive(work, "a", aLat, aLon, "A").copyTo(archive, overwrite = true)
        val url1 = "pmtiles://file://${g1.absolutePath}/../data-000001/base.pmtiles"
        assertTrue("url keeps '..'", url1.contains("/g000001/../data-000001/"))

        // (a) drawn through the '..' path
        setStyle(style(url1))
        val a1 = drawnAt(aLat, aLon); shot("1-url1-at-A")
        assertEquals("(a) A drawn through g000001/../data-000001", setOf("A"), a1)
        val b1 = drawnAt(bLat, bLon); shot("1-url1-at-B")
        assertEquals("B not in the archive yet", emptySet<String>(), b1)

        // append B to the SAME file, header written in place, new generation folder → new url string
        val h0 = PmTilesAppend.readHeader(archive); val len0 = archive.length()
        val b = poiArchive(work, "b", bLat, bLon, "B")
        val r = PmTilesAppend.append(archive, len0, h0, { _, _, _ -> true }, listOf(PmTiles.Input(b) { _, _, _ -> true }))!!
        PmTilesAppend.writeHeader(archive, r.header)
        assertTrue("appended, not rewritten", archive.length() > len0)
        val g2 = File(root, "g000002").apply { mkdirs() }
        val url2 = "pmtiles://file://${g2.absolutePath}/../data-000001/base.pmtiles"

        // (b) the new url reads the new header: B and A, no restart
        setStyle(style(url2))
        val b2 = drawnAt(bLat, bLon); shot("2-url2-at-B")
        val a2 = drawnAt(aLat, aLon); shot("2-url2-at-A")
        assertEquals("(b) appended B drawn under the new url", setOf("B"), b2)
        assertEquals("(b) A still drawn under the new url", setOf("A"), a2)

        // (c) the old url again: its header was cached in step (a) – A still right, no garbage
        setStyle(style(url1))
        val a3 = drawnAt(aLat, aLon); shot("3-url1-again-at-A")
        val b3 = drawnAt(bLat, bLon); shot("3-url1-again-at-B")
        assertEquals("(c) A drawn under the old url after the append", setOf("A"), a3)
        // B under the old url: empty when MapLibre kept the old header (per url, plan §3), {B} when it read it again –
        // both are valid views of the file; anything else is garbage
        assertTrue("(c) old url shows nothing foreign at B: $b3", b3.isEmpty() || b3 == setOf("B"))
        android.util.Log.i("MapStoreAppendPath", "RESULT a1=$a1 b1=$b1 b2=$b2 a2=$a2 a3=$a3 b3=$b3 " +
            "h0.root=${h0.rootOffset} new.root=${r.header.rootOffset} len0=$len0 len1=${archive.length()}")
    }
}
