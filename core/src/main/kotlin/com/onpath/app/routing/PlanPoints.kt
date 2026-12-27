package com.onpath.app.routing

import com.onpath.app.data.Format
import com.onpath.app.data.Geo
import com.onpath.strings.*
import kotlin.math.roundToInt

enum class PointRole { START, STOP, GOAL }

/**
 * One row of the plan sheet's Points section. [planIndex] = index in the plan (row i is plan point i); [legM] =
 * distance from the previous point (for a round trip's start: the way back to it), [approx] = straight line, not
 * along the route; [loop] = round trip start (start = goal, shown once with ↺); [atM] = metres from the
 * plan's start along the route line (the point's place on the elevation profile), null without a line.
 */
data class PlanPointRow(
    val planIndex: Int,
    val role: PointRole,
    val name: String,
    val legM: Double?,
    val approx: Boolean,
    val loop: Boolean = false,
    val atM: Double? = null,
)

/**
 * The Points section of the plan sheet (core feature C9): rows, reorder (hold ≡ and drag), delete.
 * Pure, unit tested (PlanPointsTest). A round trip is shown and edited as its loop (the closing point is not a row):
 * after every edit the loop is closed again at its (new) start.
 */
object PlanPoints {
    /**
     * The role under a row's name (shared with the web planner): "Start" / "Destination" /
     * "Start and finish"; not repeated when an unnamed point is already called by it.
     */
    fun roleText(r: PlanPointRow): String? = when {
        // the loop's ① behind stops on the way (owner) is where the tour ends: "Destination"
        r.loop && r.role == PointRole.START -> Txt.s(Res.string.plan_point_start_finish)
        r.role == PointRole.START -> Txt.s(Res.string.plan_point_start)
        r.role == PointRole.GOAL -> Txt.s(Res.string.plan_point_destination)
        else -> null
    }?.takeIf { it != r.name }

    /**
     * The plan points (of [points]) at the end of a visible leg with a straight piece (no way, not worked out – route-not-ready
     * rule 2): their rows show no km. Leg k ends at point k + 1 when there is one leg per pair, else the leg's
     * [PlannedRoute.legVisible] says which visible leg it is part of (hidden detour points); unknown → none.
     */
    fun straightTo(points: Int, r: PlannedRoute?): Set<Int> {
        val legs = r?.legs ?: return emptySet()
        val vis = r.legVisible.takeIf { it.size == legs.size } ?: legs.indices.toList().takeIf { legs.size == points - 1 } ?: return emptySet()
        return legs.indices.filter { legs[it].straight }.map { vis[it] + 1 }.toSet()
    }

    /** "+2.3 km" / "+850 m" from the previous point, "~" when straight; a round trip's start shows the way back ("↺ 1.2 km"). */
    fun legText(r: PlanPointRow): String? {
        val m = r.legM ?: return null
        val d = Format.distance(m)
        return when {
            r.loop -> "↺ " + (if (r.approx) "~" else "") + d
            r.approx -> "~$d"
            else -> "+$d"
        }
    }

    /** A route point found this far from the line still counts as on it (earliest such pass wins). */
    private const val PASS_SLACK_M = 25.0

    /**
     * Rows for [plan]; [line] = the route line for these points (null while none / it is being calculated – then
     * straight-line distances); [name] = known name of plan point i (pinned POI, search, nearest place) or null.
     */
    fun rows(plan: List<GeoPoint>, line: List<GeoPoint>?, name: (Int) -> String?): List<PlanPointRow> {
        if (plan.isEmpty()) return emptyList()
        val loopAt = PlanEdits.loopStart(plan)
        val loop = loopAt != null
        val legs = legsCached(plan, line)
        val exact = legs != null
        val legM = legs ?: (listOf<Double?>(null) + (1 until plan.size).map { Geo.distance(plan[it - 1], plan[it]) })
        val count = if (loop) plan.size - 1 else plan.size
        val at = legs?.runningFold(0.0) { sum, m -> sum + (m ?: 0.0) }?.drop(1)
        return (0 until count).map { i ->
            val role = when {
                i == 0 -> PointRole.START
                !loop && i == count - 1 -> PointRole.GOAL
                // stops on the way before a round trip: its ① is where the tour ends
                loop && i == loopAt -> PointRole.GOAL
                else -> PointRole.STOP
            }
            PlanPointRow(
                planIndex = i, role = role,
                // unnamed: the same words as the map labels (Start / Stop 2 / Destination)
                name = name(i)?.trim()?.takeIf { it.isNotEmpty() } ?: when (role) {
                    PointRole.START -> Txt.s(Res.string.plan_point_start)
                    PointRole.GOAL -> Txt.s(Res.string.plan_point_destination)
                    PointRole.STOP -> Txt.s(Res.string.plan_point_stop, i + 1)
                },
                legM = if (loop && i == loopAt) legM[plan.lastIndex] else legM[i],
                approx = !exact, loop = loop && i == loopAt, atM = at?.get(i),
            )
        }
    }

    private class LegsMemo(val plan: List<GeoPoint>, val line: List<GeoPoint>, val legs: List<Double?>?)
    @Volatile private var memo: LegsMemo? = null
    /** How often [legs] really ran along a line (tests). */
    @Volatile internal var legsComputed = 0

    /** Nothing to calculate along a line: [legs] is instant. */
    private fun trivial(plan: List<GeoPoint>, line: List<GeoPoint>?) = line == null || line.size < 2 || plan.size < 2

    /**
     * [legs], remembered for the last plan + line (the line by identity: a new route is a new list). The sheet asks on
     * every recomposition and the matching walks the whole line per point (without the memo the sheet stutters).
     * Thread-safe; computed off the main thread first (MapScreen), then a lookup.
     */
    fun legsCached(plan: List<GeoPoint>, line: List<GeoPoint>?): List<Double?>? {
        if (trivial(plan, line)) return legs(plan, line)
        memo?.let { if (it.line === line && it.plan == plan) return it.legs }
        val r = legs(plan, line)
        memo = LegsMemo(plan.toList(), line!!, r)
        return r
    }

    /** [legsCached] answers without calculating. */
    fun legsReady(plan: List<GeoPoint>, line: List<GeoPoint>?): Boolean =
        trivial(plan, line) || memo?.let { it.line === line && it.plan == plan } == true

    /**
     * Distance along [line] from point i-1 to point i (index 0 = null), or null without a usable line. Each point is
     * matched to the line moving forward only, at the first pass within [PASS_SLACK_M] of its closest approach.
     */
    fun legs(plan: List<GeoPoint>, line: List<GeoPoint>?): List<Double?>? {
        if (line == null || line.size < 2 || plan.size < 2) return null
        legsComputed++
        val cum = DoubleArray(line.size)
        for (k in 1 until line.size) cum[k] = cum[k - 1] + Geo.distance(line[k - 1], line[k])
        val at = IntArray(plan.size)
        at[0] = 0
        for (i in 1 until plan.size) {
            if (i == plan.lastIndex) { at[i] = line.lastIndex; continue }
            val from = at[i - 1]
            var best = Double.MAX_VALUE
            for (k in from until line.size) best = minOf(best, Geo.distance(line[k], plan[i]))
            at[i] = (from until line.size).first { Geo.distance(line[it], plan[i]) <= best + PASS_SLACK_M }
        }
        return listOf<Double?>(null) + (1 until plan.size).map { cum[at[it]] - cum[at[it - 1]] }
    }

    /**
     * Row [from] dropped at row [to]; to = 0 makes it the start. Round trips stay closed at the new start; with stops on
     * the way before the loop (owner) the loop stays closed at its ① wherever that row goes.
     */
    fun move(plan: List<GeoPoint>, from: Int, to: Int): List<GeoPoint> {
        val loopAt = PlanEdits.loopStart(plan)
        val rows = if (loopAt != null) plan.dropLast(1) else plan
        if (from !in rows.indices || from == to) return plan
        val moved = PlanEdits.move(rows, from, to.coerceIn(0, rows.lastIndex))
        return when {
            loopAt == null -> moved
            loopAt == 0 -> moved + moved.first()
            else -> moved + rows[loopAt]
        }
    }

    /**
     * Row [row] deleted (Undo brings it back). In a round trip the loop closes at its start again – with stops on the way
     * before it (owner) at its ①, or at the next loop point when ① itself goes.
     */
    fun delete(plan: List<GeoPoint>, row: Int): List<GeoPoint> {
        val loopAt = PlanEdits.loopStart(plan)
        val rows = if (loopAt != null) plan.dropLast(1) else plan
        if (row !in rows.indices) return plan
        val left = rows.toMutableList().apply { removeAt(row) }
        return when {
            loopAt == null -> left
            loopAt == 0 -> if (left.size >= 2) left + left.first() else left
            // ① went: the next loop point is ① now; a stop on the way before it moves the loop one row up
            else -> {
                val one = if (row == loopAt) loopAt else if (row < loopAt) loopAt - 1 else loopAt
                if (one < left.size && left.size - one >= 2) left + left[one] else left
            }
        }
    }

    /**
     * Plan point [index] deleted – a map marker's menu → Delete (core feature C1), the search card's Remove: the same
     * edit as ✕ on its row ([delete]). A round trip's closing point is its start (the same spot, one row): deleting
     * either removes that point and the loop closes again at the next one. Shared with the web planner.
     */
    fun deleteAt(plan: List<GeoPoint>, index: Int): List<GeoPoint> {
        if (index !in plan.indices) return plan
        // the closing point is the loop's ① (row 0, or behind stops on the way)
        val row = if (index == plan.lastIndex) PlanEdits.loopStart(plan) ?: index else index
        return delete(plan, row)
    }

    /**
     * Plan point [index] moved to [to], the order kept (dragged on the map). A round trip's closing point is its start: both
     * move together, the loop stays closed.
     */
    fun relocate(plan: List<GeoPoint>, index: Int, to: GeoPoint): List<GeoPoint> {
        val own = movesWith(plan, index)
        return plan.mapIndexed { i, p -> if (i in own) to else p }
    }

    /** [index] and, for a round trip's start or closing point, the other of the two: one spot on the map. */
    fun movesWith(plan: List<GeoPoint>, index: Int): Set<Int> {
        if (index !in plan.indices) return emptySet()
        val ends = PlanEdits.loopStart(plan)?.let { setOf(it, plan.lastIndex) }
        return if (ends != null && index in ends) ends else setOf(index)
    }

    /** The row a row dragged from [from] by [offsetPx] lands on ([rowPx] = row height, 0 = not measured). */
    fun dropIndex(from: Int, offsetPx: Float, rowPx: Float, count: Int): Int {
        if (rowPx <= 0f || count <= 0) return from
        return (from + (offsetPx / rowPx).roundToInt()).coerceIn(0, count - 1)
    }

    /** By how many rows row [i] moves aside while row [from] is dragged over row [to] (-1 up, +1 down, 0). */
    fun shift(i: Int, from: Int, to: Int): Int = when {
        from < to && i in (from + 1)..to -> -1
        to < from && i in to until from -> 1
        else -> 0
    }

    /** The row under [yPx] (rows of [rowPx] from the top of the list), null outside the list. */
    fun rowAt(yPx: Float, rowPx: Float, count: Int): Int? {
        if (rowPx <= 0f || yPx < 0f) return null
        val r = (yPx / rowPx).toInt()
        return if (r in 0 until count) r else null
    }

    /**
     * Auto-scroll while a row is dragged near an edge of the visible list: px to scroll this frame (negative = up,
     * 0 = not near an edge). [fingerPx] = finger in the visible list (0 = its top), [viewPx] = its height; faster the
     * closer to the edge (up to [maxStepPx]).
     */
    fun autoScroll(fingerPx: Float, viewPx: Float, edgePx: Float, maxStepPx: Float): Float {
        if (viewPx <= 0f || edgePx <= 0f) return 0f
        return when {
            fingerPx < edgePx -> -maxStepPx * ((edgePx - fingerPx) / edgePx).coerceIn(0f, 1f)
            fingerPx > viewPx - edgePx -> maxStepPx * ((fingerPx - (viewPx - edgePx)) / edgePx).coerceIn(0f, 1f)
            else -> 0f
        }
    }

    /** [items] with the one at [from] moved to [to] – the list shows the drop at once, before the plan catches up. */
    fun <T> moved(items: List<T>, from: Int, to: Int): List<T> {
        if (from !in items.indices || to !in items.indices || from == to) return items
        return items.toMutableList().apply { add(to, removeAt(from)) }
    }
}
