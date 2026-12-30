package com.onpath.app.routing

import com.onpath.app.debug.Problems
import com.onpath.app.wire.Base64Url
import com.onpath.app.wire.Wire
import kotlin.math.abs
import kotlin.math.roundToLong

/**
 * A plan as it travels between devices: in a QR code, in a shared link, later in the phone ⇄ browser sync
 * (docs/design/web-planner.md). The same code runs in the app and – compiled to
 * WebAssembly – in the web planner, so both sides always read and write exactly the same format.
 */
data class SharedPlan(
    /** The plan's points as the user set them (not the route line). A round trip ends where it started. */
    val points: List<GeoPoint>,
    val activity: Activity,
    /** SAC level 1–5 (only used for hiking, always carried). */
    val sac: Int = 2,
    /** Indices of points pinned to a POI or place (the route passes them exactly, Planner splits there). */
    val pinned: Set<Int> = emptySet(),
    /** Known names of points (POI, search result), by index. */
    val names: Map<Int, String> = emptyMap(),
    /** Name of the route, when it has one. */
    val title: String? = null,
    /**
     * Multi-day tour (docs/design/multi-day-tours.md, owner): the number of days N; null = a normal plan.
     * The grey proposals are worked out each time ([PlanDays]), never stored.
     */
    val days: Int? = null,
    /** Limits per day of a multi-day tour (they propose N and flag a day above them); [DayLimits.NONE] = none. */
    val limits: DayLimits = DayLimits.NONE,
    /**
     * Night marks by point index – the third per-point attribute beside [pinned] and [names] ([PlanEdits.follow]):
     * "I end the day here" (Übernachtung, blue) or a hotel (green; the point sits at the hotel). Never on the start or
     * the last point.
     */
    val nights: Map<Int, NightMark> = emptyMap(),
    /** The tour's description (multi-day tours), free text with line breaks. */
    val description: String? = null,
    /**
     * Hidden via points by point index (docs/design/detour-stitch.md): the fourth per-point attribute. They travel in
     * tag 7 together with the points' exact 1e-6° values; an older reader skips both.
     */
    val anchors: Map<Int, Anchors> = emptyMap(),
    /**
     * „Markierten Wegen folgen“ this plan is routed with ([MarkedTrails], owner – like [activity] and [sac]);
     * null = not known (an older plan): the device's own setting counts.
     */
    val trails: Int? = null,
    /**
     * The open (grey) day ends of a multi-day tour as the planner showed them (owner: the phone sets no day ends
     * of its own); null = not known, the device works them out. The planner writes them when it saves or shares and never
     * reads them back (it works them out); the phone keeps and passes them on as they are.
     */
    val openEnds: List<OpenEnd>? = null,
    /**
     * The numbers of each day of a multi-day tour as the planner worked them out on its routed line (tag 11, captain
     * „the day is the unit“): derived, never content – one entry per day, null = that day has no numbers (a
     * stretch without a route, rule 2, or a day changed since); null = none known. Each entry belongs to its day's key
     * ([PlanCode.dayKeys]): a reader keeps the entries whose day is still the same places and drops the others. The planner
     * writes them, the phone passes them on day by day ([PlanCode.carryDerived]) and never writes its own.
     */
    val dayFacts: List<DayFacts?>? = null,
)

/** One day's numbers as the planner worked them out (whole metres and seconds). */
data class DayFacts(val distanceM: Int, val ascentM: Int, val descentM: Int, val timeS: Int)

/**
 * An open day end as it travels: the place [lat] / [lon] on the leg that starts at plan point [after] (a line that passes the
 * same place on two legs is told apart by it) – a place, never a distance or a time.
 */
data class OpenEnd(val after: Int, val lat: Double, val lon: Double)

/** Limits per day of a multi-day tour (owner: "Natürlich bleiben die Grenzen pro Tag"); null = no limit. */
data class DayLimits(val maxTimeMin: Int? = null, val maxAscentM: Int? = null) {
    val isNone: Boolean get() = maxTimeMin == null && maxAscentM == null

    companion object {
        val NONE = DayLimits()
    }
}

/**
 * A night mark on a plan point (owner, round 3 variant A): [hotel] null = Übernachtung (blue moon, the point
 * stays on the route), else Hotel (green bed: the point sits at the hotel, the route leads there).
 */
data class NightMark(val hotel: Hotel? = null) {
    val isHotel: Boolean get() = hotel != null

    companion object {
        val OVERNIGHT = NightMark()
    }
}

/** A booked hotel: its name and an address and / or a link (Google Maps, Booking) – the phone shows them. */
data class Hotel(val name: String? = null, val address: String? = null, val link: String? = null)

/**
 * The plan code: compact, URL safe text for a [SharedPlan] (owner).
 * Pure Kotlin, no Android (SharedCoreRuleTest), no platform Base64 (it also runs in the browser).
 *
 * Link: `<web planner>/#p=<code>` – the plan sits after "#", so it never reaches a server.
 * The app accepts the whole link, `p=<code>` or the bare code ([parse]).
 *
 * Format version 1 (bytes, then Base64url without padding):
 * - version (1), activity (fixed table [ACTIVITIES], never the enum order), SAC (1–5)
 * - point count n (varint), then per point lat and lon in 1e-5° (~1 m) as zigzag varint deltas to the previous point
 * - pinned points: ceil(n / 8) bytes, bit i = point i
 * - optional fields until the end: tag (varint), length (varint), bytes. 1 = title (UTF-8),
 *   2 = point name (varint index + UTF-8). Unknown tags are skipped, so newer codes still open in older apps.
 * - multi-day tours (owner, still version 1 – an older app reads a multi-day plan as a normal long plan, its
 *   hotels as named points): 3 = number of days (varint), 4 = limits per day (varint minutes, varint metres of ascent;
 *   0 = none), 5 = night mark (varint index, varint kind 1 = Übernachtung / 2 = hotel, then the hotel's own fields as
 *   tag, length, UTF-8: 1 = name, 2 = address, 3 = link; unknown ones skipped, an unknown kind reads as Übernachtung),
 *   6 = description (UTF-8, line breaks kept).
 * - detour anchors (docs/design/detour-stitch.md; written only when the plan has one, an older app skips it):
 *   7 = varint format (1; any other value ignores the tag), varint point count (a different one ignores the tag), then
 *   for every point its remainder to 1e-6° (lat, lon: zigzag varints, each −5…+5), so the points come back exactly (a
 *   plan with anchors rounds each point to 1e-6° first and derives the 1e-5° base from that, so the code is stable:
 *   `encode(decode(x)) == x`); then per point with anchors one entry: varint byte length, then the entry = varint index,
 *   varint count before, varint count after, each anchor as zigzag deltas in 1e-6° (the first to the point's exact value,
 *   then to the previous anchor of that entry, before list first). A reader ignores extra bytes at the end of an entry
 *   (a later format may add fields). The reader drops the whole tag when it is damaged (remainder or point out of range,
 *   cut off, an entry running past the payload, over 500 anchors) and a single entry when its index is out of range, it
 *   is empty, it has over 8 anchors on a side or an anchor's lat or lon is over [MAX_ANCHOR_DELTA] (30°) from its point.
 * - 8 = „Markierten Wegen folgen“ (varint, [MarkedTrails] 0…2; any other value ignores the tag).
 * - 9 = open day ends (multi-day tours only): varint format (1), varint point count (another format or count ignores the
 *   tag), then per end in tour order: varint index of the plan point its leg starts at, lat and lon in 1e-5° as zigzag deltas
 *   to the end before. Damaged = the whole tag is ignored (reported), the plan stays.
 * - 10 = the day numbers bound to the whole trip: retired (captain) – neither written nor read,
 *   skipped like a newer app's tag; [withoutDerived] strips it.
 * - 11 = day numbers per day (multi-day tours only, derived – [SharedPlan.dayFacts]; captain „the day is the
 *   unit“): varint format (1), varint entry count (≤ [MAX_DAYS]), then per entry in tour order: varint day key ([dayKeys],
 *   0 … 2³²−1), varint flag (0 = no numbers, 1 = numbers) and with 1: varint metres, varint metres up, varint metres down,
 *   varint seconds. A reader gives each day of the plan the numbers of the entry with that day's key (none = no numbers
 *   for that day); a day whose places changed loses only its own. Damaged = ignored (reported), the plan stays.
 *   [withoutDerived] gives the code without it (sync compares that).
 *
 * Reading never throws: anything broken, too large or of a newer major version is null.
 */
object PlanCode {
    const val VERSION = 1
    /** Most plan points a code holds (0.18.19 reads 500). More: [TooManyPoints] – never cut; callers check [tooManyPoints]. */
    const val MAX_POINTS = 1000
    class TooManyPoints(val points: Int) : IllegalArgumentException("plan of $points points – a code holds at most $MAX_POINTS")
    fun tooManyPoints(plan: SharedPlan): Boolean = plan.points.size > MAX_POINTS
    const val MAX_NAME = 100
    /** Most days of a multi-day tour. */
    const val MAX_DAYS = 99
    const val MAX_ADDRESS = 200
    /** A Booking link with its query is long; the rest of a link is cut. */
    const val MAX_LINK = 500
    const val MAX_DESCRIPTION = 2_000
    /** Limits above these are read as none (minutes: 24 h; metres). */
    private const val MAX_LIMIT_MIN = 24 * 60
    private const val MAX_LIMIT_ASCENT = 20_000
    private const val MAX_TEXT = 16_000
    /** Room kept in [MAX_TEXT] for the link's base URL when anchors are added. */
    private const val LINK_ROOM = 256
    /**
     * Longest code of a plan that is saved, shared or kept: [parse] still opens it with its link's base URL in front. Longer
     * ([tooLong]: many hotels with long links, many long names): refused and said, never cut (captain 2026-12-30).
     */
    const val MAX_CODE = MAX_TEXT - LINK_ROOM
    fun tooLong(plan: SharedPlan): Boolean = !tooManyPoints(plan) && encode(plan).length > MAX_CODE
    private const val SCALE = 100_000.0
    private const val SCALE6 = 1_000_000.0
    /** Anchors: at most this many per side and per plan. */
    const val MAX_ANCHORS_SIDE = 8
    const val MAX_ANCHORS = 500
    /** An anchor's lat and lon each differ from its point by at most this (1e-6°, 30°): integers, no sin / cos in the format. */
    const val MAX_ANCHOR_DELTA = 30_000_000L
    private const val ANCHORS_FORMAT = 1L

    /** Stored activity codes. Append only; never reorder. */
    private val ACTIVITIES = listOf(
        Activity.BIKE_TOURING, Activity.BIKE_TREKKING, Activity.EBIKE, Activity.MTB, Activity.EMTB, Activity.HIKE,
    )

    private const val TAG_TITLE = 1
    private const val TAG_NAME = 2
    private const val TAG_DAYS = 3
    private const val TAG_LIMITS = 4
    private const val TAG_NIGHT = 5
    private const val TAG_DESCRIPTION = 6
    private const val TAG_ANCHORS = 7
    /** The highest tag this reader knows is [TAG_LAST]; tests read as an older app with a lower one ([decode]). */
    private const val TAG_TRAILS = 8
    private const val TAG_OPEN_ENDS = 9
    /** Tag 10 (day numbers bound to the whole trip): retired, neither written nor read. */
    private const val TAG_TRIP_FACTS = 10
    private const val TAG_DAY_FACTS = 11
    private const val TAG_LAST = TAG_DAY_FACTS
    private const val DAY_FACTS_FORMAT = 1L
    /** The derived tags: no content ([withoutDerived]). */
    private val DERIVED = setOf(TAG_TRIP_FACTS, TAG_DAY_FACTS)
    /** Largest day number read (metres / seconds): beyond is damage. */
    private const val MAX_FACT = 100_000_000L
    private const val OPEN_ENDS_FORMAT = 1L

    private const val NIGHT_OVERNIGHT = 1
    private const val NIGHT_HOTEL = 2
    private const val HOTEL_NAME = 1
    private const val HOTEL_ADDRESS = 2
    private const val HOTEL_LINK = 3

    /** The stored code of [a] – the same fixed table for the plan sync's track code (sync/TrackCode). */
    fun activityCode(a: Activity): Int = ACTIVITIES.indexOf(a).coerceAtLeast(0)

    /** The activity of a stored [code], or null for a code from a newer app. */
    fun activityOf(code: Int): Activity? = ACTIVITIES.getOrNull(code)

    /** The code for [plan] (without "p="). Over-long names are cut; more than [MAX_POINTS] points: [TooManyPoints]. Who writes it checks [tooLong]. */
    fun encode(plan: SharedPlan): String {
        if (tooManyPoints(plan)) throw TooManyPoints(plan.points.size)
        val pts = plan.points
        val field = anchorsField(pts, plan.anchors) ?: return write(plan, pts, null)
        val full = write(plan, pts, field)
        // a plan must stay openable ([parse] refuses over MAX_TEXT): too long with anchors = without them
        return if (full.length > MAX_TEXT - LINK_ROOM) write(plan, pts, null) else full
    }

    /** The code; with tag 7's [field] the 1e-5° base comes from the points rounded to 1e-6° (stable codes), else as ever. */
    private fun write(plan: SharedPlan, pts: List<GeoPoint>, field: ByteArray?): String {
        val out = Wire.Out()
        out.byte(VERSION)
        out.byte(ACTIVITIES.indexOf(plan.activity).coerceAtLeast(0))
        out.byte(plan.sac.coerceIn(1, 5))
        out.varint(pts.size.toLong())
        var lat = 0L
        var lon = 0L
        for (p in pts) {
            val la = if (field != null) base5(micro(p.lat, 90.0)) else (p.lat.coerceIn(-90.0, 90.0) * SCALE).roundToLong()
            val lo = if (field != null) base5(micro(p.lon, 180.0)) else (p.lon.coerceIn(-180.0, 180.0) * SCALE).roundToLong()
            out.zigzag(la - lat); out.zigzag(lo - lon)
            lat = la; lon = lo
        }
        val bits = ByteArray((pts.size + 7) / 8)
        for (i in plan.pinned) if (i in pts.indices) bits[i / 8] = (bits[i / 8].toInt() or (1 shl (i % 8))).toByte()
        bits.forEach { out.byte(it.toInt()) }
        plan.title?.let(::clean)?.let { out.field(TAG_TITLE, it.encodeToByteArray()) }
        for ((i, name) in plan.names.toSortedMap()) {
            val n = clean(name) ?: continue
            if (i !in pts.indices) continue
            val b = Wire.Out().apply { varint(i.toLong()) }
            out.field(TAG_NAME, b.toArray() + n.encodeToByteArray())
        }
        plan.days?.let { out.field(TAG_DAYS, Wire.Out().apply { varint(it.coerceIn(1, MAX_DAYS).toLong()) }.toArray()) }
        if (!plan.limits.isNone) out.field(TAG_LIMITS, Wire.Out().apply {
            varint(limit(plan.limits.maxTimeMin, MAX_LIMIT_MIN).toLong()); varint(limit(plan.limits.maxAscentM, MAX_LIMIT_ASCENT).toLong())
        }.toArray())
        for ((i, mark) in plan.nights.toSortedMap()) {
            if (i <= 0 || i >= pts.lastIndex) continue // never on the start or the last point
            val b = Wire.Out().apply { varint(i.toLong()) }
            val h = mark.hotel
            if (h == null) b.varint(NIGHT_OVERNIGHT.toLong())
            else {
                b.varint(NIGHT_HOTEL.toLong())
                clean(h.name)?.let { b.field(HOTEL_NAME, it.encodeToByteArray()) }
                clean(h.address, MAX_ADDRESS)?.let { b.field(HOTEL_ADDRESS, it.encodeToByteArray()) }
                clean(h.link, MAX_LINK)?.let { b.field(HOTEL_LINK, it.encodeToByteArray()) }
            }
            out.field(TAG_NIGHT, b.toArray())
        }
        cleanText(plan.description)?.let { out.field(TAG_DESCRIPTION, it.encodeToByteArray()) }
        field?.let { out.field(TAG_ANCHORS, it) }
        plan.trails?.takeIf(MarkedTrails::isValid)?.let { out.field(TAG_TRAILS, Wire.Out().apply { varint(it.toLong()) }.toArray()) }
        openEndsField(plan, pts.size)?.let { out.field(TAG_OPEN_ENDS, it) }
        dayFactsField(plan, out.toArray())?.let { out.field(TAG_DAY_FACTS, it) }
        return Base64Url.encode(out.toArray())
    }

    /**
     * Tag 11's payload over the code written so far [before]; null = nothing to write (no day keys, another day count – said –,
     * more days than the reader takes: [MAX_DAYS], as [readDayFacts] and the overview line's reader).
     */
    private fun dayFactsField(plan: SharedPlan, before: ByteArray): ByteArray? {
        val facts = plan.dayFacts ?: return null
        val keys = keysOf(before) ?: return null
        if (keys.size < 2) return null
        if (facts.size != keys.size) {
            Problems.warn("sync", "Day numbers not written: ${facts.size} for a plan of ${keys.size} day(s)"); return null
        }
        if (keys.size > MAX_DAYS) {
            Problems.warn("sync", "Day numbers not written: ${keys.size} days, the reader takes at most $MAX_DAYS"); return null
        }
        return dayFactsPayload(keys.zip(facts))
    }

    /** Tag 11's payload for [entries] (day key, numbers or null) in tour order. */
    private fun dayFactsPayload(entries: List<Pair<Long, DayFacts?>>): ByteArray {
        val b = Wire.Out()
        b.varint(DAY_FACTS_FORMAT); b.varint(entries.size.toLong())
        for ((key, f) in entries) {
            b.varint(key)
            if (f == null || listOf(f.distanceM, f.ascentM, f.descentM, f.timeS).any { it < 0 }) { b.varint(0); continue }
            b.varint(1); b.varint(f.distanceM.toLong()); b.varint(f.ascentM.toLong()); b.varint(f.descentM.toLong()); b.varint(f.timeS.toLong())
        }
        return b.toArray()
    }

    /** Reads tag 11: its entries (day key, numbers or null) in order; null = ignored (reported). */
    private fun readDayFacts(f: Wire.In): List<Pair<Long, DayFacts?>>? {
        try {
            if (f.varint() != DAY_FACTS_FORMAT) return ignoredFacts("another format")
            val n = f.varint()
            require(n in 0..MAX_DAYS.toLong())
            return List(n.toInt()) {
                val key = f.varint().also { k -> require(k in 0..0xffffffffL) }
                key to when (f.varint()) {
                    0L -> null
                    1L -> {
                        val v = LongArray(4) { f.varint() }
                        require(v.all { it in 0..MAX_FACT })
                        DayFacts(v[0].toInt(), v[1].toInt(), v[2].toInt(), v[3].toInt())
                    }
                    else -> throw IllegalArgumentException("day flag")
                }
            }
        } catch (e: IndexOutOfBoundsException) {
            return ignoredFacts("cut off", e)
        } catch (e: IllegalArgumentException) {
            return ignoredFacts("damaged", e)
        }
    }

    private fun ignoredFacts(why: String, e: Exception? = null): List<Pair<Long, DayFacts?>>? {
        Problems.warn("plan", "Day numbers of a plan code ignored ($why) – the days go without them", e)
        return null
    }

    /**
     * The numbers of each day of a plan with the day [keys] from tag 11's [entries]: per day the entry with its key (null =
     * none). Null when no day has numbers.
     */
    private fun factsFor(entries: List<Pair<Long, DayFacts?>>?, keys: List<Long>?): List<DayFacts?>? {
        if (entries == null || keys == null) return null
        val byKey = HashMap<Long, DayFacts>()
        for ((k, f) in entries) if (f != null && k !in byKey) byKey[k] = f
        val out = keys.map { byKey[it] }
        val lost = keys.size - out.count { it != null }
        if (lost > 0) Problems.trace("plan", "Day numbers of a plan code: $lost of ${keys.size} day(s) without numbers (changed since the planner worked them out, or none sent)")
        return out.takeIf { it.any { f -> f != null } }
    }

    /**
     * The key of each day of a multi-day plan code, in tour order (captain „the day is the unit“: the one shared
     * definition – the planner's writer, the phone's readers and the passing on all use this): what decides the day's route,
     * from the code's bytes only. Null = not a readable code, no multi-day tour, or its days are not all given by the code
     * (night marks + tag 9 ends ≠ days − 1: the device works its own ends out, nothing is bound to them).
     *
     * The days are cut at the day borders in tour order: the night marks (tag 5, any kind – a plan point) and the open ends of
     * tag 9 (a place on the leg after their plan point; an end comes after a night mark on the same point and before the next
     * point). A day's key is FNV-1a (32 bit) over these bytes: varint activity (the code's own byte), varint level, varint
     * trails + 1 (0 = none, tag 8), then the day's start border, varint count of plan points strictly inside the day, each of
     * them, and its end border. A point inside the day is: zigzag lat and lon in 1e-5° (the code's ints), zigzag lat and lon
     * remainder to 1e-6° (tag 7; 0 without it), varint pin (0 / 1), then its anchors (tag 7, absolute 1e-6° zigzag pairs):
     * varint count before, them, varint count after, them. A border is its place only – zigzag lat and lon in 1e-5° (a night's
     * plan point: the code's ints; a tag 9 end: its ints) – and the anchors on the day's side of it (a plan point's; an end
     * has none): a start border varint count after + them, an end border varint count before + them. So a grey end turned
     * into a plan point with a night mark at the same 1e-5° place keeps every key (and a pin or the 1e-6° remainder of a
     * border changes none). No index, no day number, no night kind, no grey / blue, no names: a key knows places only.
     */
    fun dayKeys(code: String): List<Long>? = Base64Url.decode(code)?.let(::keysOf)

    /** A day border or point as the key mixes it: 1e-5° ints, 1e-6° remainder, pin, anchors (1e-6° ints) before / after. */
    private class Place(val la: Long, val lo: Long, val rla: Long, val rlo: Long, val pin: Boolean,
                        val before: List<Pair<Long, Long>>, val after: List<Pair<Long, Long>>)

    /** A day border at tour position [at] (a night's point, or an end on the leg after point [at], [seq] = its order). */
    private class Border(val at: Int, val end: Boolean, val seq: Int, val point: Int?, val place: Place)

    private fun keysOf(bytes: ByteArray): List<Long>? = try {
        keysOrNull(bytes)
    } catch (e: IndexOutOfBoundsException) {
        PlanWire.damaged("Day keys of a plan code not readable (damaged code) – its days go without their pieces", e) // cut off
    } catch (e: IllegalArgumentException) {
        PlanWire.damaged("Day keys of a plan code not readable (damaged code) – its days go without their pieces", e) // BrokenBytes / out of range
    }

    private fun keysOrNull(bytes: ByteArray): List<Long>? {
        val (head, fields) = split(bytes) ?: return null
        val r = Wire.In(head)
        r.byte() // version
        val activity = r.byte(); val sac = r.byte()
        val n = r.varint().toInt()
        val la5 = LongArray(n); val lo5 = LongArray(n)
        var lat = 0L; var lon = 0L
        for (i in 0 until n) { lat += r.zigzag(); lon += r.zigzag(); la5[i] = lat; lo5[i] = lon }
        val pins = r.take((n + 7) / 8)
        var days: Int? = null
        val nights = HashSet<Int>()
        var anchorBytes: ByteArray? = null
        var trails = -1L
        var endBytes: ByteArray? = null
        for ((tag, data) in fields) {
            val f = Wire.In(data)
            when (tag) {
                TAG_DAYS -> days = f.varint().takeIf { it in 1..MAX_DAYS }?.toInt()
                TAG_NIGHT -> f.varint().takeIf { it > 0 && it < n - 1 }?.let { nights += it.toInt() }
                TAG_ANCHORS -> anchorBytes = data
                TAG_TRAILS -> trails = if (f.more()) f.varint().takeIf { it in 0L..15L && MarkedTrails.isValid(it.toInt()) } ?: -1L else -1L
                TAG_OPEN_ENDS -> endBytes = data
            }
        }
        val d = days ?: return null
        val ends = endBytes?.let { readOpenEnds(Wire.In(it), n, quiet = true) }.orEmpty()
        if (maxOf(d, nights.size + 1) != nights.size + ends.size + 1) return null
        val exact = anchorBytes?.let { readAnchors(Wire.In(it), la5, lo5) }
        val places = List(n) { i ->
            val pin = pins[i / 8].toInt() and (1 shl (i % 8)) != 0
            val (rla, rlo) = exact?.first?.get(i)?.let { p -> micro(p.lat, 90.0) - la5[i] * 10 to micro(p.lon, 180.0) - lo5[i] * 10 } ?: (0L to 0L)
            val a = exact?.second?.get(i)
            Place(la5[i], lo5[i], rla, rlo, pin, a?.before.orEmpty().map { micro(it.lat, 90.0) to micro(it.lon, 180.0) },
                a?.after.orEmpty().map { micro(it.lat, 90.0) to micro(it.lon, 180.0) })
        }
        fun endPlace(e: OpenEnd) = Place((e.lat * SCALE).roundToLong(), (e.lon * SCALE).roundToLong(), 0, 0, false, emptyList(), emptyList())
        // the borders in tour order: a night at point i before the ends on its leg i → i + 1
        val borders = (nights.map { Border(it, false, 0, it, places[it]) } + ends.mapIndexed { k, e -> Border(e.after, true, k, null, endPlace(e)) })
            .sortedWith(compareBy<Border>({ it.at }, { it.end }, { it.seq }))
        val out = ArrayList<Long>(borders.size + 1)
        for (day in 0..borders.size) {
            val start = borders.getOrNull(day - 1)
            val stop = borders.getOrNull(day)
            val b = Wire.Out()
            b.varint(activity.toLong()); b.varint(sac.toLong()); b.varint(trails + 1)
            fun side(a: List<Pair<Long, Long>>) { b.varint(a.size.toLong()); a.forEach { (x, y) -> b.zigzag(x); b.zigzag(y) } }
            fun inner(p: Place) { b.zigzag(p.la); b.zigzag(p.lo); b.zigzag(p.rla); b.zigzag(p.rlo); b.varint(if (p.pin) 1 else 0); side(p.before); side(p.after) }
            fun border(p: Place, before: Boolean) { b.zigzag(p.la); b.zigzag(p.lo); side(if (before) p.before else p.after) }
            // the start: the trip's first point, a night's point or an end; the first point inside comes after it
            val first = when {
                start == null -> { border(places[0], before = false); 1 }
                start.point != null -> { border(start.place, before = false); start.point + 1 }
                else -> { border(start.place, before = false); start.at + 1 }
            }
            val last = when {
                stop == null -> n - 2
                stop.point != null -> stop.point - 1
                else -> stop.at
            }
            val inside = if (last >= first) first..last else IntRange.EMPTY
            b.varint(inside.count().toLong())
            for (i in inside) inner(places[i])
            border(stop?.place ?: places[n - 1], before = true)
            out += fnv(b.toArray())
        }
        return out
    }

    /** FNV-1a, 32 bit. */
    private fun fnv(bytes: ByteArray): Long {
        var h = 0x811c9dc5L
        for (x in bytes) h = ((h xor (x.toLong() and 0xff)) * 0x01000193L) and 0xffffffffL
        return h
    }

    /** [code] without its derived parts (tags 10 and 11): what sync compares as content. Not readable = [code] as it is. */
    fun withoutDerived(code: String): String {
        val b = Base64Url.decode(code) ?: return code
        val parts = split(b) ?: return code
        if (parts.second.none { it.first in DERIVED }) return code
        val out = Wire.Out()
        parts.first.forEach { out.byte(it.toInt()) }
        for ((tag, data) in parts.second) if (tag !in DERIVED) out.field(tag, data)
        return Base64Url.encode(out.toArray())
    }

    /**
     * [code] with the day numbers (tag 11) of [before], day by day (captain „the day is the unit“): when [code]
     * has none of its own, each of its days takes [before]'s entry with the same day key ([dayKeys]); a day without one
     * (changed, or none sent) gets flag 0 (unknown). How the phone passes the planner's numbers on although it writes its
     * plans itself – it never writes numbers of its own. [code] as it is when no day keeps numbers or it had no room for them.
     */
    fun carryDerived(code: String, before: String?): String {
        if (before == null || before == code) return code
        val b = Base64Url.decode(code) ?: return code
        val parts = split(b) ?: return code
        if (parts.second.any { it.first == TAG_DAY_FACTS }) return code
        val old = Base64Url.decode(before)?.let(::split) ?: return code
        val data = old.second.lastOrNull { it.first == TAG_DAY_FACTS }?.second ?: return code
        val entries = readDayFacts(Wire.In(data)) ?: return code
        val keys = keysOf(b)
        if (keys == null) {
            Problems.trace("plan", "Day numbers not passed on: the changed plan's days are not all given by its code")
            return code
        }
        val byKey = HashMap<Long, DayFacts>()
        for ((k, f) in entries) if (f != null && k !in byKey) byKey[k] = f
        val kept = keys.map { it to byKey[it] }
        val n = kept.count { it.second != null }
        if (n == 0) {
            Problems.trace("plan", "Day numbers not passed on: no day of the plan is the same any more")
            return code
        }
        if (n < keys.size) Problems.trace("plan", "Day numbers passed on for $n of ${keys.size} day(s) – the changed day(s) go without them")
        // the whole code without any retired tag 10, then the numbers
        val out = Wire.Out()
        parts.first.forEach { out.byte(it.toInt()) }
        for ((tag, d) in parts.second) if (tag !in DERIVED) out.field(tag, d)
        out.field(TAG_DAY_FACTS, dayFactsPayload(kept))
        val full = Base64Url.encode(out.toArray())
        if (full.length <= MAX_TEXT) return full
        Problems.trace("plan", "Day numbers not passed on: the plan's code of ${code.length} characters has no room for them")
        return code
    }

    /** A code's bytes cut into its fixed head and its fields (tag, payload); null = damaged. */
    private fun split(bytes: ByteArray): Pair<ByteArray, List<Pair<Int, ByteArray>>>? = try {
        val r = Wire.In(bytes)
        r.byte(); r.byte(); r.byte()
        val n = r.varint()
        require(n in 0..MAX_POINTS.toLong())
        repeat(n.toInt() * 2) { r.varint() }
        r.take(((n + 7) / 8).toInt())
        val head = bytes.copyOf(bytes.size - r.left())
        val fields = ArrayList<Pair<Int, ByteArray>>()
        while (r.more()) {
            val tag = r.varint()
            val len = r.varint()
            require(len in 0..r.left().toLong() && tag in 0..Int.MAX_VALUE.toLong())
            fields += tag.toInt() to r.take(len.toInt())
        }
        head to fields
    } catch (e: IndexOutOfBoundsException) {
        PlanWire.damaged("Fields of a plan code not readable (damaged code) – day keys and day numbers left out", e) // cut off
    } catch (e: IllegalArgumentException) {
        PlanWire.damaged("Fields of a plan code not readable (damaged code) – day keys and day numbers left out", e) // BrokenBytes / out of range
    }

    /** Tag 9's payload; null = nothing to write (a normal plan, no open end known). */
    private fun openEndsField(plan: SharedPlan, points: Int): ByteArray? {
        val ends = plan.openEnds ?: return null
        if (plan.days == null || ends.size >= MAX_DAYS) return null
        if (ends.any { !it.lat.isFinite() || !it.lon.isFinite() || it.after !in 0 until points - 1 }) return null
        val b = Wire.Out()
        b.varint(OPEN_ENDS_FORMAT); b.varint(points.toLong())
        var lat = 0L
        var lon = 0L
        for (e in ends) {
            val la = (e.lat.coerceIn(-90.0, 90.0) * SCALE).roundToLong(); val lo = (e.lon.coerceIn(-180.0, 180.0) * SCALE).roundToLong()
            b.varint(e.after.toLong()); b.zigzag(la - lat); b.zigzag(lo - lon)
            lat = la; lon = lo
        }
        return b.toArray()
    }

    /** Reads tag 9; null = the tag is ignored (another format or point count, damaged; reported unless [quiet]). */
    private fun readOpenEnds(f: Wire.In, points: Int, quiet: Boolean = false): List<OpenEnd>? {
        fun skip(why: String, e: Exception? = null): List<OpenEnd>? = if (quiet) null else ignoredEnds(why, e)
        try {
            if (f.varint() != OPEN_ENDS_FORMAT || f.varint() != points.toLong()) return skip("another format or point count")
            val out = ArrayList<OpenEnd>()
            var lat = 0L
            var lon = 0L
            while (f.more()) {
                val after = f.varint()
                lat += f.zigzag(); lon += f.zigzag()
                val e = OpenEnd(after.coerceIn(0, MAX_POINTS.toLong()).toInt(), lat / SCALE, lon / SCALE)
                if (after !in 0L until points - 1L || e.lat !in -90.0..90.0 || e.lon !in -180.0..180.0 || out.size >= MAX_DAYS ||
                    out.isNotEmpty() && e.after < out.last().after) return skip("out of range")
                out += e
            }
            return out
        } catch (e: IndexOutOfBoundsException) {
            return skip("cut off", e)
        } catch (e: IllegalArgumentException) {
            return skip("damaged", e)
        }
    }

    private fun ignoredEnds(why: String, e: Exception? = null): List<OpenEnd>? {
        Problems.warn("plan", "Open day ends of a plan code ignored ($why) – worked out on this device", e)
        return null
    }

    /** The 1e-5° base of a 1e-6° value; the remainder to the value is then −5…+5. */
    private fun base5(micro: Long): Long = (micro / 10.0).roundToLong()

    /** Tag 7's payload, or null when there is nothing to write (no anchor survives the caps). */
    private fun anchorsField(pts: List<GeoPoint>, anchors: Map<Int, Anchors>): ByteArray? {
        val entries = ArrayList<Pair<Int, Anchors>>()
        var total = 0
        for ((i, a) in anchors.toSortedMap()) {
            if (i !in pts.indices || a.isEmpty || a.before.size > MAX_ANCHORS_SIDE || a.after.size > MAX_ANCHORS_SIDE) continue
            val all = a.before + a.after
            if (all.any { !it.lat.isFinite() || !it.lon.isFinite() }) continue
            if (!pts[i].lat.isFinite() || !pts[i].lon.isFinite()) continue
            val la = micro(pts[i].lat, 90.0); val lo = micro(pts[i].lon, 180.0)
            if (all.any { abs(micro(it.lat, 90.0) - la) > MAX_ANCHOR_DELTA || abs(micro(it.lon, 180.0) - lo) > MAX_ANCHOR_DELTA }) continue
            if (total + a.size > MAX_ANCHORS) break
            total += a.size; entries += i to a
        }
        if (entries.isEmpty()) return null
        val b = Wire.Out()
        b.varint(ANCHORS_FORMAT)
        b.varint(pts.size.toLong())
        for (p in pts) {
            val m = micro(p.lat, 90.0); val n = micro(p.lon, 180.0)
            b.zigzag(m - base5(m) * 10); b.zigzag(n - base5(n) * 10)
        }
        for ((i, a) in entries) {
            val e = Wire.Out()
            e.varint(i.toLong()); e.varint(a.before.size.toLong()); e.varint(a.after.size.toLong())
            var lat = micro(pts[i].lat, 90.0)
            var lon = micro(pts[i].lon, 180.0)
            for (q in a.before + a.after) {
                val la = micro(q.lat, 90.0); val lo = micro(q.lon, 180.0)
                e.zigzag(la - lat); e.zigzag(lo - lon)
                lat = la; lon = lo
            }
            val bytes = e.toArray()
            b.varint(bytes.size.toLong()); bytes.forEach { b.byte(it.toInt()) }
        }
        return b.toArray()
    }

    private fun micro(v: Double, max: Double): Long = (v.coerceIn(-max, max) * SCALE6).roundToLong()

    /**
     * Reads tag 7 over the points' 1e-5° values [la5] / [lo5]: the exact points and the anchors, or null when the whole
     * tag is to be ignored (damaged, other format, other point count). A single bad entry is only dropped.
     */
    private fun readAnchors(f: Wire.In, la5: LongArray, lo5: LongArray): Pair<List<GeoPoint>, Map<Int, Anchors>>? {
        return try {
            val n = la5.size
            if (f.varint() != ANCHORS_FORMAT) return null
            if (f.varint() != n.toLong()) return null
            val la = LongArray(n); val lo = LongArray(n)
            for (i in 0 until n) {
                val rl = f.zigzag(); val ro = f.zigzag()
                if (rl !in -5L..5L || ro !in -5L..5L) return null
                la[i] = la5[i] * 10 + rl; lo[i] = lo5[i] * 10 + ro
            }
            val pts = List(n) { GeoPoint(la[it] / SCALE6, lo[it] / SCALE6) }
            if (pts.any { it.lat !in -90.0..90.0 || it.lon !in -180.0..180.0 }) return null
            val out = HashMap<Int, Anchors>()
            var total = 0L
            while (f.more()) {
                val len = f.varint()
                if (len < 0 || len > f.left()) return null
                val e = Wire.In(f.take(len.toInt()))
                val i = e.varint(); val nb = e.varint(); val na = e.varint()
                if (nb < 0 || na < 0 || nb > e.left() || na > e.left() || (nb + na) * 2 > e.left()) return null // each anchor needs two bytes at least
                total += nb + na
                if (total > MAX_ANCHORS) return null
                if (nb + na == 0L || i !in 0 until n.toLong() || nb > MAX_ANCHORS_SIDE || na > MAX_ANCHORS_SIDE) continue
                val ix = i.toInt()
                var lat = la[ix]
                var lon = lo[ix]
                var ok = true
                val list = ArrayList<GeoPoint>((nb + na).toInt())
                repeat((nb + na).toInt()) {
                    lat += e.zigzag(); lon += e.zigzag()
                    if (abs(lat - la[ix]) > MAX_ANCHOR_DELTA || abs(lon - lo[ix]) > MAX_ANCHOR_DELTA) ok = false
                    list += GeoPoint(lat / SCALE6, lon / SCALE6)
                }
                if (!ok || list.any { it.lat !in -90.0..90.0 || it.lon !in -180.0..180.0 }) continue
                out[ix] = Anchors(list.take(nb.toInt()), list.drop(nb.toInt()))
            }
            pts to out
        } catch (e: IndexOutOfBoundsException) {
            PlanWire.damaged("Exact points and anchors of a plan code ignored (damaged tag 7) – the plan opens without them", e) // cut off
        } catch (e: IllegalArgumentException) {
            PlanWire.damaged("Exact points and anchors of a plan code ignored (damaged tag 7) – the plan opens without them", e) // BrokenBytes / out of range
        }
    }

    /** The link to open [plan] in the web planner at [base] (e.g. "https://…/"). */
    fun link(base: String, plan: SharedPlan): String = base.substringBefore('#') + "#p=" + encode(plan)

    /**
     * The plan in [text]: a link with `#p=` (or `?p=` / `&p=`), `p=<code>` or the bare code; surrounding blanks are
     * ignored. Null when there is no readable plan in it.
     */
    fun parse(text: String): SharedPlan? {
        val t = text.trim()
        if (t.isEmpty() || t.length > MAX_TEXT) return null
        val marker = Regex("""(?:^|[#?&])p=([A-Za-z0-9_-]+)""").find(t)
        val code = marker?.groupValues?.get(1) ?: t.takeIf { it.all(Base64Url::isCodeChar) } ?: return null
        return decode(code)
    }

    /**
     * The plan for a bare [code], or null. [knownTags] = the highest optional field this reader knows (tests: 2 reads as
     * an app before multi-day tours did).
     */
    fun decode(code: String, knownTags: Int = TAG_LAST): SharedPlan? {
        val bytes = Base64Url.decode(code) ?: return null
        return try {
            read(Wire.In(bytes), knownTags)?.let { p ->
                // tag 11 needs the day keys of the code it came in – read here, where the code's bytes are
                if (p.days == null || knownTags < TAG_DAY_FACTS) p
                else split(bytes)?.second?.lastOrNull { it.first == TAG_DAY_FACTS }?.let { (_, data) ->
                    p.copy(dayFacts = factsFor(readDayFacts(Wire.In(data)), keysOf(bytes)))
                } ?: p
            }
        } catch (e: IndexOutOfBoundsException) {
            PlanWire.damaged("Plan code not readable (cut off or damaged) – not opened as a plan", e) // typed by hand, half a QR code
        } catch (e: IllegalArgumentException) {
            PlanWire.damaged("Plan code not readable (cut off or damaged) – not opened as a plan", e) // BrokenBytes / out of range
        }
    }

    private fun read(r: Wire.In, knownTags: Int): SharedPlan? {
        if (r.byte() != VERSION) return null
        val activity = ACTIVITIES.getOrNull(r.byte()) ?: return null
        // T0 from a bike plan: the level means nothing there – read it as the default T2
        val sac = r.byte().let { if (it == 0 && activity != Activity.HIKE) 2 else it }.takeIf { it in 1..5 } ?: return null
        val n = r.varint()
        if (n < 0 || n > MAX_POINTS) return null
        var lat = 0L
        var lon = 0L
        val points = ArrayList<GeoPoint>(n.toInt())
        val la5 = LongArray(n.toInt())
        val lo5 = LongArray(n.toInt())
        repeat(n.toInt()) {
            lat += r.zigzag(); lon += r.zigzag()
            la5[points.size] = lat; lo5[points.size] = lon
            val p = GeoPoint(lat / SCALE, lon / SCALE)
            require(p.lat in -90.0..90.0 && p.lon in -180.0..180.0)
            points += p
        }
        val pinned = HashSet<Int>()
        for (b in 0 until (points.size + 7) / 8) {
            val v = r.byte()
            for (bit in 0 until 8) if (v and (1 shl bit) != 0 && b * 8 + bit < points.size) pinned += b * 8 + bit
        }
        var title: String? = null
        val names = HashMap<Int, String>()
        var days: Int? = null
        var limits = DayLimits.NONE
        val nights = HashMap<Int, NightMark>()
        var description: String? = null
        var anchorBytes: ByteArray? = null
        var trails: Int? = null
        var endBytes: ByteArray? = null
        while (r.more()) {
            val tag = r.varint()
            val len = r.varint()
            require(len in 0..r.left().toLong())
            val f = Wire.In(r.take(len.toInt()))
            when (if (tag > knownTags) -1 else tag.toInt()) {
                TAG_TITLE -> title = clean(f.rest().decodeToString())
                TAG_NAME -> {
                    val i = f.varint()
                    val name = clean(f.rest().decodeToString())
                    if (i >= 0 && i < points.size && name != null) names[i.toInt()] = name
                }
                TAG_DAYS -> days = f.varint().takeIf { it in 1..MAX_DAYS }?.toInt()
                TAG_LIMITS -> limits = DayLimits(limitOf(f.varint(), MAX_LIMIT_MIN), if (f.more()) limitOf(f.varint(), MAX_LIMIT_ASCENT) else null)
                TAG_NIGHT -> {
                    val i = f.varint()
                    val kind = if (f.more()) f.varint() else NIGHT_OVERNIGHT.toLong()
                    val mark = if (kind == NIGHT_HOTEL.toLong()) NightMark(readHotel(f)) else NightMark.OVERNIGHT
                    if (i > 0 && i < points.lastIndex) nights[i.toInt()] = mark
                }
                TAG_DESCRIPTION -> description = cleanText(f.rest().decodeToString())
                TAG_ANCHORS -> anchorBytes = f.rest()
                TAG_TRAILS -> trails = if (f.more()) f.varint().takeIf { it in 0L..15L && MarkedTrails.isValid(it.toInt()) }?.toInt() else null
                TAG_OPEN_ENDS -> endBytes = f.rest()
                TAG_DAY_FACTS -> Unit // read in [decode] with the code's day keys
                TAG_TRIP_FACTS -> Unit // retired: skipped like a newer app's tag
                else -> Unit // a field from a newer app: skip it
            }
        }
        var exact: List<GeoPoint> = points
        var anchors: Map<Int, Anchors> = emptyMap()
        anchorBytes?.let { bytes ->
            readAnchors(Wire.In(bytes), la5, lo5)?.let { (p, a) -> exact = p; anchors = a }
        }
        return SharedPlan(exact, activity, sac, pinned, names, title, days, limits, nights, description, anchors, trails,
            if (days != null) endBytes?.let { readOpenEnds(Wire.In(it), points.size) } else null)
    }

    private fun readHotel(f: Wire.In): Hotel {
        var name: String? = null; var address: String? = null; var link: String? = null
        while (f.more()) {
            val tag = f.varint()
            val len = f.varint()
            require(len in 0..f.left().toLong())
            val text = f.take(len.toInt()).decodeToString()
            when (tag.toInt()) {
                HOTEL_NAME -> name = clean(text)
                HOTEL_ADDRESS -> address = clean(text, MAX_ADDRESS)
                HOTEL_LINK -> link = clean(text, MAX_LINK)
                else -> Unit // a hotel field from a newer app: skip it
            }
        }
        return Hotel(name, address, link)
    }

    private fun limit(v: Int?, max: Int): Int = v?.takeIf { it in 1..max } ?: 0
    private fun limitOf(v: Long, max: Int): Int? = v.takeIf { it in 1..max.toLong() }?.toInt()

    private fun clean(s: String?, max: Int = MAX_NAME): String? =
        s?.filter { it >= ' ' }?.trim()?.take(max)?.trim()?.takeIf { it.isNotEmpty() }

    /** [clean] for a text with paragraphs: line breaks stay (at most two in a row), other control characters go. */
    private fun cleanText(s: String?): String? =
        s?.replace("\r\n", "\n")?.filter { it == '\n' || it >= ' ' }?.replace(Regex("\n{3,}"), "\n\n")?.trim()
            ?.take(MAX_DESCRIPTION)?.trim()?.takeIf { it.isNotEmpty() }
}
