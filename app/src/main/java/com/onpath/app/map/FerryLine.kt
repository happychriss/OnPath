package com.onpath.app.map

import com.onpath.app.domain.RouteWarnings
import com.onpath.app.routing.GeoPoint
import org.maplibre.android.style.layers.Layer
import org.maplibre.android.style.sources.GeoJsonSource
import org.maplibre.geojson.Feature
import org.maplibre.geojson.FeatureCollection
import org.maplibre.geojson.LineString
import org.maplibre.geojson.Point

/**
 * The planned route's ferry crossings drawn as a ferry (captain; the planner's 'planned-ferry' alike): over the
 * route and its arrows a white band hides the route there, the ferry blue of the way bars (BreakdownRules "ferry") dashed
 * on it. The pieces come from [RouteWarnings.ferryLines] – the amber "Ferry … – check times" line's own rule.
 */
object FerryLine {
    const val SRC = RouteLayers.FERRY_SOURCE
    const val COLOR = RouteLayers.FERRY_COLOR
    val LAYERS = listOf("$SRC-casing", SRC)

    /** Its source and two layers, added with [add] (MapController's addBelowPosition: under the position dot). */
    fun addTo(style: org.maplibre.android.maps.Style, add: (Layer) -> Unit) {
        style.addSource(GeoJsonSource(SRC))
        for (spec in RouteLayers.ferry) add(spec.toLayer())
    }

    /** The ferry pieces of the route's [legs] on [src]; none without a route. */
    fun draw(src: GeoJsonSource?, legs: List<List<GeoPoint>>?) {
        src ?: return
        val lines = legs.orEmpty().flatMap { RouteWarnings.ferryLines(it) }.filter { it.size >= 2 }
        src.setGeoJson(FeatureCollection.fromFeatures(lines.map { l ->
            Feature.fromGeometry(LineString.fromLngLats(l.map { Point.fromLngLat(it.lon, it.lat) }))
        }))
    }
}
