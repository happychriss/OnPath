package com.onpath.app.routing

import com.onpath.app.wire.Wire

/**
 * „Wegwahl“ (owner 2026-12-30): what kind of ways a plan prefers – less or more asphalt, more nature. Per plan, off by default,
 * stored as bits of the plan's routing value ([MarkedTrails]; plan code tag 12). Without a choice no parameter is added: the
 * routes, the fingerprint and the plan code are exactly those from before.
 *
 * The choices are stored, never the numbers behind them: [WEIGHTS] is the one place to tune. A changed weight changes the
 * fingerprint of plans with a choice only ([fingerprintPart]) – they route again when opened, all others stay as they are.
 * Only profile parameters, never the .brf files (they are frozen with the maps, [RouterClassHash.FROZEN]).
 */
object WayChoice {
    const val NATURE = 8
    const val LESS_ASPHALT = 16
    const val MORE_ASPHALT = 32
    /** All bits of the choices in a routing value. */
    const val MASK = NATURE or LESS_ASPHALT or MORE_ASPHALT
    private const val SHIFT = 3

    private val NATURE_ON = mapOf("consider_forest" to "1", "consider_noise" to "1", "consider_town" to "1")

    /**
     * BRouter parameters per profile and choice. Missing = the choice does nothing there: mtb.brf has no nature parameters, and
     * more asphalt by bike gave detours of more than twice the way with hardly more asphalt.
     */
    val WEIGHTS: Map<String, Map<Int, Map<String, String>>> = mapOf(
        "hiking-mountain.brf" to mapOf(NATURE to NATURE_ON, LESS_ASPHALT to mapOf("path_preference" to "1.0"), MORE_ASPHALT to mapOf("Offroad_factor" to "-0.3")),
        "touring.brf" to mapOf(NATURE to NATURE_ON, LESS_ASPHALT to mapOf("unpavedPenalty" to "0")),
        "trekking.brf" to mapOf(NATURE to NATURE_ON, LESS_ASPHALT to mapOf("unpavedPenalty" to "0")),
    )

    /** [bits] (only [MASK] bits): not less and more asphalt at once. */
    fun isValid(bits: Int): Boolean = bits and MASK == bits && bits and (LESS_ASPHALT or MORE_ASPHALT) != (LESS_ASPHALT or MORE_ASPHALT)

    /** The choice bits of a routing value; 0 = none. */
    fun of(v: Int): Int = MarkedTrails.of(v) and MASK

    /** True when [choice] does something for [activity]: the UI offers only those. */
    fun offered(activity: Activity, choice: Int): Boolean = WEIGHTS[RouterRules.profileFile(activity)]?.containsKey(choice) == true

    fun nature(v: Int): Boolean = of(v) and NATURE != 0
    fun withNature(v: Int, on: Boolean): Int = MarkedTrails.of(v) and NATURE.inv() or (if (on) NATURE else 0)

    /** The asphalt choice as a level like [MarkedTrails]: [MarkedTrails.LESS], [MarkedTrails.STANDARD] or [MarkedTrails.MORE]. */
    fun asphalt(v: Int): Int = when {
        of(v) and LESS_ASPHALT != 0 -> MarkedTrails.LESS
        of(v) and MORE_ASPHALT != 0 -> MarkedTrails.MORE
        else -> MarkedTrails.STANDARD
    }

    fun withAsphalt(v: Int, level: Int): Int = MarkedTrails.of(v) and (LESS_ASPHALT or MORE_ASPHALT).inv() or when (level) {
        MarkedTrails.LESS -> LESS_ASPHALT
        MarkedTrails.MORE -> MORE_ASPHALT
        else -> 0
    }

    /** The parameters of [v]'s choices for [activity]; none chosen or none offered = empty. */
    fun keyValues(activity: Activity, v: Int): Map<String, String> {
        val chosen = of(v)
        if (chosen == 0) return emptyMap()
        val weights = WEIGHTS[RouterRules.profileFile(activity)] ?: return emptyMap()
        return weights.filterKeys { chosen and it != 0 }.values.fold(emptyMap()) { all, kv -> all + kv }
    }

    /** What the routing fingerprint adds for [v]: nothing without a choice, else the weights themselves (a tuned weight = another fingerprint). */
    fun fingerprintPart(v: Int): String = if (of(v) == 0) "" else "ways=" + WEIGHTS.entries.joinToString(";") { (file, by) ->
        file + ":" + by.entries.joinToString(",") { (c, kv) -> "$c" + kv.entries.joinToString("") { "|${it.key}=${it.value}" } }
    } + "\n"

    /** The plan code's tag 12 for the routing value [v]: the choice bits from bit 0; null without a choice (no tag). */
    fun field(v: Int): ByteArray? = of(v).takeIf { it != 0 }?.let { Wire.Out().apply { varint((it shr SHIFT).toLong()) }.toArray() }

    /** Tag 12 read: the bits as they sit in the routing value; bits of a newer app are ignored, a contradiction = none. */
    internal fun fromField(f: Wire.In): Int = if (!f.more()) 0 else
        ((f.varint() and (MASK shr SHIFT).toLong()).toInt() shl SHIFT).takeIf(::isValid) ?: 0
}
