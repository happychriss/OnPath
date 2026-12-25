package com.onpath.app.search

import com.onpath.app.debug.Problems

/**
 * OnPath's own place search first, [next] (Photon) behind it (owner 2026-12-25): the own one covers Europe and is on trial in
 * „OnPath Test“ only ([OnlineServices.main] without its address = Photon alone). It answers in Photon's form with one
 * request instead of three. [next] is asked by itself when the own one fails, finds nothing or has no row that fits every
 * typed word ([Place.exact]); then both answers count, the ranking decides ([OnlineRanking]). Fails only when [next] fails and the own one
 * brought nothing.
 */
class OwnSearchFirst(private val own: SearchProvider, private val next: SearchProvider) : SearchProvider {
    override val attribution get() = next.attribution

    override fun search(query: String, lat: Double, lon: Double, limit: Int): List<Place> {
        val mine = try { own.search(query, lat, lon, limit) } catch (e: Exception) {
            Problems.info("search", "OnPath's own search failed; Photon asked instead", e); emptyList()
        }
        if (mine.any { SearchRanking.fullMatch(it, query) }) return mine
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

/** The own search's request: Photon's normal one ([PhotonProvider.urlOf] – the position on the ~3 km grid, the app's language), alone. */
class OwnSearchProvider(private val userAgent: String, private val baseUrl: String, private val timeoutMs: Int = TIMEOUT_MS) : SearchProvider {
    override val attribution = "OnPath · © OpenStreetMap"

    override fun search(query: String, lat: Double, lon: Double, limit: Int): List<Place> =
        PhotonProvider(userAgent, baseUrl, timeoutMs).searchAgain(query, lat, lon, limit)

    companion object {
        /** Shorter than Photon's: a slow own search must not hold Photon back for long. */
        const val TIMEOUT_MS = 2_500
    }
}
