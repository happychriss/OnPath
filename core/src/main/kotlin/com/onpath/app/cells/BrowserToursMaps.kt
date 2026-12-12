package com.onpath.app.cells

import com.onpath.app.routing.Activity
import com.onpath.app.routing.GeoPoint
import com.onpath.app.routing.OfflineCorridor

/**
 * Browser tours load their maps by themselves – build step 1 (captain 2026-12-06, flow page "Browser-Touren laden ihre
 * Karten von selbst" §2h): only the **count**, into the event log, before anything loads. For every browser tour on the
 * phone its corridor areas (z10 cells): how many are on the phone, how many missing, about how many bytes – and the
 * number of DIFFERENT missing areas over all tours (shared areas load once). Asks the server nothing, requests nothing.
 * Pure on a [CellSource]; `BrowserToursMapsTest`.
 */
object BrowserToursMaps {
    /**
     * At most about this many NEW map areas (not built on the server yet) per phone and day for the background loading
     * of browser tours (flow page §2g.3, open question 4: the IP limit is 150, so 110 stay for planning). Used by the
     * count's "≈ n days" now, by the background loading later.
     */
    const val NEW_AREAS_PER_PHONE_DAY = 40

    /** At most this many detail lines per count (the tours with the most missing areas). */
    const val DETAIL_LINES = 3

    /** One browser tour as stored: its line ([line], the stored segments) and what picks its corridor. */
    data class TourLine(val id: Long, val line: List<GeoPoint>, val activity: Activity?, val multiDay: Boolean,
                        /** The stored line is only its stops (not routed on the phone yet): the corridor is a guess. */
                        val stopsOnly: Boolean = false)

    /** One tour's corridor: [areas] in all, [onPhone] of them installed / in the region package, [missing], of those [asked] already queued. */
    data class PerTour(val id: Long, val multiDay: Boolean, val stopsOnly: Boolean, val areas: Int, val onPhone: Int,
                       val missing: List<CellId>, val asked: Int, val bytes: Long)

    data class Count(val tours: List<PerTour>, val differentAreas: Int, val differentMissing: Int, val differentAsked: Int,
                     val missingBytes: Long) {
        val multiDay: Int get() = tours.count { it.multiDay }
        val stopsOnly: Int get() = tours.count { it.stopsOnly }
        /** Days the different missing areas take at [NEW_AREAS_PER_PHONE_DAY] if none of them is built on the server yet. */
        val days: Int get() = daysFor(differentMissing)
    }

    /** Days [areas] new areas take at [perDay] a day (0 for none). */
    fun daysFor(areas: Int, perDay: Int = NEW_AREAS_PER_PHONE_DAY): Int = if (areas <= 0) 0 else (areas + perDay - 1) / perDay

    /**
     * The corridor of [t]: a single-day tour as T4 ([CellTriggers.corridorOf], [OfflineCorridor]: hike 10 km, bike 20 km,
     * unknown 20 km), a multi-day tour as the day sheet loads it ([TourCorridor.CORRIDOR_M], 10 km).
     */
    fun corridorOf(t: TourLine, cells: CellSource): List<CellId> =
        if (t.line.size < 2) emptyList()
        else cells.cellsAlong(t.line, if (t.multiDay) TourCorridor.CORRIDOR_M else OfflineCorridor.marginM(t.activity)).distinct()

    /** Of [areas]: those neither installed nor covered by the region package (as [MapCells.notOnPhone]). */
    private fun notOnPhone(areas: List<CellId>, cells: CellSource): List<CellId> {
        val inst = cells.installedAmong(areas).toSet()
        return areas.filter { it !in inst && !cells.hasDetailedMap(it.center) }
    }

    private fun bytesOf(areas: Collection<CellId>, cells: CellSource): Long =
        areas.sumOf { cells.knownSize(it)?.takeIf { s -> s > 0 } ?: TourCorridor.CELL_BYTES }

    /** The count over [tours]. Requests nothing. */
    fun count(tours: List<TourLine>, cells: CellSource): Count {
        val all = LinkedHashSet<CellId>(); val missingAll = LinkedHashSet<CellId>(); val askedAll = HashSet<CellId>()
        val per = tours.map { t ->
            val areas = corridorOf(t, cells)
            val missing = notOnPhone(areas, cells)
            // of the missing: those asked for already (queued / being built / downloading) – [CellSource.missing] leaves them out
            val asked = missing.toSet() - cells.missing(missing).toSet()
            all += areas; missingAll += missing; askedAll += asked
            PerTour(t.id, t.multiDay, t.stopsOnly, areas.size, areas.size - missing.size, missing, asked.size, bytesOf(missing, cells))
        }
        return Count(per, all.size, missingAll.size, askedAll.size, bytesOf(missingAll, cells))
    }

    private fun mb(bytes: Long) = (bytes + 500_000) / 1_000_000

    /** The one summary line per count (event log, area "cells"). */
    fun summary(c: Count): String =
        "Browser tours' maps (count only, nothing asked): ${c.tours.size} tour(s) (${c.multiDay} multi-day, ${c.stopsOnly} line = stops) – " +
            "${c.differentAreas} different area(s), ${c.differentAreas - c.differentMissing} on the phone, ${c.differentMissing} missing " +
            "(${c.differentAsked} asked for already) ≈ ${mb(c.missingBytes)} MB; ≈ ${c.days} day(s) at $NEW_AREAS_PER_PHONE_DAY new/day if none is built yet"

    /** At most [DETAIL_LINES] lines: the tours with the most missing areas (by id; the sync lines name them). */
    fun details(c: Count): List<String> = c.tours.filter { it.missing.isNotEmpty() }
        .sortedWith(compareByDescending<PerTour> { it.missing.size }.thenBy { it.id }).take(DETAIL_LINES)
        .map { t -> "Browser tour ${t.id}${if (t.multiDay) " (multi-day)" else ""}${if (t.stopsOnly) " (line = stops)" else ""}: " +
            "${t.areas} area(s), ${t.onPhone} on the phone, ${t.missing.size} missing (${t.asked} asked for) ≈ ${mb(t.bytes)} MB" }
}
