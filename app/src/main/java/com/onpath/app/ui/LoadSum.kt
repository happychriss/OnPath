package com.onpath.app.ui

import com.onpath.app.cells.CellId
import com.onpath.app.cells.CellState
import com.onpath.app.data.RoutingDataLoader

/**
 * How much what loads for the user is – the one sum the route's wait window, the sign („Route lädt“, „Umgebung lädt“), the window behind
 * it and the notification say (Pixel 7, 2026-12-27: „etwa 370 MB“ in the question, „160 MB“ in the window, „254 MB“ on the sign
 * for one load of 414 MB): every area asked for, their region packages and the routing data, the route's own and those beside it
 * together. What arrived meanwhile stays in it ([BesideSum]). One for the app ([BackgroundAction.sum]). Any thread.
 */
class LoadSum {
    private var sum = BesideSum()
    private var about = 0L

    /** Nothing loads any more, or a question about a new load stands: the next load is counted afresh. */
    @Synchronized fun rest() { sum = BesideSum(); about = 0L }

    /** The user said yes to a load of about [bytes]: this stands until every size is known ([LoadAmount.about]). */
    @Synchronized fun asked(bytes: Long) { about = bytes }

    /** Of [areas] (all that loads for the user, what of it came too: [CountedAreas.background]) with [routing]; null = nothing loads. */
    @Synchronized fun next(areas: Set<CellId>, state: (CellId) -> CellState, installed: Set<CellId>, known: (CellId) -> Long?,
                           routing: RoutingDataLoader.Status?): LoadAmount? {
        if (areas.isEmpty() && routing == null) { rest(); return null }
        val loads = areas.mapNotNull { c -> area(c, state(c), c in installed, known(c)) } + MapBeside.loads(areas, state, known, routing)
        return sum.next(loads).takeIf { it.known > 0 || !it.exact }?.copy(about = about)
    }

    /** One map area as a load; null = it does not come. */
    private fun area(c: CellId, s: CellState, here: Boolean, known: Long?): BesideLoad? {
        val all = MapLoads.knownBytes(s, null) ?: known
        return when {
            here || s is CellState.Ready || s == CellState.Downloaded || s == CellState.Installing -> BesideLoad(c.id, all ?: 0L, all, 0L, done = true, area = true)
            s == CellState.None || s is CellState.Failed -> null
            else -> BesideLoad(c.id, (s as? CellState.Downloading)?.doneBytes ?: 0L, all, 0L, area = true)
        }
    }
}
