package com.onpath.app.ui.plan

import com.onpath.app.routing.Activity
import com.onpath.app.routing.GeoPoint
import com.onpath.app.routing.PlannedRoute
import com.onpath.app.ui.AppViewModel

/** The app's [MapDataPort]: the plan's route run hands its results to the map data flow. */
class AppMapDataPort(private val vm: AppViewModel) : MapDataPort {
    override fun postRoute(r: PlannedRoute, pts: List<GeoPoint>, activity: Activity?): MapDataPort.PostRoute =
        vm.mapData.postRoute(r, pts, activity).let { MapDataPort.PostRoute(it.routingKeys, it.tilesMissing, it.cells) { l -> it.missingOn(l.points, l.straight) } }
    override fun routingForLine(keys: List<String>) { vm.mapData.routingForLine(keys) }
    override val routingLoading: Boolean get() = vm.mapData.routingLoading; override val routingComing: Boolean get() = vm.mapData.routingComing
    override fun corridorFollowsPlan(line: List<GeoPoint>?, activity: Activity?) = vm.mapData.corridorFollowsPlan(line, activity)
    override fun routeComputed(line: List<GeoPoint>, corridor: List<com.onpath.app.cells.CellId>?, dest: GeoPoint?, activity: Activity?)
        { vm.multiDay.otherRoute(); vm.mapData.routeComputed(line, corridor, dest, activity) }
    override fun freshenAlong(line: List<GeoPoint>, corridor: List<com.onpath.app.cells.CellId>?, activity: Activity?) =
        vm.mapData.freshenAlong(line, corridor, activity)
}
