package com.onpath.app.map

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import org.maplibre.android.maps.Style
import org.maplibre.android.style.expressions.Expression
import org.maplibre.android.style.layers.Layer
import org.maplibre.android.style.layers.LineLayer
import org.maplibre.android.style.layers.Property
import org.maplibre.android.style.layers.SymbolLayer
import org.maplibre.android.style.sources.GeoJsonSource
import org.maplibre.geojson.Feature
import org.maplibre.geojson.FeatureCollection
import org.maplibre.geojson.LineString
import org.maplibre.geojson.Point
import org.maplibre.android.style.layers.PropertyFactory as PF

/**
 * How the next turn's arrow ([TurnArrow]) is drawn on the map: white and wider than the route, with an edge in
 * the route's blue ([RouteLayers.ROUTE_COLOR], Chriss 2026-12-27). One piece of the route per zoom step; the filter shows the one that fits the zoom.
 */
object TurnArrowLayer {
    const val SRC = "nav-turn"
    /** The head's layer, on top of the body. */
    const val HEAD = "nav-turn-arrow"
    /** Bottom to top. */
    val LAYERS = listOf("$HEAD-edge", "$HEAD-body", HEAD, "$HEAD-back")

    private const val IMG = "nav-turn-arrow"
    internal const val EDGE_COLOR = RouteLayers.ROUTE_COLOR
    private const val BODY_DP = 9f
    private const val EDGE_DP = 2.5f

    fun features(arrow: TurnArrow?): FeatureCollection = FeatureCollection.fromFeatures(when {
        arrow == null -> emptyList()
        arrow.turnRound -> listOf(Feature.fromGeometry(Point.fromLngLat(arrow.at.lon, arrow.at.lat)).apply { addStringProperty("part", "back") })
        else -> arrow.pieces.flatMap { p ->
            val end = p.line.last()
            listOf(
                Feature.fromGeometry(LineString.fromLngLats(p.line.map { Point.fromLngLat(it.lon, it.lat) })).apply { addStringProperty("part", "body") },
                Feature.fromGeometry(Point.fromLngLat(end.lon, end.lat)).apply { addStringProperty("part", "head"); addNumberProperty("rot", p.bearing) },
            ).onEach { it.addNumberProperty("z0", p.minZoom); it.addNumberProperty("z1", p.maxZoom) }
        }
    })

    /** Source and layers; [uTurnImage] is the sign for a turn round, [put] places a layer under the position. */
    fun add(style: Style, context: Context, uTurnImage: String, put: (Layer) -> Unit) {
        style.addImage(IMG, head(context))
        style.addSource(GeoJsonSource(SRC))
        fun part(name: String) = Expression.eq(Expression.get("part"), Expression.literal(name))
        fun shown(name: String) = Expression.all(part(name), Expression.gte(Expression.zoom(), Expression.get("z0")),
            Expression.lt(Expression.zoom(), Expression.get("z1")))
        for ((id, color, width) in listOf(Triple("$HEAD-edge", EDGE_COLOR, BODY_DP + 2 * EDGE_DP), Triple("$HEAD-body", "#FFFFFF", BODY_DP)))
            put(LineLayer(id, SRC).withProperties(PF.lineColor(color), PF.lineWidth(width),
                PF.lineJoin(Property.LINE_JOIN_ROUND), PF.lineCap(Property.LINE_CAP_ROUND)).withFilter(shown("body")))
        put(SymbolLayer(HEAD, SRC).withProperties(
            PF.iconImage(IMG),
            PF.iconRotate(Expression.get("rot")),
            PF.iconRotationAlignment(Property.ICON_ROTATION_ALIGNMENT_MAP),
            PF.iconPitchAlignment(Property.ICON_PITCH_ALIGNMENT_MAP),
            PF.iconAllowOverlap(true), PF.iconIgnorePlacement(true),
        ).withFilter(shown("head")))
        put(SymbolLayer("$HEAD-back", SRC).withProperties(
            PF.iconImage(uTurnImage), PF.iconAnchor(Property.ICON_ANCHOR_BOTTOM), PF.iconOffset(arrayOf(0f, -6f)),
            PF.iconAllowOverlap(true), PF.iconIgnorePlacement(true),
        ).withFilter(part("back")))
    }

    /**
     * The arrow's head pointing up (north), rotated by the layer: white with the blue edge of its body. The
     * middle of the picture is the end of the body; the white runs over the body's edge there, so both are one shape.
     */
    private fun head(context: Context): Bitmap {
        val dm = context.resources.displayMetrics
        val px = (56 * dm.density).toInt()
        val bmp = Bitmap.createBitmap(px, px, Bitmap.Config.ARGB_8888)
        bmp.density = dm.densityDpi
        val c = Canvas(bmp)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        val m = px / 2f; val u = px / 56f
        val head = android.graphics.Path().apply {
            moveTo(m, m - 19 * u); lineTo(m + 13 * u, m + 1 * u); lineTo(m - 13 * u, m + 1 * u); close()
        }
        p.strokeJoin = Paint.Join.ROUND
        p.color = android.graphics.Color.parseColor(EDGE_COLOR)
        p.style = Paint.Style.FILL_AND_STROKE; p.strokeWidth = (3 + 2 * EDGE_DP) * u
        c.drawPath(head, p)
        p.color = android.graphics.Color.WHITE
        p.strokeWidth = 3 * u
        c.drawPath(head, p)
        p.style = Paint.Style.FILL
        c.drawRect(m - BODY_DP / 2 * u, m, m + BODY_DP / 2 * u, m + 6 * u, p)
        return bmp
    }
}
