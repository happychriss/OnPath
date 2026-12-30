package com.onpath.app.cells

import com.onpath.app.poi.POI_LAYER_PREFIX
import com.onpath.app.poi.PoiKinds
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * The POI tiles the app writes ([PoiTiles]) must hold every POI from the zoom the format-2 style starts drawing its kind
 * (tools/make_style.py POI_TIERS) – otherwise a kind silently disappears at those zooms.
 */
class PoiTilesStyleTest {
    private val f2 = JSONObject(File("../app/src/main/assets/style/f2/onpath.json").readText())
    private val kinds = PoiKinds.all.map { it.key }.toSet()

    private fun strings(v: Any?): List<String> = when (v) {
        is String -> listOf(v)
        is JSONArray -> (0 until v.length()).flatMap { strings(v.get(it)) }
        else -> emptyList()
    }

    @Test fun everyPoiLayerReadsTheTilesFromItsKindsMinZoom() {
        val layers = f2.getJSONArray("layers").let { a -> (0 until a.length()).map { a.getJSONObject(it) } }
            .filter { it.optString("id").startsWith(POI_LAYER_PREFIX) }
        assertTrue(layers.size >= 10)
        for (l in layers) {
            assertEquals(l.getString("id"), "pois", l.getString("source"))
            assertEquals(l.getString("id"), "pois", l.getString("source-layer"))
            val minZoom = l.optDouble("minzoom", 0.0)
            val drawn = strings(l.opt("filter")).filter { it in kinds }
            assertTrue("${l.getString("id")}: filter names no kind – it would draw every kind", drawn.isNotEmpty())
            if (l.getString("id") == "poi-lift") continue // the big lifts only: checked below
            for (k in drawn) assertTrue("${l.getString("id")} draws $k from z$minZoom, tiles have it from z${PoiTiles.minZoom(k)}",
                PoiTiles.minZoom(k) <= minZoom)
        }
    }

    /** Chriss 2026-11-29 („Beide ab 13“): every kind appears at the same zoom, 13; train stations stay at 10, the big lifts come at 12, drag lifts, carpets and goods lifts have no sign (Chriss 2026-12-29). */
    @Test fun everyKindAppearsAtZoom13AndTrainStationsAt10() {
        for (style in listOf("onpath.json", "f2/onpath.json")) {
            val layers = JSONObject(File("../app/src/main/assets/style/$style").readText()).getJSONArray("layers").let { a -> (0 until a.length()).map { a.getJSONObject(it) } }
                .filter { it.optString("id").startsWith(POI_LAYER_PREFIX) }
            val lift = layers.single { it.getString("id") == "poi-lift" }
            assertEquals(PoiTiles.BIG_LIFTS_ZOOM.toDouble(), lift.getDouble("minzoom"), 0.0)
            assertEquals("poi-tier1 goes on", 13.0, lift.getDouble("maxzoom"), 0.0)
            val big = PoiTiles.BIG_LIFTS.joinToString(",") { "\"$it\"" }
            assertEquals("""["all",["==",["get","kind"],"lift"],["any",["all",["in",["to-string",["get","lift_kind"]],["literal",[$big]]],["!=",["get","lift_summer"],0]],""" +
                """["all",["==",["to-string",["get","lift_kind"]],"chair"],["==",["get","lift_summer"],1]]]]""", lift.get("filter").toString().replace(" ", ""))
            for (l in layers.filter { it !== lift && "lift" in strings(it.opt("filter")) })
                assertTrue("$style: ${l.getString("id")}", l.get("filter").toString().replace(" ", "").contains(
                    """["!",["in",["to-string",["get","${PoiTiles.LIFT_KIND}"]],["literal",[${PoiTiles.LIFTS_WITHOUT_SIGN.joinToString(",") { "\"$it\"" }}]]]]"""))
            for (k in kinds) {
                val from = layers.filter { it !== lift && k in strings(it.opt("filter")) }.minOfOrNull { it.optDouble("minzoom", 0.0) } ?: continue
                assertEquals("$style: $k", if (k == "train") 10.0 else 13.0, from, 0.0)
            }
        }
        for (k in kinds) assertEquals(k, if (k == "train") 10 else 13, PoiTiles.minZoom(k))
        assertEquals("tiles of an older version are written again once", 6, PoiTiles.VERSION)
    }

    /**
     * The density limit ([PoiDensity]) knows the zoom each limited kind is drawn from, and every POI layer drawing a
     * limited kind hides a feature below its "dz".
     */
    @Test fun densityLimitMatchesTheStyle() {
        val layers = f2.getJSONArray("layers").let { a -> (0 until a.length()).map { a.getJSONObject(it) } }
            .filter { it.optString("id").startsWith(POI_LAYER_PREFIX) }
        for ((kind, zoom) in PoiDensity.KINDS) {
            val drawing = layers.filter { kind in strings(it.opt("filter")) }
            assertTrue("$kind is drawn", drawing.isNotEmpty())
            assertEquals(kind, zoom.toDouble(), drawing.minOf { it.optDouble("minzoom", 0.0) }, 0.0)
            for (l in drawing) assertTrue("${l.getString("id")}: hides $kind below its dz",
                l.get("filter").toString().replace(" ", "").contains("""[">=",["zoom"],["to-number",["get","${PoiDensity.PROP}"],0]]"""))
        }
    }

    /**
     * [PoiSpread] knows the style: the kinds in the placement order, the icon size it reckons with, and every icon layer of
     * a kind that is on the map by default moves its icon by the tiles' shifts.
     */
    @Test fun spreadMatchesTheStyle() {
        val layers = f2.getJSONArray("layers").let { a -> (0 until a.length()).map { a.getJSONObject(it) } }
            .filter { it.optString("id").startsWith(POI_LAYER_PREFIX) }
        val tier1 = layers.first { it.getString("id") == "poi-tier1" }.getJSONObject("layout")
        val order = kinds.filter { it !in PoiKinds.defaultHidden }.sortedBy { k ->
            // ["match", ["get","kind"], "train", 0, "hut", 1, …] inside the sort key
            Regex("\"$k\",(\\d+)").find(tier1.get("symbol-sort-key").toString().replace(" ", ""))!!.groupValues[1].toInt()
        }
        assertEquals(order, PoiSpread.ORDER)
        val size = tier1.getJSONArray("icon-size") // interpolate, linear, zoom, z, size, z, size …
        val stops = (3 until size.length() step 2).map { size.getDouble(it) to size.getDouble(it + 1) }
        for ((i, s) in PoiSpread.SIZE.withIndex()) {
            val z = PoiSpread.MIN_ZOOM + i.toDouble()
            val (a, b) = stops.zipWithNext().first { (a, b) -> z >= a.first && z < b.first }
            val drawn = a.second + (z - a.first) / (b.first - a.first) * (b.second - a.second)
            assertEquals("icon size at $z", drawn, s, 1e-9)
            assertEquals(drawn, PoiSpread.onScreen(z) { 1 }.first, 1e-9)
        }
        for (l in layers.filter { !it.getString("id").endsWith("-named") && it.getString("id") !in setOf("poi-station", "poi-lift") }) {
            val offset = l.getJSONObject("layout").get("icon-offset").toString().replace(" ", "")
            for (z in PoiSpread.MIN_ZOOM..PoiSpread.MAX_ZOOM) for (p in listOf(PoiSpread.xProp(z), PoiSpread.yProp(z)))
                assertTrue("${l.getString("id")} $p", offset.contains("""["get","$p"]"""))
            assertTrue(offset.contains("[-${PoiSpread.MAX_SHIFT},-${PoiSpread.MAX_SHIFT}]") && offset.contains("[${PoiSpread.MAX_SHIFT},${PoiSpread.MAX_SHIFT}]"))
        }
    }

    @Test fun styleUsesThePoiTilesWithTheGeoJsonAsStandIn() {
        val src = f2.getJSONObject("sources").getJSONObject("pois")
        assertEquals("vector", src.getString("type"))
        assertEquals("pmtiles://file://{DATA_DIR}/${PoiTiles.FILE}", src.getString("url"))
        val alt = f2.getJSONObject("metadata").getJSONObject("onpath:fallback-sources").getJSONObject("pois")
        assertEquals("geojson", alt.getString("type"))
        assertEquals("file://{DATA_DIR}/${CellStore.POIS}", alt.getString("data"))
    }
}
