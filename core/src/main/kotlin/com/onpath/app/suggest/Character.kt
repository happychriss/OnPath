package com.onpath.app.suggest


/**
 * The wish of a tour suggestion (docs/design/tour-suggestions.md), complete: start, activity (+ T level for hikes),
 * the two ranges (hours or km, metres up – [ascentHi] null = "what is usual") and the Ziel – what the loop should lead to
 * (gipfel · wasser · aussicht · einkehr · kultur, several, none = the finest in reach; owner: the controls
 * Natur, Ruhe, Bekannte Wege and "am Wasser entlang" are gone, nature, quiet and good paths are always built in). Build
 * with [of], which fills and clamps like the POC's `character.wish`.
 */
class Wish(
    val lon: Double,
    val lat: Double,
    val activity: String,
    val tLevel: Int,
    val hours: DoubleArray,
    val pace: Double,
    /** null = no ascent wished (from flat up to what is usual) */
    val ascent: DoubleArray?,
    /** the upper end of [ascent]; null = not given ("ab 300") */
    val ascentHi: Double?,
    /** the chosen Ziel kinds in the order of settings aims.kinds */
    val ziel: List<String>,
    /** official signed loops near the start join the list (the page's default) */
    val official: Boolean = true,
    /** a wished length from–to in km, measured on the loop (owner); it counts instead of [hours] */
    val km: DoubleArray? = null,
    /** „egal“: no limit to the ascent at all (owner); false with no [ascent] = up to what is usual (the POC) */
    val anyUp: Boolean = false,
    /** „möglichst eben“ (owner 2026-12-20): ascent relative to the way and no steep stretch ([Character.gradeCap]) */
    val flat: Boolean = false,
) {
    companion object {
        /**
         * character.py `wish`: [activity] hike / bike / gravel / mtb (else hike); [hours] one number (widened by the
         * family's band) or [from, to]; [ascent] null or [from, to] with either end null; [ziel] any of the kinds of
         * settings aims.kinds (others ignored, kept in that order). Not in the POC: [km] a wished length from–to ([hours]
         * is then that length on the flat, for what is usual), [anyUp] no ascent limit.
         */
        fun of(S: SuggestSettings, lon: Double, lat: Double, activity: String? = null, tLevel: Int? = null,
               hours: DoubleArray = doubleArrayOf(2.0), pace: Double? = null, ascent: Array<Double?>? = null,
               ziel: Collection<String> = emptyList(), official: Boolean = true,
               km: DoubleArray? = null, anyUp: Boolean = false, flat: Boolean = false): Wish {
            val act = if (activity != null && activity != "_about" && S["activities"].has(activity)) activity else "hike"
            val A = S["activities"][act]
            val p = pace ?: A["pace"].d
            val length = km?.let { r -> r.map { it.coerceIn(0.5, 200.0) }.let { doubleArrayOf(it.min(), it.max()) } }
            val h = if (length != null) doubleArrayOf(length[0] / p, length[1] / p) else if (hours.size >= 2) {
                val a = hours[0].coerceIn(0.25, 10.0); val b = hours[1].coerceIn(0.25, 10.0)
                doubleArrayOf(minOf(a, b), maxOf(a, b))
            } else {
                val band = S["family"][A["family"].s]["band_km"].d / p
                doubleArrayOf(maxOf(0.25, hours[0] - band), minOf(10.0, hours[0] + band))
            }
            var up: DoubleArray? = null
            var upHi: Double? = null
            if (ascent != null && ascent.size == 2 && (ascent[0] != null || ascent[1] != null)) {
                val lo = ascent[0]?.let { maxOf(0.0, it) } ?: 0.0
                val hi = ascent[1]?.let { maxOf(0.0, it) }
                if (hi != null) { up = doubleArrayOf(minOf(lo, hi), maxOf(lo, hi)); upHi = maxOf(lo, hi) } else up = doubleArrayOf(lo, lo)
            }
            val kinds = S["aims"]["kinds"].keys.filter { it != "_about" && it in ziel }
            return Wish(lon, lat, act, (tLevel ?: 2).coerceIn(1, 5), h, p, up, upHi, kinds, official, length, anyUp && up == null && !flat, flat && up == null)
        }
    }
}

/**
 * Level 3 – what this person wants (character.py): one scale gemütlich … wild from the activity and the T level; the
 * five axis weights (Besonderes weighs more with a Ziel), how much of Natur is depth, the worth of a signed route, on
 * foot the share of Weg that is the way's width ([path]), the welcome of each ground kind, the two ranges in time and
 * metres up, the Ziel, BRouter's profile and parameters for the network.
 */
class Character(val wish: Wish, S: SuggestSettings) {
    val A = S["activities"][wish.activity]
    val familyName: String = A["family"].s
    val family = S["family"][familyName]
    val bike = familyName == "wheel"
    val profile: String = A["profile"].s
    val pace = wish.pace
    val wild: Double = if (A["wild"].isList) A["wild"][wish.tLevel - 1].d else A["wild"].d
    /** natur, ruhe, weg, form, besonderes – normalised to sum 1 */
    val axes = LinkedHashMap<String, Double>()
    val depth: Double
    val signed: Double
    /** on foot the share of Weg that is the width of the way (a narrow path over a wide track); 0 on wheels */
    val path: Double
    /** welcome of ground 0 paved · 1 firm · 2 natural · 3 rough */
    val ground: DoubleArray
    /** the chosen Ziel kinds (gipfel, wasser, aussicht, einkehr, kultur) */
    val ziel: List<String> = wish.ziel
    /** Wasser is a Ziel: banks and brooks are the lines worth following, water what counts as special */
    val water = "wasser" in ziel
    val hours: DoubleArray = wish.hours
    /** the wish is a length, not a time: loops are measured by their metres, whatever they climb */
    val byKm = wish.km != null
    /** the wished size from–to: km for a length, else hours – compare with [size] / [sizeOf] */
    val range: DoubleArray = wish.km ?: hours
    val minM = if (wish.km != null) wish.km[0] * 1000.0 else hours[0] * pace * 1000.0
    val maxM = if (wish.km != null) wish.km[1] * 1000.0 else hours[1] * pace * 1000.0
    val targetM = 0.5 * (minM + maxM)
    val usualUp: Double
    /** the wished ascent range [from, to] */
    val up: DoubleArray
    /** a loop may climb up to here: the end of [up], for „egal“ no limit */
    val upCap: Double
    /** the steepest stretch a loop may have (a share, up or down): only „möglichst eben“ limits it */
    val gradeCap: Double
    /** the stretch [gradeCap] is measured over (m) */
    val gradeWindowM: Double
    /** BRouter parameters of the POC's network (character.py `kv`) */
    val kv = LinkedHashMap<String, String>()
    val freeStemM = family["free_stem_m"].d
    val ascentMPerH = family["ascent_m_per_h"].d

    private fun mix(a: Double, b: Double, t: Double = wild) = a + (b - a) * t.coerceIn(0.0, 1.0)

    init {
        val C = S["character"]
        val g = C["gemütlich"]; val w = C["wild"]
        for (k in g["axes"].keys) axes[k] = mix(g["axes"][k].d, w["axes"][k].d)
        // the Ziel: its aims are always among the candidates and count more (Generate, Score); what it leads to
        // weighs more in the points
        if (ziel.isNotEmpty()) axes["besonderes"] = axes.getValue("besonderes") * S["aims"]["weight"].d
        var total = 0.0
        for (v in axes.values) total += v
        for (k in axes.keys.toList()) axes[k] = axes.getValue(k) / total
        depth = mix(g["depth"].d, w["depth"].d)
        signed = minOf(1.0, mix(g["signed"].d, w["signed"].d))
        path = if (bike) 0.0 else mix(g["path"].d, w["path"].d)
        val gr = family["ground"]
        ground = DoubleArray(4) { mix(gr["gemütlich"][it].d, gr["wild"][it].d) }
        val upH = family["up_m_per_h"]
        usualUp = SuggestGeo.pyRound(mix(upH[0].d, upH[1].d) * hours[1], -1)
        val lo = wish.ascent?.get(0) ?: 0.0
        val hi = if (wish.ascent == null) null else wish.ascentHi
        val form = S["form"]
        // „möglichst eben“: relative to the way (owner 2026-12-20) – metres up per km of the longest wished way
        val flatUp = if (wish.flat) SuggestGeo.pyRound(maxM / 1000.0 * form["flat_m_per_km"].d, -1) else 0.0
        up = if (wish.flat) doubleArrayOf(0.0, flatUp) else doubleArrayOf(lo, hi ?: maxOf(usualUp, lo + usualUp))
        upCap = if (wish.anyUp) Double.POSITIVE_INFINITY else up[1]
        gradeCap = if (wish.flat) form["flat_grade"].d else Double.POSITIVE_INFINITY
        gradeWindowM = if (wish.flat) form["flat_window_m"].d else 0.0
        if (bike) kv["consider_traffic"] = "1" else {
            kv["SAC_scale_limit"] = wish.tLevel.toString()
            kv["SAC_scale_preferred"] = minOf(wish.tLevel, 3).toString()
        }
        kv["mainroad_penalty"] = "3.0"
    }

    fun axis(name: String): Double = axes.getValue(name)

    /** Within the wished ascent: below [upCap] and, for „möglichst eben“, no stretch steeper than [gradeCap]. */
    fun fits(c: Candidate): Boolean = c.up <= upCap && c.steepest <= gradeCap

    /** Hours for a walk of [metres] with [up] metres of ascent (the activity's pace on the flat). */
    fun time(metres: Double, up: Double): Double = metres / 1000.0 / pace + up / ascentMPerH

    /** A way of [metres] with [up] metres of ascent in the wish's own measure ([range]): its km, or its hours. */
    fun size(metres: Double, up: Double): Double = if (byKm) metres / 1000.0 else time(metres, up)

    /** The loop [c] in the wish's own measure ([range]): its real length, or its time. */
    fun sizeOf(c: Candidate): Double = if (byKm) c.m / 1000.0 else c.hours

    fun word(): String = if (wild < 0.25) "gemütlich" else if (wild < 0.5) "naturnah" else if (wild < 0.75) "abgelegen" else "wild"

    /** How much way network is loaded around the start (suggest.py: the family's reach, at least 1.5 km). */
    fun radius(S: SuggestSettings): Double = minOf(family["reach_max_m"].d, maxOf(1500.0, S["search"]["radius"].d * maxM))
}
