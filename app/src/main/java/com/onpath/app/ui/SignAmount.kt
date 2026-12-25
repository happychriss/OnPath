package com.onpath.app.ui

import com.onpath.app.cells.CellId
import com.onpath.app.cells.CellState
import com.onpath.app.cells.MapCells
import com.onpath.app.data.RoutingDataLoader
import com.onpath.app.data.RoutingTiles
import com.onpath.app.debug.Problems
import com.onpath.app.domain.OfflineReady
import com.onpath.app.routing.Activity
import com.onpath.app.routing.GeoPoint
import com.onpath.app.routing.OfflineCorridor
import com.onpath.app.routing.Rd5Parts

/**
 * How much the sign says beside „Route lädt“ / „Umgebung lädt“ / „Karte lädt“ (owner 2026-12-25): the same sizes as the wait
 * window ([LoadAmount]), for a route split into what the line itself needs and its margin. What arrived meanwhile stays in the
 * sum ([BesideSum]). Blocking (file checks): off the main thread.
 */
class SignAmount(private val cellsOf: () -> MapCells, private val routingOf: () -> RoutingDataLoader) {
    /** A route's areas and routing parts, worked out once per line: [near] = at the line itself, [margin] = beside it. */
    private class Split(val line: List<GeoPoint>, val activity: Activity?) {
        val near = OfflineReady.areasAt(line)
        val margin = CellId.alongLine(line, OfflineCorridor.marginM(activity)).filter { it !in near }
        val partsNear = OfflineReady.partsAt(line)
        val parts = (RoutingTiles.forLine(line, activity) + partsNear).distinct()
        /** Routing files a part at the line was missing in: their parts load and are written together, the route waits for all of them. */
        val files = HashSet<String>()
    }

    private var split: Split? = null
    private val sums = HashMap<OfflineReady.Loads?, BesideSum>()

    /** Nothing loads any more: the next load is counted afresh. */
    @Synchronized fun rest() { sums.clear(); split = null }

    /** [loads] of the route [line]; null = the maps [areas] sent to the background, without a route's. */
    @Synchronized fun text(loads: OfflineReady.Loads?, line: List<GeoPoint>?, activity: Activity?, areas: () -> Set<CellId>): String? = try {
        val cells = cellsOf(); val routing = routingOf()
        if (loads == null || line == null) sum(null, areas().mapNotNull { area(cells, it) } +
            MapBeside.loads(areas(), cells::state, cells::knownSize, routing.status?.takeIf { it.phase == RoutingDataLoader.Phase.LOADING }))
        else {
            val s = split?.takeIf { it.line === line && it.activity == activity } ?: Split(line, activity).also { split = it }
            s.partsNear.filterNot(routing::exists).forEach { s.files += file(it) }
            val (near, margin) = s.parts.partition { file(it) in s.files }
            fun packages(of: Collection<CellId>) = MapBeside.loads(of, cells::state, cells::knownSize, null)
            val nearPacks = packages(s.near)
            // both are followed from the start: what of the margin arrives while the route still loads counts later
            val route = sum(OfflineReady.Loads.ROUTE, s.near.mapNotNull { area(cells, it) } + nearPacks + near.mapNotNull(routing::load))
            val around = sum(OfflineReady.Loads.MARGIN, s.margin.mapNotNull { area(cells, it) } +
                packages(s.margin).filter { p -> nearPacks.none { it.key == p.key } } + margin.mapNotNull(routing::load))
            if (loads == OfflineReady.Loads.ROUTE) route else around
        }
    } catch (e: Exception) {
        Problems.warn("cells", "Size of what loads unknown; the sign shows its words only", e); null
    }

    private fun sum(of: OfflineReady.Loads?, now: List<BesideLoad>): String? = sums.getOrPut(of) { BesideSum() }.next(now).signText

    private fun file(part: String): String = Rd5Parts.Part.parse(part)?.tile ?: part

    /** One map area as a load; null = it does not come by itself now. */
    private fun area(cells: MapCells, c: CellId): BesideLoad? {
        val s = cells.state(c)
        val here = cells.installed.value.any { it.id == c } || cells.hasDetailedMap(c.center)
        val all = MapLoads.knownBytes(s, null) ?: cells.knownSize(c)
        return when (OfflineReady.cell(s, here)) {
            OfflineReady.Cell.HERE -> BesideLoad(c.id, all ?: 0L, all, 0L, done = true)
            OfflineReady.Cell.MISSING -> null
            OfflineReady.Cell.LOADING -> BesideLoad(c.id, (s as? CellState.Downloading)?.doneBytes ?: 0L, all, LoadAmount.AREA_MAX_BYTES,
                done = s == CellState.Downloaded || s == CellState.Installing)
        }
    }
}
