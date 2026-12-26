package com.onpath.app.ui

import com.onpath.app.cells.CellId
import com.onpath.app.data.RoutingDataLoader
import com.onpath.app.data.RoutingTiles
import com.onpath.app.debug.Problems
import com.onpath.app.routing.Activity
import com.onpath.app.routing.GeoPoint
import com.onpath.app.routing.PlannedRoute

/**
 * What a computed route needs for its corridor – pure geometry and file checks, computed off the main thread (several
 * corridor walks per long route would hitch the UI). Null parts = that check failed (reported); the route stays.
 */
class RoutePost(val routingKeys: List<String>?, val tilesMissing: Boolean, val cells: List<CellId>?,
                private val missingOnWay: Set<String>, private val loadingOnWay: Set<String>) {
    /** Under the straight way of [leg] routing data is not on the phone yet; a leg with a way ([straight] false) counts only what loads already. */
    fun missingOn(leg: List<GeoPoint>, straight: Boolean): Boolean {
        val of = if (straight) missingOnWay else loadingOnWay
        return of.isNotEmpty() && RoutingTiles.forLine(listOf(leg.first(), leg.last()), 0.0).any { it in of }
    }

    companion object {
        fun of(r: PlannedRoute, pts: List<GeoPoint>, activity: Activity?, routingData: RoutingDataLoader, corridorOf: () -> List<CellId>): RoutePost {
            val line = if (r.points.size >= 2) r.points else pts
            val keys = try { RoutingTiles.forLine(line, activity) } catch (e: Exception) {
                Problems.error("routing", "Routing data corridor of the route unknown; nothing loads for it", e); null
            }
            val missing = try { routingData.missing(RoutingTiles.forPoints(pts, 0.0)).isNotEmpty() } catch (e: Exception) {
                Problems.warn("routing", "Routing data check failed; notice not adjusted", e); false
            }
            val corridor = try { corridorOf() } catch (e: Exception) {
                Problems.error("cells", "Map corridor of the route unknown; computed on the main thread", e); null
            }
            val onWay = try { routingData.missing(RoutingTiles.forLine(pts, 0.0)).toSet() } catch (e: Exception) {
                Problems.warn("routing", "Routing data on the way not checked; the route is shown as it is", e); emptySet()
            }
            return RoutePost(keys, missing, corridor, onWay, onWay.filterTo(HashSet()) { routingData.load(it) != null })
        }
    }
}
