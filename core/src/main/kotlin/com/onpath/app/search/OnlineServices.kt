package com.onpath.app.search

/**
 * Which services answer the online search – the ONE place, for the app and the planner: the main one while typing, the
 * stand-in only when asked for (the search key, „Weiter online suchen“). A change of service is made here; the hosts are
 * also named in the planner's `_headers` (connect-src) and in the privacy texts.
 */
object OnlineServices {
    /** [ownUrl]: the address of OnPath's own search, asked before Photon ([OwnSearchFirst]) – „OnPath Test“ only; null = Photon alone. [near]: where the user is and looks. */
    fun main(userAgent: String, ownUrl: String? = null, near: () -> List<Pair<Double, Double>> = { emptyList() }): SearchProvider = PhotonProvider(userAgent).let { photon ->
        if (ownUrl == null) photon else OwnSearchFirst(OwnSearchProvider(userAgent, ownUrl), photon, near)
    }
    fun standIn(userAgent: String): SearchProvider = NominatimProvider(userAgent)

    // The planner's page fetches by itself: the same requests, and the same reading of their answers.

    /** The main service's requests, in the order [mainAnswer] takes the answers. */
    fun mainRequests(query: String, lat: Double, lon: Double): List<String> = PhotonProvider.requests(query, lat, lon)

    /** The places in the main service's answers ("" = that request failed); null = the service did not answer. */
    fun mainAnswer(query: String, answers: List<String>): List<Place>? {
        fun read(i: Int) = answers.getOrNull(i)?.takeIf { it.isNotBlank() }?.let { PhotonParser.parse(it) }
        return PhotonProvider.merged(query, read(0), read(1), read(2).orEmpty())
    }

    fun standInRequest(query: String, lat: Double, lon: Double): String = NominatimProvider.urlOf(NominatimProvider.BASE_URL, query, lat, lon)
    fun standInAnswer(json: String): List<Place> = NominatimParser.parse(json)
}
