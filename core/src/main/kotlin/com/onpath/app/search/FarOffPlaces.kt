package com.onpath.app.search

/** Small places on other continents in the result list ([SearchRanking.goalsFirst]; pure, unit-tested). */
object FarOffPlaces {
    /**
     * A small place on another continent goes behind what the maps on the phone have in reach with every typed word („ola“ on Sal:
     * the bar „Óla Brazil“ 700 m away before Ola in Russia; Chriss 2026-12-30). Its size alone does not tell: Ola has 6 347 people,
     * Zermatt 6 629, and Zermatt stays before a restaurant „Zermatt“ in Hilden. A near row from online lifts nothing: it may come
     * later, and rows do not move under the finger (captain). Countries, regions and islands are no such place.
     */
    fun behindNear(list: List<SearchHit>, query: String?): List<SearchHit> {
        if (SearchText.normalize(query).isEmpty()) return list
        val last = list.indexOfLast { it.distanceM <= IN_REACH_M && it.tier >= 2 && !it.part && it.place.source != Place.Source.ONLINE }
        if (last < 0) return list
        val (farOff, others) = list.take(last + 1).partition {
            it.distanceM > FAR_OFF_M && it.people < KNOWN_PEOPLE && it.place.sub != "city" &&
                (SearchMerge.isTown(it.place) || it.place.kind == "place" && it.place.sub == "hamlet")
        }
        return if (farOff.isEmpty()) list else others + farOff + list.drop(last + 1)
    }

    /** In reach on foot or by bike in a day or two (Chriss 2026-12-30). */
    private const val IN_REACH_M = 100_000.0
    /** Farther than this is another continent, as in the own search (`FAR` in tools/search-trial/src/search.js). */
    private const val FAR_OFF_M = 3_000_000.0
    /** A town of so many people is meant from everywhere (Meran has 41 000); 0 = not known, thus small: the [TownList] has the larger ones. */
    private const val KNOWN_PEOPLE = 20_000
}
