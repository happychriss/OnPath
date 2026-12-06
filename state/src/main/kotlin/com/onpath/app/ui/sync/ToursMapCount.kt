package com.onpath.app.ui.sync

import com.onpath.app.cells.BrowserToursMaps
import com.onpath.app.cells.CellSource
import com.onpath.app.data.Tour
import com.onpath.app.data.TourKind
import com.onpath.app.debug.Problems
import com.onpath.app.debug.launchSafe
import com.onpath.app.plansync.RouteItems
import com.onpath.app.routing.Activity
import com.onpath.app.ui.routes.ToursStore
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job

/**
 * Browser tours load their maps by themselves – build step 1 (captain 2026-12-06): the count of their corridor areas into
 * the event log ([BrowserToursMaps]), once after the first sync pass of this app start and after every pass that changed
 * tours ([afterPass], main thread). Runs on [io]; one count at a time – a pass while one runs counts once more after it.
 * Requests nothing, loads nothing (the background loading is step 2).
 */
class ToursMapCount(
    private val tours: ToursStore,
    /** The map areas (MapCells); null = not ready – no count. */
    private val cells: () -> CellSource?,
    private val scope: CoroutineScope,
    private val io: CoroutineDispatcher,
) {
    private var counted = false
    private var job: Job? = null
    private var again = false

    /** A sync pass ended ([SyncDriver.onReport], main thread): the first one and every one that changed tours count. */
    fun afterPass(toursChanged: Boolean) {
        if (counted && !toursChanged) return
        counted = true
        if (job?.isActive == true) { again = true; return }
        job = scope.launchSafe("cells", "Browser tours' map count") {
            do {
                again = false
                kotlinx.coroutines.withContext(io) { countNow() }
            } while (again)
        }
    }

    /** The browser tours on the phone: planned routes in the shared list (synced, not in the bin, no "Zuletzt" draft). */
    private fun browserTour(t: Tour) = t.kind == TourKind.PLANNED && RouteItems.synced(t) && t.deletedMs == null && !t.draft && t.uuid.isNotEmpty()

    private fun countNow() {
        val c = cells() ?: return
        val list = try { tours.listTours().filter(::browserTour) } catch (e: Exception) {
            Problems.warn("cells", "Browser tours not read – no map count", e); return
        }
        val lines = list.mapNotNull { t ->
            val line = try { tours.loadSegments(t.id).flatten().map { it.toGeo() } } catch (e: Exception) {
                Problems.warn("cells", "Line of browser tour ${t.id} not read – left out of the map count", e); return@mapNotNull null
            }
            BrowserToursMaps.TourLine(t.id, line, Activity.entries.firstOrNull { it.name == t.activity }, t.days != null,
                stopsOnly = line.size <= t.waypoints.size)
        }
        val count = BrowserToursMaps.count(lines, c)
        Problems.trace("cells", BrowserToursMaps.summary(count))
        BrowserToursMaps.details(count).forEach { Problems.trace("cells", it) }
    }
}
