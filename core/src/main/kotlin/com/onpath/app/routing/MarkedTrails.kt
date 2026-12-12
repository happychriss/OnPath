package com.onpath.app.routing

/**
 * Settings → Plan → „Markierten Wegen folgen“ (owner 2026-11-27): how strongly a route follows marked hiking and
 * cycling trails – [LESS], [STANDARD] (default) or [MORE] (`AppSettings.markedTrails`). It reaches BRouter as profile
 * parameters ([keyValues]), next to the SAC limit, in every engine that routes (planning, the tour's re-routing, the
 * round-trip suggestions, the web planner) and in the routing fingerprint ([RoutingFingerprint.of]), so legs routed with
 * another level route again.
 *
 * Values (owner-approved measurements 2026-11-27: Standard makes hikes ~3 % longer on average, worst +10 %):
 * - Hike (hiking-mountain.brf `hiking_routes_preference`, profile 0.20): 0.2 · 0.5 · 1.0
 * - MTB + E-MTB (mtb.brf `cycleroutes_pref`, profile 0.2): 0.2 · 0.4 · 1.0
 * - Bike, E-bike, Gravel (touring.brf / trekking.brf `stick_to_cycleroutes`, profile false): false · false · true (as 0 / 1)
 *
 * Pure (the web planner compiles it).
 */
object MarkedTrails {
    const val LESS = 0
    const val STANDARD = 1
    const val MORE = 2

    /**
     * „Fähren meiden“ (Chriss 2026-12-08, per plan, off by default): added to the level, the one routing value a plan
     * carries (4…6 = level 0…2 + no ferries). Readers before it (0.18.19) take 4…6 as unknown – they ignore it.
     */
    const val NO_FERRIES = 4

    /** A routing value a plan or the device may hold: a level, with or without [NO_FERRIES]. */
    fun isValid(v: Int): Boolean = v in LESS..MORE || v in NO_FERRIES + LESS..NO_FERRIES + MORE

    /** A stored value that is none of those (a newer or broken store) counts as [STANDARD]. */
    fun of(level: Int): Int = if (isValid(level)) level else STANDARD

    /** A plan's own value; anything else = not known (null, the device's counts). */
    fun known(level: Int?): Int? = level?.takeIf(::isValid)

    /** The „Markierten Wegen folgen“ level of a routing value (0…2). */
    fun level(v: Int): Int = of(v) and 3

    /** True when the routing value keeps the route off ferries. */
    fun avoidsFerries(v: Int): Boolean = of(v) and NO_FERRIES != 0

    /** [v] with „Fähren meiden“ on or off, its level kept. */
    fun withFerriesAvoided(v: Int, avoid: Boolean): Int = level(v) + if (avoid) NO_FERRIES else 0

    /** The BRouter profile parameters of the routing value [level] for [activity]. */
    fun keyValues(activity: Activity, level: Int): Map<String, String> {
        val l = level(level)
        val kv = when (RouterRules.profileFile(activity)) {
            "hiking-mountain.brf" -> mapOf("hiking_routes_preference" to listOf("0.2", "0.5", "1.0")[l])
            "mtb.brf" -> mapOf("cycleroutes_pref" to listOf("0.2", "0.4", "1.0")[l])
            // a boolean in the profile; BRouter reads every key-value as a number (Float.parseFloat): 1 = true, 0 = false
            else -> mapOf("stick_to_cycleroutes" to if (l == MORE) "1" else "0")
        }
        // every profile has allow_ferries (true by default): 0 keeps the route off them
        return if (avoidsFerries(level)) kv + ("allow_ferries" to "0") else kv
    }
}
