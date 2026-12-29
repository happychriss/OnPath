package com.onpath.app.map

import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import com.onpath.app.debug.Problems
import com.onpath.app.routing.GeoPoint
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.Style
import org.maplibre.android.style.expressions.Expression
import org.maplibre.android.style.layers.PropertyFactory
import org.maplibre.android.style.sources.GeoJsonSource
import org.maplibre.android.style.sources.VectorSource
import org.maplibre.geojson.Feature
import org.maplibre.geojson.FeatureCollection
import org.maplibre.geojson.LineString
import org.maplibre.geojson.MultiLineString
import org.maplibre.geojson.Point
import java.util.concurrent.Executors

/**
 * Keeps the hidden lines the path names stand on ([NameLines]) for the map on screen: read from the loaded tiles when the map
 * rests, made in the background, put into the style's source [SOURCE]. From the first lines on the "-up" layers draw the names and
 * the layers on the tiles are hidden; without lines (an error, an older map package) those go on drawing them as before.
 */
class NameLineLayer(private val style: Style) {
    private val main = Handler(Looper.getMainLooper())
    private var shown = 0L
    private var asked = 0
    private val turn = Turn()
    private var hidden = false
    private var failed = false

    /**
     * When a frame reads the lines again: every [FRAME_MS] while the map follows a position (it may never rest then), not while a
     * finger moves it or it glides on (the read waits for the map's drawing, a hitch), and at the first full frame after that.
     */
    class Turn {
        private var lookedAt = 0L
        private var byFinger = false

        fun fingerMoves() { byFinger = true }
        fun cameraRests() { if (byFinger) lookedAt = 0L; byFinger = false }
        fun looked(nowMs: Long) { lookedAt = nowMs }
        fun wants(nowMs: Long): Boolean = !byFinger && nowMs - lookedAt >= FRAME_MS
    }

    fun fingerMoves() = turn.fingerMoves()
    fun cameraRests() = turn.cameraRests()

    /** A frame with everything loaded. */
    fun frame(map: MapLibreMap) {
        if (turn.wants(SystemClock.uptimeMillis())) update(map)
    }

    /**
     * The map rests with its tiles loaded. Cheap when nothing changed (the same tiles at the same zoom). Not when the camera
     * stops: the map still draws then, and reading its tiles waited 100-175 ms for that (emulator 2026-12-27; at rest 0-4 ms).
     */
    fun update(map: MapLibreMap) {
        turn.looked(SystemClock.uptimeMillis())
        if (failed || !style.isFullyLoaded || map.cameraPosition.zoom < NameLines.MIN_ZOOM) return
        try {
            val zoom = Math.round(map.cameraPosition.zoom * ZOOM_STEPS) / ZOOM_STEPS
            val src = style.getSourceAs<GeoJsonSource>(SOURCE) ?: return
            val tiles = style.getSourceAs<VectorSource>(TILES) ?: return // format 1: names from a file, drawn as before
            val names = tiles.querySourceFeatures(arrayOf(TILE_LAYER), Expression.eq(Expression.get("t"), Expression.literal("n")))
            if (names.isEmpty()) return // tiles still loading, or no named path here: the lines of before stay
            val lines = HashMap<String, Pair<Feature, List<Point>>>()
            for (f in names) for (l in linesOf(f)) if (l.size > 1) lines["${f.getStringProperty("name")}|${l.first()}|${l.last()}|${l.size}"] = f to l
            val key = lines.keys.fold(java.lang.Double.doubleToLongBits(zoom)) { a, s -> a + s.hashCode() * 31L }
            if (key == shown) return
            shown = key
            val n = ++asked
            worker.execute {
                val made = try { FeatureCollection.fromFeatures(lines.values.flatMap { (f, l) -> lifted(f, l, zoom) }) } catch (e: Exception) {
                    Problems.warn("map", "Path names stay on the path: their lines could not be made", e); null
                }
                main.post { if (made == null) failed = true else if (n == asked) put(src, made) }
            }
        } catch (e: Exception) {
            failed = true // until the next style load
            Problems.warn("map", "Path names stay on the path: the map's names could not be read", e)
        }
    }

    private fun put(src: GeoJsonSource, made: FeatureCollection) {
        try {
            if (!style.isFullyLoaded) return
            src.setGeoJson(made)
            if (hidden) return
            hidden = true
            for (l in style.layers) if (l.id.startsWith(LAYERS) && !l.id.endsWith(UP)) l.setProperties(PropertyFactory.visibility("none"))
        } catch (e: Exception) { Problems.warn("map", "Path names not moved above the path", e) }
    }

    private fun linesOf(f: Feature): List<List<Point>> = when (val g = f.geometry()) {
        is LineString -> listOf(g.coordinates())
        is MultiLineString -> g.coordinates()
        else -> emptyList()
    }

    private fun lifted(f: Feature, line: List<Point>, zoom: Double): List<Feature> =
        NameLines.lifted(line.map { GeoPoint(it.latitude(), it.longitude()) }, zoom).map { l ->
            Feature.fromGeometry(LineString.fromLngLats(l.map { Point.fromLngLat(it.lon, it.lat) }), f.properties())
        }

    companion object {
        /** tools/style_trail_names.py UP_SOURCE, UP. */
        const val SOURCE = "trail-name-lines"
        const val UP = "-up"
        const val LAYERS = "trail-name-"
        private const val TILES = "overlays"
        private const val TILE_LAYER = "trailnames"
        /** The lines are made again from this zoom difference on: 1/20 = 3 %, less than half a dp. */
        private const val ZOOM_STEPS = 20.0
        private const val FRAME_MS = 2_000L
        private val worker = Executors.newSingleThreadExecutor { r -> Thread(r, "name-lines").apply { isDaemon = true } }
    }
}
