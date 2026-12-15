package com.onpath.app.map

import org.maplibre.android.style.expressions.Expression
import org.maplibre.android.style.layers.LineLayer
import org.maplibre.android.style.layers.Property
import org.maplibre.android.style.layers.PropertyFactory as PF

/** Applies a core [RouteLayers.LineSpec] as a MapLibre line layer: the look is in the spec, this only translates it. */
fun RouteLayers.LineSpec.toLayer(): LineLayer {
    val layer = LineLayer(id, source)
    when (legs) {
        RouteLayers.Legs.ALL -> {}
        RouteLayers.Legs.ROUTED -> layer.setFilter(Expression.eq(Expression.get("straight"), Expression.literal(false)))
        RouteLayers.Legs.STRAIGHT -> layer.setFilter(Expression.eq(Expression.get("straight"), Expression.literal(true)))
    }
    val fromFeature = colorFromFeature
    val props = mutableListOf(
        fromFeature?.let { PF.lineColor(Expression.toColor(Expression.get(it))) } ?: PF.lineColor(color),
        PF.lineWidth(width),
    )
    dash?.let { props += PF.lineDasharray(it.toTypedArray()) }
    if (roundJoin) props += PF.lineJoin(Property.LINE_JOIN_ROUND)
    opacity?.let { props += PF.lineOpacity(it) }
    if (roundCap) props += PF.lineCap(Property.LINE_CAP_ROUND)
    return layer.withProperties(*props.toTypedArray())
}
