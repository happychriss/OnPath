@file:JvmName("WebApiKt") // one facade with WebApi.kt: the page's exports stay top-level names of the module
@file:JvmMultifileClass
package com.onpath.web

import com.onpath.app.poi.PoiKinds
import com.onpath.app.data.Format
import com.onpath.app.data.Geo
import com.onpath.app.debug.Problems
import com.onpath.app.routing.Activity
import com.onpath.app.routing.DayEnd
import com.onpath.app.routing.DayFacts
import com.onpath.app.routing.DayLimits
import com.onpath.app.routing.DayLine
import com.onpath.app.routing.DayRowText
import com.onpath.app.routing.DayTable
import com.onpath.app.routing.GeoPoint
import com.onpath.app.routing.Hotel
import com.onpath.app.routing.NightMark
import com.onpath.app.routing.OpenEnd
import com.onpath.app.routing.PlanCode
import com.onpath.app.routing.PlanDays
import com.onpath.app.routing.SharedPlan
import com.onpath.app.routing.TourDays
import com.onpath.app.routing.WaypointInsertion
import com.onpath.app.search.RouteNamer
import com.onpath.app.search.SharedPlaceParser
import com.onpath.app.sync.PlanOverview
import com.onpath.app.time.TimeEstimate
import com.onpath.strings.*
import kotlin.math.roundToInt
import org.teavm.jso.JSExport

/**
 * Multi-day tours in the browser planner (docs/design/multi-day-tours.md, stages 2 + 3, owner 2026-11-17): the page
 * only shows – the days, the grey proposals and the rules R1–R7 are the app's shared [PlanDays], the texts its strings
 * (strings_days.xml). The page holds the tour beside its points as a small text ([parseTour]: lines `d N`,
 * `l minutes ascent`, `n index O|H name address link`, `t description`, fields by tab, `\n` `\t` `\\` escaped) and gets
 * it back as JSON ([tourJson]); the routed line is the engine's last plan ([Engine.lastPlanPoints]).
 */
object WebDays {
    /** A tour as the page sends it ([parseTour]); [days] null = a normal plan. */
    class Tour(val days: Int?, val limits: DayLimits, val nights: Map<Int, NightMark>, val description: String?)

    private fun unesc(s: String): String {
        if ('\\' !in s) return s
        val b = StringBuilder(); var k = 0
        while (k < s.length) {
            val c = s[k]
            if (c == '\\' && k + 1 < s.length) {
                when (s[k + 1]) { 'n' -> b.append('\n'); 't' -> b.append('\t'); else -> b.append(s[k + 1]) }
                k += 2
            } else { b.append(c); k++ }
        }
        return b.toString()
    }

    /** The page's tour text; never throws (a broken line is left out). */
    fun parseTour(text: String): Tour {
        var days: Int? = null; var limits = DayLimits.NONE; var desc: String? = null
        val nights = HashMap<Int, NightMark>()
        for (line in text.split('\n')) {
            val f = line.split('\t')
            try {
                when (f[0]) {
                    "d" -> days = f[1].toInt().coerceIn(1, PlanCode.MAX_DAYS)
                    "l" -> limits = DayLimits(f.getOrNull(1)?.toIntOrNull()?.takeIf { it > 0 }, f.getOrNull(2)?.toIntOrNull()?.takeIf { it > 0 })
                    "n" -> {
                        val i = f[1].toInt()
                        val txt = { k: Int -> f.getOrNull(k)?.let { unesc(it) }?.trim()?.ifEmpty { null } }
                        nights[i] = if (f.getOrNull(2) == "H") NightMark(Hotel(txt(3), txt(4), txt(5))) else NightMark.OVERNIGHT
                    }
                    "t" -> desc = f.getOrNull(1)?.let { unesc(it) }?.ifBlank { null }
                }
            } catch (e: Exception) {
                Problems.warn("days", "A line of the page's tour was not read: ${line.take(40)}", e)
            }
        }
        return Tour(days, limits, nights, desc)
    }

    /** The page's plan with its tour ([tour] = the tour text, "" = a normal plan). */
    fun plan(points: String, activity: String, sac: Int, pinned: String, names: String, title: String, tour: String): SharedPlan {
        val t = parseTour(tour)
        val pts = Engine.parsePoints(points)
        return SharedPlan(pts, Activity.valueOf(activity), sac, Engine.parseIndices(pinned), Engine.parseNames(names), title.ifBlank { null },
            t.days, t.limits, if (t.days == null) emptyMap() else PlanDays.clean(pts, t.nights), t.description)
    }

    /** The tour of [p] as JSON for the page, "null" for a normal plan. */
    fun tourJson(p: SharedPlan): String {
        val d = p.days ?: return "null"
        fun s(v: String?) = v?.let { Engine.str(it) } ?: "null"
        return buildString {
            append("{\"days\":").append(d)
            append(",\"limits\":{\"timeMin\":").append(p.limits.maxTimeMin ?: "null").append(",\"ascentM\":").append(p.limits.maxAscentM ?: "null").append('}')
            append(",\"nights\":").append(p.nights.toSortedMap().entries.joinToString(",", "{", "}") { (i, m) ->
                Engine.str(i.toString()) + ":{\"hotel\":" + (m.hotel?.let { h -> "{\"name\":" + s(h.name) + ",\"address\":" + s(h.address) + ",\"link\":" + s(h.link) + "}" } ?: "null") + "}"
            })
            append(",\"description\":").append(s(p.description))
            append('}')
        }
    }

    /** A rule's answer: the whole plan (points, pins, names, tour) – the page takes it as one undo step. */
    private fun planOut(p: SharedPlan, dayAdded: Boolean = false, index: Int = -1): String = buildString {
        append("{\"points\":"); append(p.points.joinToString(",", "[", "]") { "[" + Engine.num(it.lat, 6) + "," + Engine.num(it.lon, 6) + "]" })
        append(",\"pinned\":").append(p.pinned.sorted().joinToString(",", "[", "]"))
        append(",\"names\":").append(p.names.toSortedMap().entries.joinToString(",", "{", "}") { Engine.str(it.key.toString()) + ":" + Engine.str(it.value) })
        append(",\"tour\":").append(tourJson(p))
        append(",\"dayAdded\":").append(dayAdded)
        append(",\"index\":").append(index)
        append('}')
    }

    /** The last [DayLine] (one per routed line: its times are worked out once – the days box asks at every key). */
    private var lineMemo: Triple<List<GeoPoint>, String, DayLine>? = null

    private fun line(p: SharedPlan): DayLine? {
        val pts = Engine.lastPlanPoints(p.points, p.activity, p.sac)?.takeIf { it.size >= 2 } ?: return null
        val f = WebPace.factors(p.activity)
        val key = p.activity.name + (0 until com.onpath.app.time.PaceModel.GROUPS).joinToString(",") { f[it].toString() }
        lineMemo?.let { (l, k, d) -> if (l === pts && k == key) return d }
        return DayLine.of(pts, p.activity, f).also { lineMemo = Triple(pts, key, it) }
    }

    private fun pointAt(p: SharedPlan, l: DayLine) = WaypointInsertion.routeIndices(p.points, l.points)

    /** The line point nearest [lat] / [lon]. */
    private fun nearestLine(l: DayLine, lat: Double, lon: Double): Int =
        l.points.indices.minByOrNull { Geo.distance(lat, lon, l.points[it].lat, l.points[it].lon) } ?: 0

    /**
     * The trip's head „Gesamte Reise“: „33,5 km · 1 h 30 min · ↑ 18 m · ↓ 58 m“ – length and descent along the same line as
     * the days; time and ascent the sum of the shown days ([PlannedNumbers.trip]), so head and „Gesamt“ add up the same.
     */
    internal fun wholeTrip(l: DayLine, days: List<com.onpath.app.routing.TourDay>): String {
        val n = l.distM.lastIndex
        val t = com.onpath.app.routing.PlannedNumbers.trip(days, l.timeS[n], l.upM[n])
        return Format.distance(l.distM[n]) + " · " + com.onpath.app.routing.PlannedNumbers.shown(t.timeS) + " · ↑ " +
            Format.meters(t.ascentM) + " · ↓ " + Format.meters(l.downM[n])
    }

    private fun stats(dist: Double, up: Double, time: Double) =
        Format.distance(dist) + " · ↑ " + Format.meters(up) + " · " + Format.duration(TimeEstimate.round(time))

    private fun limitsText(l: DayLimits): String = listOfNotNull(
        l.maxTimeMin?.let { Format.duration(it * 60.0) }, l.maxAscentM?.let { "↑ " + Format.meters(it.toDouble()) }).joinToString(" · ")

    /**
     * The days of the page's plan for the overview, the days box and the map (rows, day ends, totals, per day, the
     * limits' suggestion, whether "−" may be used). `{"routed":false}` until the engine planned these points.
     */
    fun view(points: String, activity: String, sac: Int, pinned: String, names: String, tour: String): String = try {
        val p = plan(points, activity, sac, pinned, names, "", tour)
        val l = line(p)
        if (l == null) "{\"routed\":false}" else viewJson(p, l)
    } catch (e: Exception) {
        Problems.error("days", "The days of the tour were not worked out", e)
        "{\"routed\":false}"
    }

    /**
     * The day rows' grey „von – nach“ (owner 2026-11-21, variant A – the app's MultiDaySlice.daysUi): one per day of
     * [dayEnds] (null = the finish), null unless both ends are known. RAW names only – a plan point's own name, its
     * hotel's name (or address), the place near it ([nameNear]) –, never a km position or „Start“ / „Ziel“; the map's
     * night markers keep their own names (viewJson's endNames).
     */
    internal fun rowPlaces(p: SharedPlan, dayEnds: List<DayEnd?>, first: GeoPoint, finish: GeoPoint, nameNear: (GeoPoint) -> String?): List<String?> {
        fun named(s: String?) = s?.trim()?.takeIf { it.isNotEmpty() }
        fun rawAt(index: Int?, g: GeoPoint): String? =
            (index?.let { i -> named(p.names[i]) ?: p.nights[i]?.hotel?.let { h -> named(h.name) ?: named(h.address) } }) ?: named(nameNear(g))
        // a hotel with its own name, stop name or address (not a place found nearby) – the app's MultiDaySlice isHotel:
        // at the day's only known end it reads „ab …“ / „bis …“ (owner 2026-11-21)
        fun hotelAt(index: Int?): Boolean = index != null &&
            p.nights[index]?.hotel?.let { h -> named(p.names[index]) ?: named(h.name) ?: named(h.address) } != null
        val idx = listOf<Int?>(0) + dayEnds.map { e -> if (e == null) p.points.lastIndex else e.planIndex }
        val at = listOf(rawAt(0, first)) + dayEnds.map { e -> if (e == null) rawAt(p.points.lastIndex, finish) else rawAt(e.planIndex, e.point) }
        return dayEnds.indices.map { k -> DayRowText.places(at[k], at[k + 1], hotelAt(idx[k]), hotelAt(idx[k + 1])) }
    }

    private fun viewJson(p: SharedPlan, l: DayLine): String {
        val at = pointAt(p, l)
        val n = p.days ?: 1
        val td: TourDays = PlanDays.of(l, at, n, p.limits, p.nights)
        val places = try { WebSearch.places() } catch (e: Exception) { Problems.warn("days", "No place names for the day ends", e); emptyList() }
        fun placeName(g: GeoPoint): String? {
            val dLat = Geo.degLat(5000.0); val dLon = Geo.degLon(5000.0, g.lat.coerceIn(-80.0, 80.0))
            val near = places.filter { it.lat in g.lat - dLat..g.lat + dLat && it.lon in g.lon - dLon..g.lon + dLon }
            return RouteNamer.placeAt(g, near)
        }
        val last = p.points.lastIndex
        val ends = td.days.mapNotNull { it.end }
        val endNames = ends.map { e ->
            e.planIndex?.let { p.names[it] } ?: placeName(e.point) ?: Txt.s(Res.string.days_km_at, Format.number(e.alongM / 1000, if (e.alongM < 10_000) 1 else 0))
        }
        val rowPlaces = rowPlaces(p, td.days.map { it.end }, l.points.first(), l.points.last(), ::placeName)
        val total = l.distM.last(); val up = l.upM.last(); val time = l.timeS.last()
        val days = td.days.size.coerceAtLeast(1)
        // the day table (owner 2026-11-27, the shared DayTable): aligned cells with units, running total, total row
        val cells = DayTable.rows(td.days)
        val sum = DayTable.total(td.days)
        fun cellsJson(c: DayTable.Cells) = "{\"km\":" + Engine.str(c.km) + ",\"sum\":" + (c.sum?.let { Engine.str(it) } ?: "null") +
            ",\"up\":" + Engine.str(c.up) + ",\"time\":" + Engine.str(c.time) + ",\"overTime\":" + c.overTime +
            ",\"overAscent\":" + c.overAscent + "}"
        // the plan points of each day (the open day's list): those along the line within the day, its ends included
        val pointAlong = at.map { i -> l.distM[i.coerceIn(0, l.distM.lastIndex)] }
        return buildString {
            append("{\"routed\":true,\"days\":").append(td.days.size)
            append(",\"canRemove\":").append(PlanDays.canRemoveDay(p))
            append(",\"suggested\":").append(td.suggestedDays ?: "null")
            append(",\"suggestedText\":").append(td.suggestedDays?.let { Engine.str(Txt.s(Res.string.days_suggested, it)) } ?: "null")
            append(",\"countText\":").append(Engine.str(Txt.p(Res.plurals.days_count, td.days.size, td.days.size)))
            val trip = com.onpath.app.routing.PlannedNumbers.trip(td.days, time, up)
            append(",\"totals\":").append(Engine.str(Format.distance(total) + " · ↑ " + Format.meters(trip.ascentM) + " · " +
                com.onpath.app.routing.PlannedNumbers.shown(trip.timeS)))
            // My routes' row of this trip (planstats.ts): the same sums, already shown – never rounded again
            append(",\"tripTimeS\":").append(Engine.num(trip.timeS)).append(",\"tripUpM\":").append(Engine.num(trip.ascentM))
            append(",\"perDay\":").append(Engine.str(Txt.s(Res.string.days_per_day, stats(total / days, up / days, time / days))))
            append(",\"limits\":").append(if (p.limits.isNone) "null" else Engine.str(Txt.s(Res.string.days_limits_line, limitsText(p.limits))))
            append(",\"totalM\":").append(Engine.num(total, 1))
            append(",\"whole\":").append(Engine.str(wholeTrip(l, td.days)))
            append(",\"rows\":[")
            td.days.forEachIndexed { k, d ->
                if (k > 0) append(',')
                append("{\"n\":").append(d.number)
                append(",\"day\":").append(Engine.str(DayRowText.day(d.number)))
                append(",\"places\":").append(rowPlaces[k]?.let { Engine.str(it) } ?: "null")
                append(",\"stats\":").append(Engine.str(stats(d.distanceM, d.ascentM, d.timeS)))
                append(",\"fromM\":").append(Engine.num(d.fromM, 1)).append(",\"toM\":").append(Engine.num(d.toM, 1))
                append(",\"kind\":").append(d.end?.let { Engine.str(it.kind.name) } ?: "null")
                append(",\"plan\":").append(d.end?.planIndex ?: "null")
                // R8: above a limit per day – the values orange (the symbol and the colour say it, no text line)
                append(",\"over\":").append(d.over.isNotEmpty())
                append(",\"cells\":").append(cellsJson(cells[k]))
                append(",\"overLine\":").append(DayTable.overLine(d, p.limits)?.let { Engine.str(it) } ?: "null")
                append(",\"km\":").append(Engine.str(Format.distance(d.distanceM)))
                append(",\"up\":").append(Engine.str("↑ " + Format.meters(d.ascentM)))
                append(",\"down\":").append(Engine.str("↓ " + Format.meters(d.descentM)))
                append(",\"time\":").append(Engine.str(Format.duration(TimeEstimate.round(d.timeS))))
                append(",\"points\":[").append(pointAlong.indices.filter { i -> pointAlong[i] >= d.fromM - 1 && pointAlong[i] <= d.toM + 1 }.joinToString(",")).append(']')
                append('}')
            }
            append("],\"total\":").append(cellsJson(sum)).append(",\"totalLabel\":").append(Engine.str(DayTable.totalLabel()))
            append(",\"ends\":[")
            ends.forEachIndexed { k, e ->
                if (k > 0) append(',')
                append("{\"night\":").append(k + 1).append(",\"kind\":").append(Engine.str(e.kind.name))
                append(",\"lat\":").append(Engine.num(e.point.lat, 6)).append(",\"lon\":").append(Engine.num(e.point.lon, 6))
                append(",\"plan\":").append(e.planIndex ?: "null").append(",\"alongM\":").append(Engine.num(e.alongM, 1))
                append(",\"name\":").append(Engine.str(endNames[k]))
                append('}')
            }
            append("]}")
        }
    }

    /**
     * One rule on the page's plan (each one undo step on the page): `start` (N = [n]), `setDays` (N = [n]), `addNight`
     * (R1 / R7 at the line point nearest [lat] / [lon]), `addNightAt` (R1 on plan point [n]), `removeNight` (plan point [n]), `setHotel` (R3: plan point [n]
     * – or, [n] < 0, the grey proposal at the line point nearest [text]'s 4th / 5th field: R1 + R3 –, the hotel at
     * [lat] / [lon], [text] = "name\taddress\tlink\t…"), `removeHotel` (R4, plan point [n]), `afterEdit` (R6: the points
     * changed to [text] = "lat,lon;…"; marks follow, a dragged night stays one), `placeNight` (a found place as a night,
     * [placeNight]), `moveNight` (plan point [n]'s Übernachtung dragged to [lat] / [lon] along its route, [moveNight]). The whole new plan as JSON, or "null" when nothing changes (not
     * possible, not routed yet).
     */
    fun rule(op: String, points: String, activity: String, sac: Int, pinned: String, names: String, tour: String,
             n: Int, lat: Double, lon: Double, text: String): String = try {
        val p = plan(points, activity, sac, pinned, names, "", tour)
        when (op) {
            "start" -> planOut(PlanDays.start(p, n))
            "setDays" -> PlanDays.setDays(p, n)?.let { planOut(it) } ?: "null"
            // the activity / T level / pace / marked trails changed: N follows the limits (owner 2026-11-27, 40 days stayed)
            "followLimits" -> line(p)?.let { l -> PlanDays.followLimits(p, l, pointAt(p, l)).takeIf { it != p }?.let { planOut(it) } } ?: "null"
            "removeNight" -> if (p.nights.containsKey(n)) planOut(PlanDays.removeNight(p, n)) else "null"
            "afterEdit" -> planOut(PlanDays.afterEdit(p, Engine.parsePoints(text)))
            "addNight" -> line(p)?.let { l -> addNight(p, l, nearestLine(l, lat, lon)) } ?: "null"
            // „Übernachtung hier“ in a plan point's menu (owner 2026-11-18): R1 on that point itself – its own line
            // index, so a route that passes the spot twice still marks this point; never the start or the finish
            "addNightAt" -> if (n <= 0 || n >= p.points.lastIndex || p.nights.containsKey(n)) "null"
                else line(p)?.let { l -> pointAt(p, l).getOrNull(n)?.let { addNight(p, l, it) } } ?: "null"
            "removeHotel" -> {
                val l = line(p)
                if (l == null || p.nights[n]?.isHotel != true) "null"
                else planOut(PlanDays.removeHotel(p, n, l.points, pointAt(p, l)), index = n)
            }
            "setHotel" -> {
                val f = text.split('\t')
                val hotel = Hotel(f.getOrNull(0)?.trim()?.ifEmpty { null }?.take(PlanCode.MAX_NAME),
                    f.getOrNull(1)?.trim()?.ifEmpty { null }?.take(PlanCode.MAX_ADDRESS), f.getOrNull(2)?.trim()?.ifEmpty { null }?.take(PlanCode.MAX_LINK))
                var base = p; var index = n; var added = false
                if (n < 0) {
                    val l = line(p) ?: return "null"
                    val e = addNightPlan(p, l, nearestLine(l, f.getOrNull(3)?.toDoubleOrNull() ?: lat, f.getOrNull(4)?.toDoubleOrNull() ?: lon)) ?: return "null"
                    base = e.first; index = e.second; added = e.third
                }
                val r = PlanDays.setHotel(base, index, hotel, GeoPoint(lat, lon))
                planOut(r.plan, added || r.dayAdded, index)
            }
            "placeNight" -> placeNight(p, n, GeoPoint(lat, lon), text)
            // a blue night dragged along its route: [text] = how near the line a drop snaps (m)
            "moveNight" -> moveNight(p, n, GeoPoint(lat, lon), text.toDoubleOrNull() ?: 0.0)
            else -> "null"
        }
    } catch (e: Exception) {
        Problems.error("days", "Tour rule $op failed", e)
        "null"
    }

    /**
     * „Als Übernachtung“ in a found place's / POI's menu of a multi-day tour (owner 2026-11-26 night, replacing „Hotel für
     * diese Tour“ and its „Welche Nacht?“ box): the place goes into the plan where a stop fits ([stop] = the page's
     * placeMenu „stop“ – WaypointInsertion, never behind the goal), pinned and named, and ends that day –
     * [PlanDays.nightAtPlace] (a lodging, [text] = "name\t…\t…\t1", is a hotel at once). A plan point on the place already
     * (within [PlanDays.SAME_POINT_M]) takes the night itself. "null" when nothing changes (start, finish, a point with a
     * mark). No line needed – the caller routes the new legs.
     */
    internal fun placeNight(p: SharedPlan, stop: Int, place: GeoPoint, text: String): String {
        val f = text.split('\t')
        val name = f.getOrNull(0)?.trim()?.ifEmpty { null }?.take(PlanCode.MAX_NAME)
        val lodging = PoiKinds.isLodging(f.getOrNull(3)?.trim()) // the shared „Übernachten“ set (hotel, guest house, hostel, hut, bivouac, camping)
        val here = p.points.indices.filter { Geo.distance(p.points[it], place) <= PlanDays.SAME_POINT_M }
            .minByOrNull { Geo.distance(p.points[it], place) }
        val (base, index) = if (here != null) p to here else {
            if (stop <= 0 || stop > p.points.lastIndex) return "null"
            val moved = PlanDays.afterEdit(p, p.points.take(stop) + place + p.points.drop(stop))
            moved.copy(pinned = moved.pinned + stop, names = if (name != null) moved.names + (stop to name) else moved.names) to stop
        }
        val r = PlanDays.nightAtPlace(base, index, lodging, name)
        return if (r.plan === base) "null" else planOut(r.plan, r.dayAdded, index)
    }

    /** R1 at line point [at]: the plan, the marked point's index, whether a day was added; null = not possible. */
    private fun addNightPlan(p: SharedPlan, l: DayLine, at: Int): Triple<SharedPlan, Int, Boolean>? {
        val r = PlanDays.addNight(p, l.points, pointAt(p, l), at)
        if (r.plan === p || r.plan.nights == p.nights && r.plan.points == p.points) return null
        val spot = l.points[at]
        val index = r.plan.nights.keys.filter { it !in p.nights || r.plan.points.size != p.points.size }
            .minByOrNull { Geo.distance(r.plan.points[it], spot) } ?: return null
        return Triple(r.plan, index, r.dayAdded)
    }

    private fun addNight(p: SharedPlan, l: DayLine, at: Int): String =
        addNightPlan(p, l, at)?.let { (q, i, added) -> planOut(q, added, i) } ?: "null"

    /**
     * "Hotel hinterlegen" with a pasted text (a Google Maps link, a Booking link, an address – the app's shared-place
     * reader, [SharedPlaceParser]): `{"lat","lon"}` when the text holds the place, the name / address it says, the link
     * to keep, and `search` = what to look for in the planner's search when there is no position. "null" = nothing.
     */
    fun hotelText(text: String): String = try {
        val t = text.trim()
        val url = Regex("""(?i)\bhttps?://\S+""").find(t)?.value
        val booking = url?.takeIf { Regex("""(?i)^https?://([a-z0-9-]+\.)*booking\.com/""").containsMatchIn(it) }
        val sp = SharedPlaceParser.fromText(t)
        // a Booking link holds no position: its hotel's name is in the path (/hotel/it/gasthof-krone.de.html)
        val bookingName = booking?.let { u ->
            Regex("""/hotel/[a-z]{2}/([a-z0-9-]+)""", RegexOption.IGNORE_CASE).find(u)?.groupValues?.get(1)
                ?.split('-')?.filter { it.isNotEmpty() }?.joinToString(" ") { w -> w.replaceFirstChar { it.uppercase() } }
        }
        val name = bookingName ?: sp?.name
        val address = sp?.address
        val search = when {
            sp?.hasPoint == true -> null
            bookingName != null -> bookingName
            sp != null -> sp.searchTexts().firstOrNull()
            url == null -> t.ifEmpty { null }
            else -> null
        }
        if (sp?.hasPoint != true && search == null) "null" else buildString {
            fun s(v: String?) = v?.let { Engine.str(it) } ?: "null"
            append("{\"lat\":").append(if (sp?.hasPoint == true) Engine.num(sp.lat!!, 6) else "null")
            append(",\"lon\":").append(if (sp?.hasPoint == true) Engine.num(sp.lon!!, 6) else "null")
            append(",\"name\":").append(s(name)).append(",\"address\":").append(s(address))
            append(",\"link\":").append(s(url?.take(PlanCode.MAX_LINK))).append(",\"search\":").append(s(search)).append('}')
        }
    } catch (e: Exception) {
        Problems.warn("days", "A pasted hotel text was not read", e)
        "null"
    }

    /** The plan code of the page's plan with its tour (Save, the link, Zuletzt – the app's [PlanCode]). */
    fun planCode(points: String, activity: String, sac: Int, pinned: String, names: String, title: String, tour: String, anchors: String = "",
                 trails: Int = -1, ends: String = "", facts: Boolean = false): String =
        Engine.codeOrEmpty(Engine.withAnchors(withOpenEnds(plan(points, activity, sac, pinned, names, title, tour).copy(trails = Engine.trailsOf(trails)),
            readEnds(ends), facts), anchors))

    /** The open ends as a small text for the page to carry ("after,lat,lon;…", 1e-6°), null for none. */
    fun endsText(ends: List<OpenEnd>?): String? = ends?.joinToString(";") { "${it.after},${Engine.num(it.lat, 6)},${Engine.num(it.lon, 6)}" }

    /** [endsText] read back; null for none or anything broken (the receiver then works the days out itself). */
    internal fun readEnds(text: String): List<OpenEnd>? = if (text.isBlank()) null else try {
        text.split(';').map { e -> e.split(',').let { OpenEnd(it[0].toInt(), it[1].toDouble(), it[2].toDouble()) } }
    } catch (e: Exception) {
        Problems.warn("days", "The carried open day ends are not readable – the code goes without them", e); null
    }

    /**
     * [p] with the open day ends the page shows (PlanCode tag 9, owner 2026-11-29 21:43: the trip's days are the planner's
     * days, the phone takes them as they are – it sets none of its own). Only for a trip of 2+ days whose line is routed;
     * before that the receiver works the days out itself. The planner never reads them back: it always works them out.
     */
    internal fun withOpenEnds(p: SharedPlan, carried: List<OpenEnd>? = null, facts: Boolean = false): SharedPlan {
        val n = p.days ?: return p
        if (n < 2) return p
        // not routed here (a stored plan shared from Meine Touren): the ends it came with, as they are
        val l = line(p) ?: return p.copy(openEnds = carried)
        val at = pointAt(p, l)
        val days = PlanDays.of(l, at, n, p.limits, p.nights)
        // the day numbers only where the code leaves this page (Save, a link – [facts]): the page compares its own codes
        // with each other (saved or not, Zuletzt twins), and derived numbers must never make two equal plans differ
        return p.copy(openEnds = PlanDays.openEnds(days, at), dayFacts = if (facts) dayFacts(p, l, days) else null)
    }

    /**
     * The numbers of each day as this page worked them out (plan code tag 11 by day key, captain 2026-12-05): a day that
     * touches a stretch without a route (a straight leg: no way found, not routed) has none (rule 2); null = the line is
     * not this plan's.
     */
    internal fun dayFacts(p: SharedPlan, l: DayLine, days: TourDays): List<DayFacts?>? {
        val legs = Engine.lastPlanFor(p.points)?.legs ?: return null
        val gaps = straightRanges(l, legs)
        return days.days.map { d ->
            if (gaps.any { (s, e) -> e > d.fromM + 1 && s < d.toM - 1 }) null
            else DayFacts(d.distanceM.roundToInt(), d.ascentM.roundToInt(), d.descentM.roundToInt(), d.timeS.roundToInt())
        }
    }

    /** The straight legs of [legs] as metres along [l] (from, to). */
    private fun straightRanges(l: DayLine, legs: List<com.onpath.app.routing.PlannedLeg>): List<Pair<Double, Double>> {
        val out = ArrayList<Pair<Double, Double>>()
        var cursor = 0
        for (leg in legs) {
            val first = leg.points.firstOrNull() ?: continue
            val last = leg.points.last()
            val a = indexFrom(l, first, cursor)
            val b = indexFrom(l, last, a)
            if (leg.straight) out += l.distM[a] to l.distM[b]
            cursor = b
        }
        return out
    }

    /** The first line index at or after [from] that is [g] (within 1 m), else [from]. */
    private fun indexFrom(l: DayLine, g: GeoPoint, from: Int): Int {
        for (i in from until l.points.size) if (Geo.distance(g, l.points[i]) < 1.0) return i
        return from
    }

    /**
     * The overview line for the sync item of [code] (field 13, [PlanOverview.makeDays]; captain 2026-12-05 „the day is the
     * unit“): this page's routed line cut into the days of [code] – at its night marks and its open ends (tag 9), as
     * [PlanDays.of] places them – each day's piece with a gap at every straight leg (rule 2); null when the shown plan is not
     * [code]'s (another plan, not routed yet), it is no multi-day tour or nothing is routed.
     */
    fun overview(code: String): String? {
        val p = PlanCode.decode(code) ?: return null
        val n = p.days ?: 1
        if (n < 2) return null
        // the code's points are 1e-5° / 1e-6° – the page's routed plan within that ([Engine.lastResultNear])
        val r = Engine.lastResultNear(p.points)?.takeIf { it.activity == p.activity && it.sac == p.sac } ?: return null
        val linePts = r.route.points.takeIf { it.size >= 2 } ?: return null
        val l = DayLine.of(linePts, p.activity, WebPace.factors(p.activity))
        val legs = r.route.legs
        val at = pointAt(p, l)
        val days = PlanDays.of(l, at, n, p.limits, p.nights, p.openEnds)
        // per line segment i → i + 1: on a straight leg (no route there – a gap, never in the line)
        val straight = BooleanArray(maxOf(l.points.size - 1, 0))
        for ((s0, e0) in straightRanges(l, legs)) for (i in straight.indices) if (l.distM[i] >= s0 - 1 && l.distM[i + 1] <= e0 + 1) straight[i] = true
        var from = 0
        val pieces = days.days.map { d ->
            val to = (d.end?.lineIndex ?: l.lastIndex).coerceIn(from, l.lastIndex)
            val segs = ArrayList<List<GeoPoint>>()
            var cur = ArrayList<GeoPoint>()
            for (i in from until to) {
                if (straight[i]) { if (cur.size >= 2) segs += cur; cur = ArrayList(); continue }
                if (cur.isEmpty()) cur += l.points[i]
                if (cur.last() != l.points[i + 1]) cur += l.points[i + 1]
            }
            if (cur.size >= 2) segs += cur
            from = to
            segs
        }
        return PlanOverview.makeDays(code, pieces)
    }

    /** The widest snap of a dragged night onto the line (the page sends its own, a few pixels as metres). */
    private const val MAX_SNAP_M = 2_000.0

    /**
     * An Übernachtung dragged along its route (captain 2026-12-05, stage 1 – docs/team/items/2026-12-05-long-trips-the-day-
     * is-the-unit.md): a blue night (no hotel) dropped within [tolM] of the routed line between its two neighbours goes
     * onto that line point ([snapAlong]); its two legs are joined and cut there ([Engine.moveCut]) – nothing routed, the
     * line the same, only the day border moves. Like the page's drag it is no longer pinned or named. "null" for anything
     * else – a hotel, a plain point, past a neighbour, beside the line, out and back on the same way, a detour point on
     * the stretch, a leg not known –: the page drags it as before (routed). Grey day ends never come here (R7, addNight).
     */
    private fun moveNight(p: SharedPlan, n: Int, drop: GeoPoint, tolM: Double): String {
        if (n <= 0 || n >= p.points.lastIndex) return "null"
        val mark = p.nights[n] ?: return "null"
        if (mark.isHotel) return "null"
        val l = line(p) ?: return "null"
        val at = pointAt(p, l)
        val from = at[n - 1]; val to = at[n + 1]
        val k = snapAlong(l.points, from, to, drop, tolM.coerceIn(1.0, MAX_SNAP_M))
        if (k < 0) return "null"
        val moved = Engine.moveCut(p.points, n, l.points[k], p.activity, p.sac) ?: return "null"
        val q = PlanDays.afterEdit(p, p.points.toMutableList().also { it[n] = moved })
        return planOut(q.copy(pinned = q.pinned - n, names = q.names - n), index = n)
    }

    /**
     * The line point a drop at [at] snaps to: the segments of [line] within [tolM] of it must form ONE stretch (out and
     * back on the same way, or the line passing twice: never guessed) that lies between the line points [from] and [to];
     * its line point nearest [at], strictly between them. -1 = none.
     */
    internal fun snapAlong(line: List<GeoPoint>, from: Int, to: Int, at: GeoPoint, tolM: Double): Int {
        var runs = 0; var prev = -2; var first = -1; var last = -1
        for (i in 0 until line.lastIndex) {
            if (Geo.distanceToSegment(at, line[i], line[i + 1]) > tolM) continue
            if (prev != i - 1) { runs++; first = i }
            prev = i; last = i + 1
        }
        if (runs != 1 || first < from || last > to) return -1
        return (maxOf(first, from + 1)..minOf(last, to - 1)).minByOrNull { Geo.distance(line[it], at) } ?: -1
    }
}

// ---- multi-day tours (WebDays.kt, docs/design/multi-day-tours.md stages 2 + 3, session „mehrtage“ 2026-11-17) ----
// [tour] = the page's tour text (WebDays.parseTour), "" = a normal plan
@JSExport fun planCodeTour(points: String, activity: String, sac: Int, pinned: String, names: String, title: String, tour: String, anchors: String,
                          trails: Int, ends: String, facts: Boolean): String =
    WebDays.planCode(points, activity, sac, pinned, names, title, tour, anchors, trails, ends, facts)
@JSExport fun daysView(points: String, activity: String, sac: Int, pinned: String, names: String, tour: String): String =
    WebDays.view(points, activity, sac, pinned, names, tour)
@JSExport fun daysRule(op: String, points: String, activity: String, sac: Int, pinned: String, names: String, tour: String,
                       n: Int, lat: Double, lon: Double, text: String): String =
    WebDays.rule(op, points, activity, sac, pinned, names, tour, n, lat, lon, text)
@JSExport fun hotelText(text: String): String = WebDays.hotelText(text)
