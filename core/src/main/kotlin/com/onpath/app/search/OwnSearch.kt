package com.onpath.app.search

import com.google.gson.JsonParser
import com.onpath.app.debug.Problems
import java.util.Locale

/**
 * OnPath's own place search first, [next] (Photon) behind it (owner 2026-12-25): the own one is on trial in „OnPath Test“
 * only ([OnlineServices.main] without its address = Photon alone). It answers in Photon's form with one request instead of
 * three. [next] is asked by itself when the own one fails, finds nothing or has no row that fits every typed word
 * ([Place.exact]); then both answers count, the ranking decides ([OnlineRanking]). The own one stands alone only where it
 * says itself that it knows this kind of place ([OwnSearchCoverage]): around the search's centre and every one of [near]
 * (where the user is and what the map shows) – elsewhere the place meant may be missing there. [near] is only looked at
 * here, never sent. Fails only when [next] fails and the own one brought nothing.
 */
class OwnSearchFirst(
    private val own: OwnSearchProvider,
    private val next: SearchProvider,
    private val near: () -> List<Pair<Double, Double>> = { emptyList() },
) : SearchProvider {
    override val attribution get() = next.attribution
    override val sendsPosition get() = own.sendsPosition

    override fun search(query: String, lat: Double, lon: Double, limit: Int): List<Place> {
        val (mine, coverage) = try { own.answer(query, lat, lon, limit) } catch (e: Exception) {
            Problems.info("search", "OnPath's own search failed; Photon asked instead", e); OwnSearchProvider.Answer(emptyList(), OwnSearchCoverage.NONE)
        }
        val around = near() + (lat to lon)
        if (mine.any { m -> SearchRanking.fullMatch(m, query) && around.all { coverage.knows(m.kind, it.first, it.second) } }) return mine
        val more = try { next.search(query, lat, lon, limit) } catch (e: Exception) {
            if (mine.isEmpty()) throw e
            Problems.info("search", "Photon failed too; shown with the own search's rows that fit in part", e)
            return mine
        }
        return more + mine.filter { m -> more.none { it.id == m.id || SearchMerge.samePlace(it, m) } }
    }

    /** Once more after both failed at once: the own search had its turn. */
    override fun searchAgain(query: String, lat: Double, lon: Double, limit: Int): List<Place> = next.searchAgain(query, lat, lon, limit)
}

/** The own search's request: Photon's normal one ([PhotonProvider.urlOf]) with the rough position ([coarse]) – our server, the only one that gets it. */
class OwnSearchProvider(private val userAgent: String, private val baseUrl: String, private val timeoutMs: Int = TIMEOUT_MS) : SearchProvider {
    override val attribution = "OnPath · © OpenStreetMap"
    override val sendsPosition get() = true

    /** The rows, and what the service knows itself – said in every answer, so that a new region needs no new app. */
    data class Answer(val places: List<Place>, val coverage: OwnSearchCoverage)

    fun answer(query: String, lat: Double, lon: Double, limit: Int): Answer =
        PhotonProvider.fetchText(urlOf(baseUrl, query, lat, lon, limit), userAgent, timeoutMs).let { Answer(PhotonParser.parse(it), OwnSearchCoverage.parse(it)) }

    override fun search(query: String, lat: Double, lon: Double, limit: Int): List<Place> = answer(query, lat, lon, limit).places

    companion object {
        /** Shorter than Photon's: a slow own search must not hold Photon back for long. */
        const val TIMEOUT_MS = 2_500

        fun urlOf(base: String, query: String, lat: Double, lon: Double, limit: Int = PhotonProvider.LIMIT): String =
            PhotonProvider.urlOf(base, query, limit) + "&lat=${coarse(lat)}&lon=${coarse(lon)}"

        /**
         * A coordinate on a grid of [GRID_DEG] (0.03°, owner) for the request, written with 2 decimals; "46.68".
         * A grid cell is 0.03° × 0.03° ≈ 11.1 km² × cos(latitude): at least 3 km² up to about 74.4° (35°–71° N: 9.1–3.6 km²).
         */
        fun coarse(v: Double): String = String.format(Locale.ROOT, "%.2f", Math.round(v / GRID_DEG) * GRID_DEG)

        /** The search request's position grid in degrees (≈ 3.3 km north–south). */
        const val GRID_DEG = 0.03
    }
}

/**
 * Where the own search may answer alone, as its answer says it: `"coverage":[{"kinds":["place","peak"],"boxes":[[west,south,east,north],…]}]`.
 * The kinds: "place" (towns, villages), "peak" (peaks, huts), "address" (streets, houses), "poi" (all others). Not said or unreadable = nowhere,
 * Photon is asked as well.
 */
class OwnSearchCoverage private constructor(private val regions: List<Region>) {
    private class Region(val kinds: Set<String>, val boxes: List<List<Double>>)

    /** Does the service know the places of [kind] ([Place.kind]) around this point? */
    fun knows(kind: String, lat: Double, lon: Double): Boolean {
        val group = when (kind) { "place" -> "place"; "peak", "hut" -> "peak"; "street", "address" -> "address"; else -> "poi" }
        return regions.any { r -> group in r.kinds && r.boxes.any { (west, south, east, north) -> lat in south..north && lon in west..east } }
    }

    companion object {
        val NONE = OwnSearchCoverage(emptyList())

        fun parse(answer: String): OwnSearchCoverage = try {
            OwnSearchCoverage(JsonParser.parseString(answer).asJsonObject.getAsJsonArray("coverage")?.map { it.asJsonObject }?.map { r ->
                Region(r.getAsJsonArray("kinds").map { it.asString }.toSet(), r.getAsJsonArray("boxes").map { box -> box.asJsonArray.map { it.asDouble }.also { require(it.size == 4) } })
            }.orEmpty())
        } catch (e: RuntimeException) {
            Problems.warn("search", "What OnPath's own search covers is unreadable; Photon asked as well", e); NONE
        }
    }
}
