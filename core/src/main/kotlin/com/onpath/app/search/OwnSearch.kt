package com.onpath.app.search

import com.onpath.app.debug.Problems
import java.util.Locale

/**
 * OnPath's own place search first, [next] (Photon) behind it (owner 2026-12-25): the own one covers Europe and is on trial in
 * „OnPath Test“ only ([OnlineServices.main] without its address = Photon alone). It answers in Photon's form with one
 * request instead of three. [next] is asked by itself when the own one fails, finds nothing or has no row that fits every
 * typed word ([Place.exact]); then both answers count, the ranking decides ([OnlineRanking]). With the search's centre or
 * one of [near] (where the user is and what the map shows) outside Europe both are always asked ([OwnSearchArea]): the place
 * meant there is not in the own one, a namesake in Europe may be. [near] is only looked at here, never sent. Fails only when
 * [next] fails and the own one brought nothing.
 */
class OwnSearchFirst(
    private val own: SearchProvider,
    private val next: SearchProvider,
    private val near: () -> List<Pair<Double, Double>> = { emptyList() },
) : SearchProvider {
    override val attribution get() = next.attribution
    override val sendsPosition get() = own.sendsPosition

    override fun search(query: String, lat: Double, lon: Double, limit: Int): List<Place> {
        val mine = try { own.search(query, lat, lon, limit) } catch (e: Exception) {
            Problems.info("search", "OnPath's own search failed; Photon asked instead", e); emptyList()
        }
        val inEurope = (near() + (lat to lon)).all { OwnSearchArea.contains(it.first, it.second) }
        if (inEurope && mine.any { SearchRanking.fullMatch(it, query) }) return mine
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

    override fun search(query: String, lat: Double, lon: Double, limit: Int): List<Place> =
        PhotonProvider.fetch(urlOf(baseUrl, query, lat, lon, limit), userAgent, timeoutMs)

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
 * Where the own search may answer alone: Europe, drawn roughly and rather too small – outside it Photon is only asked as well.
 * A box from the Azores to Moscow without North Africa, the Levant and Greenland; the Canaries and Madeira lie outside.
 */
object OwnSearchArea {
    fun contains(lat: Double, lon: Double): Boolean = lat in 34.0..72.0 && lon in -32.0..40.0 && when {
        lon < -10.0 -> lat < 67.5 // Greenland's coast; Iceland and the Azores are in
        lon < -1.0 -> lat > 35.97 // Morocco; Tarifa is in
        lon < 11.6 -> lat > 37.6 // Algeria, Tunisia; Sicily lies east of it
        lon > 35.0 -> lat > 37.0 // Syria, Lebanon; Cyprus is in
        else -> true
    }
}
