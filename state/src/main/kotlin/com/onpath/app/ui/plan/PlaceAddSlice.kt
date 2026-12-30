package com.onpath.app.ui.plan

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.onpath.app.domain.HoldMeasure
import com.onpath.app.domain.HoldPaths
import com.onpath.app.domain.PlaceAddMenu
import com.onpath.app.routing.GeoPoint
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope

/** What [PlaceAddSlice] asks of the view model: everything is in [PlaceAddPorts] (no suspending call). */
interface PlaceAddHost : PlaceAddPorts

/**
 * Adding points to the plan: the state and decisions of [PlaceAddState] (coroutine-free) on a [HoldPaths] built here from the
 * hold's thread and the view model's scope. Constructed with the view model (no work).
 */
class PlaceAddSlice(
    plan: PlanDocument,
    planEdit: PlanEditSlice,
    planRun: PlanRunSlice,
    host: PlaceAddHost,
    router: HoldRouter,
    /** The hold's own routing thread ([RoutingThreads.hold]). */
    holdWorker: CoroutineDispatcher,
    /** Where a measure's result is applied: the view model's scope (the main thread). */
    scope: CoroutineScope,
) : PlaceAddState(plan, planEdit, planRun, host, router, GivenWayMeasure(HoldPaths(scope, holdWorker), planRun)) {
    /** A hold that will set a point still waits for the map's next frame (MapHost): the route's wait has begun already (PlanWait). */
    var holdWaitsForMap by mutableStateOf(false)
}

/** A hold has 1.5 s for its measure: the router's other background work stops for it and may go on when it is over. */
private class GivenWayMeasure(private val paths: HoldPaths, private val planRun: PlanRunSlice) : HoldMeasure by paths {
    override fun start(points: List<GeoPoint>, s: GeoPoint,
                       straight: PlaceAddMenu.Detours, router: HoldMeasure.Router,
                       done: (HoldMeasure.Outcome) -> Unit) {
        planRun.besideRoute?.holdMeasures(true)
        paths.start(points, s, straight, router) { done(it); planRun.besideRoute?.holdMeasures(false) }
    }
    override fun cancel(): Boolean = paths.cancel().also { if (it) planRun.besideRoute?.holdMeasures(false) }
}
