package com.onpath.app.map

import com.onpath.app.domain.RouteWarnings
import com.onpath.app.routing.GeoPoint
import org.maplibre.android.style.layers.Layer
import org.maplibre.android.style.layers.LineLayer
import org.maplibre.android.style.layers.Property
import org.maplibre.android.style.layers.PropertyFactory as PF
import org.maplibre.android.style.sources.GeoJsonSource
import org.maplibre.geojson.Feature
import org.maplibre.geojson.FeatureCollection
import org.maplibre.geojson.LineString
import org.maplibre.geojson.Point

/**
 * The planned route's ferry crossings drawn as a ferry (captain 2026-12-08; the planner's 'planned-ferry' alike): over the
 * route and its arrows a white band hides the route there, the ferry blue of the way bars (BreakdownRules "ferry") dashed
 * on it. The pieces come from [RouteWarnings.ferryLines] – the amber "Ferry … – check times" line's own rule.
 */
object FerryLine {
    const val SRC = "planned-ferry"
    const val COLOR = "#2F86C9"
    val LAYERS = listOf("$SRC-casing", SRC)

    /** Its source and two layers, added with [add] (MapController's addBelowPosition: under the position dot). */
    fun addTo(style: org.maplibre.android.maps.Style, add: (Layer) -> Unit) {
        style.addSource(GeoJsonSource(SRC))
        add(LineLayer("$SRC-casing", SRC).withProperties(
            PF.lineColor("#FFFFFF"), PF.lineWidth(RouteLook.CASING_DP),
            PF.lineJoin(Property.LINE_JOIN_ROUND), PF.lineCap(Property.LINE_CAP_ROUND),
        ))
        add(LineLayer(SRC, SRC).withProperties(
            PF.lineColor(COLOR), PF.lineWidth(RouteLook.LINE_DP), PF.lineDasharray(arrayOf(1.2f, 0.8f)),
            PF.lineJoin(Property.LINE_JOIN_ROUND),
        ))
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
