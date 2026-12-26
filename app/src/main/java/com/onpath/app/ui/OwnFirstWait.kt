package com.onpath.app.ui

import com.onpath.app.cells.CellId
import com.onpath.app.cells.CellJob

/**
 * The wait window waits for the user's own area only (owner 2026-12-25 „Ja, so bauen“): once it is drawn the window goes, its neighbours,
 * region packages and routing data load on behind the sign („Umgebung lädt · 15 von 47 MB“) – one sum from the window to the sign.
 * Main thread.
 */
class OwnFirstWait(private val background: MapBackgroundState) {
    /** The own areas waited for in the loading window, and all areas asked for with them. */
    private var own = emptySet<CellId>()
    private var all = emptySet<CellId>()
    private var first: CellJob? = null

    /** Beside the window's own area(s): the neighbours that load behind it. */
    val around: Set<CellId> get() = first?.cells?.drop(1)?.toSet() ?: (all - own)
    /** The window is about own areas: what comes after them costs it no time. */
    val waiting: Boolean get() = first != null || all.isNotEmpty()

    /** [job] opens / joins the loading window: the areas it waits for ([MapLoadWait.areas]). */
    fun asked(job: CellJob, onPhone: (CellId) -> Boolean): Set<CellId> {
        val wait = MapLoadWait.areas(job, onPhone)
        if (job.own != null) { own = own + wait; all = all + job.cells; if (wait.isEmpty()) done() }
        return wait
    }

    /** The first map's window waits for [job] now (null = not, or no more); [there]: its own area is on the map. */
    fun firstMap(job: CellJob?, there: (CellId) -> Boolean) {
        val was = first
        first = job
        if (was != null && job == null && there(was.cells.first())) background.hide(was.cells, own = setOf(was.cells.first()))
    }

    /** While the window stands: the sign's sum counts from here. */
    fun follow() { if (waiting) background.follow((first?.cells.orEmpty() + all).toSet()) }

    /** The own area is on the map: the rest goes on behind the sign. */
    fun done() { if (all.isNotEmpty()) background.hide(all, own); clear() }
    /** The user hid the window: everything goes on behind the sign. */
    fun hidden() { background.hide(all + first?.cells.orEmpty(), own + listOfNotNull(first?.cells?.first())); clear() }
    fun clear() { own = emptySet(); all = emptySet(); first = null }
}
