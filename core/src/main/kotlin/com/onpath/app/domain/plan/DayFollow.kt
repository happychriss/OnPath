package com.onpath.app.domain.plan

import com.onpath.app.data.Geo
import com.onpath.app.routing.Anchors
import com.onpath.app.routing.DayEndKind
import com.onpath.app.routing.GeoPoint
import com.onpath.app.routing.NightMark
import com.onpath.app.routing.OpenEnd
import com.onpath.app.routing.PlanDays
import com.onpath.app.routing.SharedPlan
import com.onpath.app.routing.TourDays

/**
 * The days [first] … [last] (1 …, of [total]) of a multi-day tour taken out as a plan of their own ([DayFollow.part]):
 * [points] with their [pinned] / [names] / [nights] by index. The whole plan's points [from] … [to] are its middle; a
 * grey day end (a worked-out proposal, no plan point) is put in as [startAdded] / [endAdded] – the day's start or
 * destination. [startLine] / [endLine] = where the days start / end on the whole route line it was taken from
 * ([DayFollow.splice]).
 */
data class DayPart(
    val first: Int,
    val last: Int,
    val total: Int,
    val points: List<GeoPoint>,
    val pinned: Set<Int>,
    val names: Map<Int, String>,
    val nights: Map<Int, NightMark>,
    val from: Int,
    val to: Int,
    val startAdded: GeoPoint?,
    val endAdded: GeoPoint?,
    val startLine: Int,
    val endLine: Int,
    /**
     * The hidden via points of [points] by index. The sides facing out of the day are not here: the day's first point has
     * no `before`, its last no `after` (an added start or end sits between them and their point).
     */
    val anchors: Map<Int, Anchors> = emptyMap(),
) {
    /** "Tag 2" or "Tag 3–4" – the same in Navigate's top card ("Tag 4 von 6"). */
    val single: Boolean get() = first == last
}

/**
 * Following a day of a multi-day tour (docs/design/multi-day-tours.md §3 "Phone", §5; owner 2026-11-17: „Einen Tag
 * werden wir immer auswählen“): the picked day(s) become a normal plan ([part]); every edit of that plan ("Planen" while
 * riding, #14) goes back into the whole tour ([writeBack]), the night marks follow their points ([PlanDays.afterEdit]);
 * saving stores the whole tour with the day's new line in place of the old one ([splice]). Pure – `DayFollowTest`.
 */
object DayFollow {
    /**
     * Days [first] … [last] of [plan] with its [days] on the routed [line] ([pointAt] = line index of each plan point).
     * Null when the range is not one of the tour's days or leaves fewer than two points.
     */
    fun part(plan: SharedPlan, days: TourDays, pointAt: IntArray, line: List<GeoPoint>, first: Int, last: Int): DayPart? {
        val n = days.days.size
        if (n == 0 || first < 1 || last > n || first > last || line.isEmpty() || pointAt.size != plan.points.size || plan.points.size < 2) return null
        val lastLine = line.lastIndex
        // never backwards along the line (as the day ends are found)
        val at = IntArray(pointAt.size)
        var m = 0
        for (i in pointAt.indices) { m = maxOf(m, pointAt[i].coerceIn(0, lastLine)); at[i] = m }
        val startEnd = if (first == 1) null else days.days[first - 2].end
        val endEnd = days.days[last - 1].end
        val startLine = startEnd?.lineIndex?.coerceIn(0, lastLine) ?: 0
        val endLine = endEnd?.lineIndex?.coerceIn(0, lastLine) ?: lastLine
        // the start: the tour's start, a night's plan point, or a grey day end (a plan point right there, else a new one); a
        // planner's end (fixed, owner 2026-12-05): exactly its place, before the plan point after its leg – where the day before ends
        var startAdded: GeoPoint? = null
        val from = when {
            first == 1 -> 0
            startEnd != null && startEnd.kind != DayEndKind.PROPOSAL && startEnd.planIndex != null -> startEnd.planIndex!!
            startEnd?.after != null && startEnd.after + 1 in plan.points.indices -> {
                val i = startEnd.after + 1
                if (!samePlace(plan.points[i], startEnd.point)) startAdded = startEnd.point.bare()
                i
            }
            else -> {
                val i = at.indices.firstOrNull { at[it] >= startLine && it > 0 } ?: plan.points.lastIndex
                if (at[i] != startLine) startAdded = line[startLine].bare()
                i
            }
        }
        var endAdded: GeoPoint? = null
        val to = when {
            endEnd == null -> plan.points.lastIndex
            endEnd.kind != DayEndKind.PROPOSAL && endEnd.planIndex != null -> endEnd.planIndex!!
            // a planner's end: the day routes exactly there (owner 2026-12-05: „Das Handy routet dann dahin.“)
            endEnd.after != null && endEnd.after in plan.points.indices -> {
                val j = endEnd.after
                if (!samePlace(plan.points[j], endEnd.point)) endAdded = endEnd.point.bare()
                j
            }
            else -> {
                val j = at.indices.lastOrNull { at[it] <= endLine && it < plan.points.lastIndex } ?: 0
                if (at[j] != endLine) endAdded = line[endLine].bare()
                j
            }
        }
        val middle = if (from <= to) plan.points.subList(from, to + 1) else emptyList()
        val pts = listOfNotNull(startAdded) + middle + listOfNotNull(endAdded)
        if (pts.size < 2) return null
        val shift = (if (startAdded != null) 1 else 0) - from
        fun <T> inMiddle(m: Map<Int, T>) = m.filterKeys { it in from..to }.mapKeys { it.key + shift }
        return DayPart(first, last, n, pts, plan.pinned.filter { it in from..to }.map { it + shift }.toSet(), inMiddle(plan.names),
            inMiddle(plan.nights), from, to, startAdded, endAdded, startLine, endLine,
            inMiddle(plan.anchors).mapValues { (k, a) -> Anchors(if (k - shift == from) emptyList() else a.before,
                if (k - shift == to) emptyList() else a.after) }.filterValues { !it.isEmpty })
    }

    /**
     * The day's plan edited to [edited] ([pinned], [nameOf], [nightOf] by value, as the plan keeps them) written back into
     * [whole] (of which [part] was taken): the points before and after the day stay with their pins, names and night
     * marks ([PlanDays.afterEdit]: they follow their points), the day's points and their marks come from the edit; a grey
     * day end put in is no point of the tour and goes again. N stays (a night deleted on the way gives a grey day back,
     * R2). [anchors] = the day's anchors by index of [edited] (null: they just follow their points in [whole]): they count
     * inside the day, the two sides that face out of it stay the whole tour's. Returns the new whole plan and the part as
     * it is now (for the next edit).
     */
    fun writeBack(whole: SharedPlan, part: DayPart, edited: List<GeoPoint>, pinned: Set<GeoPoint>, nameOf: (GeoPoint) -> String?,
                  nightOf: (GeoPoint) -> NightMark?, anchors: Map<Int, Anchors>? = null): Pair<SharedPlan, DayPart> {
        var middle = edited
        val startOff = if (part.startAdded != null && middle.firstOrNull() == part.startAdded) 1 else 0
        if (startOff == 1) middle = middle.drop(1)
        if (part.endAdded != null && middle.lastOrNull() == part.endAdded) middle = middle.dropLast(1)
        val keptTo = maxOf(part.to, part.from - 1)
        val look = middle // the plan's values: pins, names and marks are found by them
        // the day's borders are the trip's places (owner 2026-12-05): one the edit moved only a router's snap away stays where
        // the trip has it – else the next day's key changed for nothing (captain 2026-12-05, day keys)
        if (middle.size >= 2 && part.from <= part.to) {
            val m = middle.toMutableList()
            if (part.startAdded == null) whole.points.getOrNull(part.from)?.let { if (Geo.distance(it, m[0]) <= SNAP_KEEP_M) m[0] = it }
            if (part.endAdded == null) whole.points.getOrNull(part.to)?.let { if (Geo.distance(it, m.last()) <= SNAP_KEEP_M) m[m.lastIndex] = it }
            middle = m
        }
        val before = whole.points.subList(0, part.from.coerceIn(0, whole.points.size))
        val after = whole.points.subList((keptTo + 1).coerceIn(0, whole.points.size), whole.points.size)
        val points = before + middle + after
        val moved = PlanDays.afterEdit(whole, points)
        val range = before.size until before.size + middle.size
        val pins = moved.pinned.filterTo(HashSet()) { it !in range }
        val names = moved.names.filterKeys { it !in range }.toMutableMap()
        val nights = moved.nights.filterKeys { it !in range }.toMutableMap()
        for ((k, p) in look.withIndex()) {
            val i = before.size + k
            if (p in pinned) pins += i
            nameOf(p)?.let { names[i] = it }
            nightOf(p)?.let { nights[i] = it }
        }
        // a border the user moved (deleted, a place „Als Start“ / „Als Ziel“) but within [BORDER_KEEP_M] is still the day's start /
        // goal: the trip's night there stays (owner: „Der Ort der Übernachtung gilt immer“) – the marks above go by value and the
        // new point has none (random multi-day days 2026-12-05, seeds 17, 22, 39: the night at the border was dropped)
        val keptAt = HashMap<Int, NightMark>() // by index of [edited]: the plan's marks follow (MultiDayFlow.pointsChanged)
        if (middle.isNotEmpty() && part.from <= part.to) {
            fun keep(old: Int, k: Int) {
                val night = whole.nights[old] ?: return
                val i = before.size + k
                if (nights[i] == null && middle[k] != whole.points[old] && Geo.distance(whole.points[old], middle[k]) <= BORDER_KEEP_M) {
                    nights[i] = night; keptAt[k + startOff] = night
                }
            }
            if (part.startAdded == null) keep(part.from, 0)
            if (part.endAdded == null) keep(part.to, middle.lastIndex)
        }
        val wholeAnchors = if (anchors == null) moved.anchors else HashMap(moved.anchors.filterKeys { it !in range }).also { out ->
            for (k in middle.indices) {
                val own = moved.anchors[before.size + k]; val day = anchors[k + startOff]
                val kept = Anchors((if (k == 0) own else day)?.before.orEmpty(), (if (k == middle.lastIndex) own else day)?.after.orEmpty())
                if (!kept.isEmpty) out[before.size + k] = kept
            }
        }
        val plan = moved.copy(pinned = pins, names = names, nights = PlanDays.clean(points, nights), anchors = wholeAnchors,
            openEnds = endsAfter(whole, part, middle.size))
        val now = part.copy(points = edited, from = part.from, to = part.from + middle.size - 1, anchors = anchors ?: part.anchors,
            pinned = edited.indices.filter { edited[it] in pinned }.toSet(),
            names = edited.indices.mapNotNull { i -> nameOf(edited[i])?.let { i to it } }.toMap(),
            nights = edited.indices.mapNotNull { i -> (nightOf(edited[i]) ?: keptAt[i])?.let { i to it } }.toMap())
        return plan to now
    }

    /**
     * The changed day [part] is stored into the trip [whole] (Save over the trip, owner 2026-12-05 09:45: „only the two ends of
     * the changed day turn blue“): each of the day's two ends that is a planner's grey end put in ([DayPart.startAdded] /
     * [DayPart.endAdded], found in tag 9 on the leg it lies on) becomes a plan point at exactly the end's place (1e-5°, so the
     * neighbour days keep their keys – [com.onpath.app.routing.PlanCode.dayKeys]) with an Übernachtung mark, and exactly those
     * ends leave tag 9; every other end stays grey and floats in the browser. N stays (marks + 2, ends − 2). A worked-out end
     * (no tag 9) is no point of the trip and goes as ever; the trip's start and last point never get a mark. Only when the day
     * really changed: its key in [wholeCode] (the trip as it is now) differs from [storedCode] (as stored) – an Undo back to the
     * day as opened, a rename or a point's name leave the ends grey. Returns the trip and the day as they are now (a second
     * change of the same day finds its ends as plan points), or null when nothing turns blue. Pure.
     */
    fun pinIfChanged(storedCode: String?, wholeCode: String?, whole: SharedPlan, part: DayPart): Pair<SharedPlan, DayPart>? {
        val k = part.first - 1
        val before = storedCode?.let(com.onpath.app.routing.PlanCode::dayKeys)
        val now = wholeCode?.let(com.onpath.app.routing.PlanCode::dayKeys)
        // the day's key (captain 2026-12-05): unchanged = the day as opened (an Undo back, a rename, a point's name) – grey stays grey
        if (before != null && now != null && before.getOrNull(k) == now.getOrNull(k)) return null
        return pinEnds(whole, part).takeIf { it.first != whole }
    }

    /**
     * [pinIfChanged]'s step: the day's grey planner ends become Übernachtungen (see there). [whole] / [part] as they are when
     * nothing is to turn blue.
     */
    fun pinEnds(whole: SharedPlan, part: DayPart): Pair<SharedPlan, DayPart> {
        val ends = whole.openEnds ?: return whole to part
        val n = whole.points.size
        if (part.from !in 0 until n || part.to !in part.from until n) return whole to part
        fun nearest(after: Int, p: GeoPoint?): Int? = p?.let {
            ends.indices.filter { ends[it].after == after }.minByOrNull { k -> Geo.distance(GeoPoint(ends[k].lat, ends[k].lon), p) }
        }
        val s = nearest(part.from - 1, part.startAdded)?.takeIf { part.from >= 1 }
        val e = nearest(part.to, part.endAdded)?.takeIf { part.to < n - 1 }
        if (s == null && e == null) return whole to part
        val sp = s?.let { GeoPoint(ends[it].lat, ends[it].lon) }
        val ep = e?.let { GeoPoint(ends[it].lat, ends[it].lon) }
        val ds = if (sp != null) 1 else 0
        val de = if (ep != null) 1 else 0
        // old index → new: the start goes in before the day's first point, the end after its last
        fun at(i: Int) = i + (if (i >= part.from) ds else 0) + (if (i > part.to) de else 0)
        val points = whole.points.subList(0, part.from) + listOfNotNull(sp) + whole.points.subList(part.from, part.to + 1) +
            listOfNotNull(ep) + whole.points.subList(part.to + 1, n)
        val nights = whole.nights.mapKeys { at(it.key) }.toMutableMap()
        if (sp != null) nights[part.from] = NightMark.OVERNIGHT
        if (ep != null) nights[part.to + ds + 1] = NightMark.OVERNIGHT
        val left = ends.indices.filter { it != s && it != e }.map { k ->
            val x = ends[k]
            // an end behind the new end point on the same leg now lies on the leg that starts there
            x.copy(after = if (x.after == part.to && ep != null) part.to + ds + 1 else at(x.after))
        }
        val plan = whole.copy(points = points, pinned = whole.pinned.map(::at).toSet(), names = whole.names.mapKeys { at(it.key) },
            nights = PlanDays.clean(points, nights), anchors = whole.anchors.mapKeys { at(it.key) }, openEnds = left)
        com.onpath.app.debug.Problems.info("plan", "Day ${part.first}: ${ds + de} grey end(s) of the planner now Übernachtung(en) – ${left.size} end(s) stay grey")
        val last = part.points.lastIndex
        val now = part.copy(from = part.from, to = part.to + ds + de, startAdded = part.startAdded.takeIf { sp == null },
            endAdded = part.endAdded.takeIf { ep == null },
            nights = part.nights + listOfNotNull((0 to NightMark.OVERNIGHT).takeIf { sp != null }, (last to NightMark.OVERNIGHT).takeIf { ep != null }))
        return plan to now
    }

    /**
     * The open day ends after the day's edit (its part of the plan is [middle] points now): the ends before the day and after
     * it stay at their places – an end sits after the last point of the day it closes, also when a point was added before it.
     * Every end keeps its own place (lat / lon): the phone never moves one (owner 2026-12-05). An end inside the edited days
     * (only a range of days has one – the phone opens one day at a time, so this is a safeguard) drops alone, reported; the
     * others keep their places in tag 9 (captain 2026-12-05, rule 5).
     */
    private fun endsAfter(whole: SharedPlan, part: DayPart, middle: Int): List<OpenEnd>? {
        val ends = whole.openEnds ?: return null
        val shift = middle - maxOf(0, part.to - part.from + 1)
        // the day's own end and the ones behind it on the same leg lie after the day's last point (a day that ends at a
        // planner's end on a plan point has no end added: its last point is that end)
        val dayEnd = part.endAdded ?: part.points.lastOrNull()
        val own = dayEnd?.let { p ->
            ends.indices.filter { ends[it].after == part.to }.minByOrNull { Geo.distance(GeoPoint(ends[it].lat, ends[it].lon), p) }
        } ?: ends.size
        val out = ends.mapIndexedNotNull { k, e ->
            when {
                // before the days; an end inside them is not one of their ends any more
                e.after < part.to -> if (e.after >= part.from) null else e
                // on the days' last leg before their own end: the start of a day between two ends on one leg, else inside
                e.after == part.to && k < own -> if (part.to < part.from) e else null
                else -> e.copy(after = e.after + shift)
            }
        }
        if (out.size < ends.size) com.onpath.app.debug.Problems.warn("plan",
            "${ends.size - out.size} open day end(s) inside the edited days ${part.first}–${part.last} dropped – the others keep their places")
        return out
    }

    /**
     * The whole tour's line with the day's new [dayLine] in place of the old stretch [DayPart.startLine] …
     * [DayPart.endLine] of [wholeLine] – the line saved with the tour (a stand-in until its legs are routed again).
     * Returns the line and where the day now ends on it.
     */
    fun splice(wholeLine: List<GeoPoint>, part: DayPart, dayLine: List<GeoPoint>): Pair<List<GeoPoint>, Int> {
        if (wholeLine.isEmpty() || dayLine.isEmpty()) return wholeLine to part.endLine
        val s = part.startLine.coerceIn(0, wholeLine.lastIndex)
        val e = part.endLine.coerceIn(s, wholeLine.lastIndex)
        val out = wholeLine.subList(0, s) + dayLine + wholeLine.subList(e + 1, wholeLine.size)
        return out to s + dayLine.lastIndex
    }

    /**
     * [splice] on a stored line where the indices are not known (the tour as saved, read back): the stretch from the line
     * point nearest [startAt] to the one nearest [endAt] after it.
     */
    fun spliceAt(wholeLine: List<GeoPoint>, startAt: GeoPoint, endAt: GeoPoint, dayLine: List<GeoPoint>): List<GeoPoint> {
        if (wholeLine.isEmpty() || dayLine.isEmpty()) return wholeLine
        val s = wholeLine.indices.minBy { com.onpath.app.data.Geo.distance(wholeLine[it], startAt) }
        val e = (s until wholeLine.size).minBy { com.onpath.app.data.Geo.distance(wholeLine[it], endAt) }
        return wholeLine.subList(0, s) + dayLine + wholeLine.subList(e + 1, wholeLine.size)
    }

    private fun GeoPoint.bare() = GeoPoint(lat, lon)

    /** A planner's day end this close to a plan point is that point (tag 9 keeps 1e-5°, about a metre). */
    private const val SAME_PLACE_M = 1.0

    /** A day border the edit moved at most this far is the router's snap, never a finger's move: it stays the trip's place. */
    const val SNAP_KEEP_M = 5.0

    /**
     * How far a day's start / goal may move and still be that day (MD-3 / MD-5, owner 2026-11-27 / 11-28: 200 m; the one source
     * of `MultiDayFlow.SAME_END_M` and `DayPick.SAME_END_M`): a border moved within it keeps the trip's night there.
     */
    const val BORDER_KEEP_M = 200.0
    private fun samePlace(a: GeoPoint, b: GeoPoint) = Geo.distance(a, b) <= SAME_PLACE_M
}
