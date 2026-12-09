package com.onpath.app.navigation

import java.io.File

/**
 * Where the voice gets a way's name (captain 2026-12-09, debug switch „Straßennamen ansagen“): "rechts in die
 * Laurinstraße". STUB – the red tests come first.
 */
fun interface StreetNameSource {
    /** The name of the way at [lat] / [lon] running along [bearingDeg] (either direction); null = none or not sure. */
    fun nameAt(lat: Double, lon: Double, bearingDeg: Double): String?
}

object StreetNames {
    /** One named line of the base map (transportation_name), points as (lat, lon). */
    class Line(val name: String, val lat: DoubleArray, val lon: DoubleArray)

    /** The name the voice may say for a base-map feature's [tags] in the app language [lang]; null = none. */
    fun pick(tags: Map<String, Any?>, lang: String): String? = null

    /** The name of the line that runs along [bearingDeg] right at [lat] / [lon]; null = none or two different ones. */
    fun best(lines: List<Line>, lat: Double, lon: Double, bearingDeg: Double): String? = null

    /** The named lines of one MVT tile's layer "transportation_name" (decompressed bytes) in [lang]. */
    fun decode(tile: ByteArray, z: Int, x: Int, y: Int, lang: String): List<Line> = emptyList()
}

/** [StreetNameSource] over the base map's z14 tiles ([file]: the current base.pmtiles, may change between calls). */
class TileStreetNames(private val file: () -> File?, private val lang: () -> String) : StreetNameSource {
    override fun nameAt(lat: Double, lon: Double, bearingDeg: Double): String? = null
}
