package com.onpath.app.search

import com.onpath.app.data.Geo
import com.onpath.app.net.Http
import com.onpath.app.net.HttpRequest
import java.net.URLEncoder
import java.util.Locale

/**
 * OnPath's own place search – the only one the app and the planner ask (owner 2026-12-27: no other service gets a search).
 * It gets the text, the language and the rough position ([coarseLat], [coarseLon]). Its answer also says which regions it
 * knows well („coverage“); nothing is decided by that here. The planner's page sends the same request by itself ([query]).
 */
class OwnSearchProvider(private val userAgent: String, private val baseUrl: String, private val timeoutMs: Int = TIMEOUT_MS) : SearchProvider {
    override fun search(query: String, lat: Double, lon: Double): List<Place> {
        val r = Http.request(HttpRequest(urlOf(baseUrl, query, lat, lon), headers = mapOf("User-Agent" to userAgent, "Accept" to "application/json"), timeoutMs = timeoutMs))
        if (r.code != 200) throw java.io.IOException("HTTP ${r.code}")
        return SearchAnswerParser.parse(r.text())
    }

    companion object {
        const val TIMEOUT_MS = 6_000

        /** Rows asked for: enough that the list keeps ten after the ranking. */
        const val LIMIT = 20

        fun urlOf(base: String, query: String, lat: Double, lon: Double): String = "$base?${query(query, lat, lon)}"

        /** The request's parameters: the text, the number of rows, the language of the names (the app's / planner's own), the rough position. */
        fun query(query: String, lat: Double, lon: Double, lang: String = com.onpath.strings.Txt.language()): String =
            "q=${URLEncoder.encode(query.trim(), "UTF-8")}&limit=$LIMIT&lang=$lang&lat=${coarseLat(lat)}&lon=${coarseLon(lat, lon)}"

        /**
         * The latitude for the request: the middle of its band of [GRID_DEG] (0.03° ≈ 3.3 km, owner), written with 2 decimals; "46.68".
         * With [coarseLon] every place of a cell sends the same value, and every cell is at least 3 × 3 km – what the first
         * start promises (maps_first_why_sent). Two places on both sides of a cell's border send two values, however near.
         */
        fun coarseLat(lat: Double): String = twoDecimals(band(lat))

        /**
         * The longitude for the request: the band of [lat] is cut into equal cells all around the earth, as many as fit with
         * [CELL_KM] at the band's edge towards the pole (its narrowest) – about 0.04° at 50° N, 0.03° at the equator. A whole number
         * of them, so none is cut short at the date line (180° and -180° are one place). At the pole one cell is left.
         */
        fun coarseLon(lat: Double, lon: Double): String {
            val narrowest = (kotlin.math.abs(band(lat)) + GRID_DEG / 2).coerceAtMost(90.0)
            val cells = (360 * Geo.mPerDegLon(narrowest) / (CELL_KM * 1000)).toLong().coerceAtLeast(1)
            val step = 360.0 / cells
            val v = Math.floorMod(Math.round(lon / step), cells) * step
            return twoDecimals(if (v >= 180) v - 360 else v)
        }

        private fun band(lat: Double): Double = Math.round(lat / GRID_DEG) * GRID_DEG
        private fun twoDecimals(v: Double): String = String.format(Locale.ROOT, "%.2f", v)

        /** A cell's least width east–west in km. */
        const val CELL_KM = 3.0

        /** A cell's height in degrees of latitude (≈ 3.3 km). */
        const val GRID_DEG = 0.03
    }
}
