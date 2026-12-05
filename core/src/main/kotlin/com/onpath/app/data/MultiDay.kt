package com.onpath.app.data

import com.onpath.app.debug.Problems
import com.onpath.app.routing.DayFacts
import com.onpath.app.routing.DayLimits
import com.onpath.app.routing.Hotel
import com.onpath.app.routing.NightMark
import com.onpath.app.routing.OpenEnd
import com.onpath.app.routing.PlanCode
import com.onpath.app.routing.PlanDays
import com.onpath.app.routing.SharedPlan
import org.json.JSONArray
import org.json.JSONObject

/**
 * A planned route's multi-day part as the phone stores it (docs/design/multi-day-tours.md §5, stage 4): the number of
 * days N, the limits per day, the night marks by point index (Übernachtung / Hotel with name, address, link) and the
 * description – the fields [SharedPlan] carries beside the points. Null on a [Tour] = a normal route. Stored as one
 * JSON text in `tours.days` (schema 9); unreadable text reads as no days (reported), never throws.
 */
data class MultiDay(
    val days: Int,
    val limits: DayLimits = DayLimits.NONE,
    val nights: Map<Int, NightMark> = emptyMap(),
    val description: String? = null,
    /** The planner's open day ends ([SharedPlan.openEnds]), kept as they came; null = none known. */
    val openEnds: List<OpenEnd>? = null,
    /**
     * The numbers of each day as shown (captain 2026-12-05 „the day is the unit“): the planner's ([SharedPlan.dayFacts], plan
     * code tag 11) as they came with a synced trip, and for a day changed and routed on this phone its own ([ownDays]) –
     * derived, never content; entry i is valid only while day i still has the key [dayKeys] i (`RouteItems.browserFacts` /
     * `RouteItems.shownFacts` check it, so a day whose places, activity, level or trails changed drops its entry by itself).
     * The phone never writes numbers into the sync. Null = none; a null entry = that day's are not known.
     */
    val facts: List<DayFacts?>? = null,
    /** Per day the key ([PlanCode.dayKeys]) its [facts] entry (and its piece of the overview line) belongs to; null = none. */
    val dayKeys: List<Long>? = null,
    /**
     * The days (0-based) whose [facts] entry is this phone's own – the day was changed and routed here (captain 2026-12-05,
     * decision 7): shown like any self-routed plan's numbers, never taken as the planner's and never synced.
     */
    val ownDays: Set<Int> = emptySet(),
    /**
     * The stored line is the planner's overview line (sync item field 13, [com.onpath.app.sync.PlanOverview]) – a thinned
     * browser route, never a route this phone worked out (but a day changed here, [ownDays], has the phone's route spliced
     * in): the phone routes only the opened day, numbers along this line are no route's (its heights are unknown). Set only by
     * the sync's store and by Save over a browser trip; a write of a routed line clears it.
     */
    val overviewLine: Boolean = false,
    /**
     * The trip was changed and saved on the phone while its line was the planner's (captain 2026-12-05, the one fallback): the
     * planner's numbers and overview line are gone, the stored line is the trip's points and its distance / ascent / time are
     * NOT known (stored as 0, shown as nothing – never the old ones) until the phone has routed the trip in the background
     * (SyncedRoutingSlice clears it with the routed line) or the browser sends new numbers for it.
     */
    val routePending: Boolean = false,
) {
    /** These days without the planner's derived data ([facts], [dayKeys], [ownDays], [overviewLine]) and without [routePending]: a routed line's. */
    fun withoutDerived(): MultiDay = copy(facts = null, dayKeys = null, ownDays = emptySet(), overviewLine = false, routePending = false)

    /** [plan] with these days (the points, pins and names are the plan's). */
    fun into(plan: SharedPlan): SharedPlan = plan.copy(days = days, limits = limits,
        nights = PlanDays.clean(plan.points, nights), description = description, openEnds = openEnds)

    fun toJson(): String = JSONObject().apply {
        put("days", days)
        limits.maxTimeMin?.let { put("maxTimeMin", it) }
        limits.maxAscentM?.let { put("maxAscentM", it) }
        put("nights", JSONArray().apply {
            nights.toSortedMap().forEach { (i, m) ->
                put(JSONObject().apply {
                    put("i", i)
                    m.hotel?.let { h ->
                        put("hotel", JSONObject().apply {
                            h.name?.let { put("name", it) }; h.address?.let { put("address", it) }; h.link?.let { put("link", it) }
                        })
                    }
                })
            }
        })
        description?.let { put("description", it) }
        openEnds?.let { ends ->
            put("openEnds", JSONArray().apply {
                ends.forEach { e -> put(JSONObject().put("after", e.after).put("lat", e.lat).put("lon", e.lon)) }
            })
        }
        // the planner's derived data (route-not-ready): only together with the key they belong to
        if (dayKeys != null) {
            put("dayKeys", JSONArray().apply { dayKeys.forEach { put(it) } })
            if (ownDays.isNotEmpty()) put("ownDays", JSONArray().apply { ownDays.sorted().forEach { put(it) } })
            facts?.let { fs ->
                put("facts", JSONArray().apply {
                    fs.forEach { f -> put(f?.let { JSONObject().put("m", it.distanceM).put("up", it.ascentM).put("down", it.descentM).put("s", it.timeS) } ?: JSONObject.NULL) }
                })
            }
        }
        // the line is the planner's overview line: kept with or without numbers (a test-build row of 2026-12-04 has none, [derived])
        if (overviewLine) put("overviewLine", true)
        if (routePending) put("routePending", true)
    }.toString()

    companion object {
        /** The stored open ends; unreadable ones (reported) count as none – the days stay. */
        private fun openEnds(o: JSONObject): List<OpenEnd>? {
            val a = o.optJSONArray("openEnds") ?: return null
            return try {
                (0 until a.length()).map { k ->
                    a.getJSONObject(k).let { OpenEnd(it.getInt("after"), it.getDouble("lat"), it.getDouble("lon")) }
                }
            } catch (e: Exception) {
                Problems.warn("db", "Stored open day ends of a multi-day route unreadable – worked out on this device", e); null
            }
        }

        /** What [derived] reads: the numbers, their day keys, the own days, the overview mark. */
        private data class Derived(val facts: List<DayFacts?>? = null, val keys: List<Long>? = null, val own: Set<Int> = emptySet(), val overview: Boolean = false)

        /**
         * The stored day numbers and their day keys; unreadable (reported) = none – the days stay, the trip is routed as before.
         * The overview mark is read on its own: a trip stored with the whole trip's key of 2026-12-04 ("derivedKey", no day keys –
         * "MV-MT" on the S10, captain's review 2026-12-05) has no numbers, but its line IS the planner's thinned overview line –
         * an overview line whose numbers are missing (RouteItems.browserFacts null): never numbers along it, never a routed line.
         */
        private fun derived(o: JSONObject): Derived {
            val overview = o.optBoolean("overviewLine", false)
            val k = o.optJSONArray("dayKeys") ?: return Derived(overview = overview)
            return try {
                val keys = (0 until k.length()).map { k.getLong(it) }
                val own = o.optJSONArray("ownDays")?.let { a -> (0 until a.length()).map { a.getInt(it) }.toSet() }.orEmpty()
                val facts = o.optJSONArray("facts")?.let { a ->
                    (0 until a.length()).map { i ->
                        if (a.isNull(i)) null else a.getJSONObject(i).let { DayFacts(it.getInt("m"), it.getInt("up"), it.getInt("down"), it.getInt("s")) }
                    }
                }
                Derived(facts, keys, own, overview)
            } catch (e: Exception) {
                Problems.warn("db", "Stored day numbers of a multi-day route unreadable – the trip goes without them", e); Derived(overview = overview)
            }
        }

        /** The days of [plan]; null for a normal plan (no N). */
        fun of(plan: SharedPlan): MultiDay? = plan.days?.let { MultiDay(it, plan.limits, plan.nights, plan.description, plan.openEnds) }

        /** The days stored in [json]; null for none or unreadable text (reported – the route stays, without its days). */
        fun fromJson(json: String?): MultiDay? {
            if (json.isNullOrBlank()) return null
            return try {
                val o = JSONObject(json)
                val days = o.getInt("days").takeIf { it in 1..PlanCode.MAX_DAYS } ?: return null
                val limits = DayLimits(o.optInt("maxTimeMin", 0).takeIf { it > 0 }, o.optInt("maxAscentM", 0).takeIf { it > 0 })
                val nights = HashMap<Int, NightMark>()
                o.optJSONArray("nights")?.let { a ->
                    for (k in 0 until a.length()) {
                        val n = a.getJSONObject(k)
                        val h = n.optJSONObject("hotel")
                        nights[n.getInt("i")] = if (h == null) NightMark.OVERNIGHT
                            else NightMark(Hotel(h.optString("name").ifEmpty { null }, h.optString("address").ifEmpty { null },
                                h.optString("link").ifEmpty { null }))
                    }
                }
                val d = derived(o)
                MultiDay(days, limits, nights, o.optString("description").ifEmpty { null }, openEnds(o), d.facts, d.keys, d.own, d.overview,
                    o.optBoolean("routePending", false))
            } catch (e: Exception) {
                Problems.warn("db", "Stored days of a multi-day route unreadable – shown as a normal route", e); null
            }
        }
    }
}
