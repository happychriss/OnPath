package com.onpath.app.ui

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import com.onpath.app.debug.Problems
import com.onpath.app.routing.GeoPoint
import com.onpath.app.routing.LongAsk
import com.onpath.app.routing.PhoneLongRule
import com.onpath.app.routing.PlanPointRow
import com.onpath.app.ui.plan.PlanRouteSlice

/**
 * The open long-leg question's leg ([LongAsk]) with the names of its ends (null = unnamed). [farPoint] = the new point that
 * is far away ([com.onpath.app.ui.plan.PlanEditState.farNewPoint]): the window offers „Von hier starten“ beside „Abbrechen“.
 */
data class LongLegNames(val ask: LongAsk, val from: String?, val to: String?, val farPoint: GeoPoint? = null)

/**
 * The leg of the long-leg question now open – set by AppViewModel when it is asked (main thread), read by
 * [LongRouteDialog] (MapScreen passes only the seconds). Null = none.
 */
object LongLegShown {
    var leg by androidx.compose.runtime.mutableStateOf<LongLegNames?>(null)
}

/** The open long-route question on the Plan map and what its buttons do. */
@Composable
internal fun LongRouteQuestion(vm: AppViewModel) {
    val seconds = vm.planRun.longRouteAsk ?: return
    LongRouteDialog(seconds, vm.planRoute.activity, onPlan = { vm.answerLongRoute(true) }, onCancel = { vm.answerLongRoute(false) },
        onStartThere = { LongLegShown.leg = null; vm.planEdit.startAtFarPoint(it) })
}

/**
 * The app's long-leg question (owner, [com.onpath.app.routing.RouteCost]): its rule, the names of the leg's
 * ends. Called by AppViewModel on the main thread; the answer: [com.onpath.app.ui.plan.PlanEditState.answerLong].
 */
internal object LongLegs {
    /** The app's [RouteRun.longRule]: this phone's learned factor; a leg in the leg cache (memory, or its file unless quick) is routed. */
    fun rule(context: Context, planRoute: () -> PlanRouteSlice): PhoneLongRule {
        val memory = com.onpath.app.data.progressMemoryOf(context)
        return PhoneLongRule({ memory.phoneFactor }, { a, b, quick ->
            val r = planRoute()
            if (quick) r.legCache.inMemory(a, b, r.activity, r.sac) != null else r.legCache.has(a, b, r.activity, r.sac)
        }, lowEnd = true)
    }

    /** The question for [ask] is open: its leg's names from the Points list [rows] of a plan of [points] points, for the dialog. */
    fun asked(ask: LongAsk, rows: List<PlanPointRow>, points: Int, farPoint: GeoPoint?) {
        val names = rows.associate { it.planIndex to it.name.takeIf { n -> n.isNotBlank() } }
        // a round trip's closing point is no row: its name is the start's
        fun name(i: Int) = names[i] ?: if (i == points - 1) names[0] else null
        // leg -1 with its km: the whole route (a long route opened unrouted, LongRule.askWhole) – „Ganze Route, 2936 km am Stück.“
        LongLegShown.leg = when {
            ask.leg >= 0 -> LongLegNames(ask, name(ask.leg), name(ask.leg + 1), farPoint)
            ask.km > 0.0 -> LongLegNames(ask, null, null)
            else -> null
        }
    }
}

/**
 * „Abbrechen“ and Back in the menu of a found or shared place (Chriss 2026-12-25): the pin goes, the plan and the map stay
 * as they are – also no later zoom to the place once its detailed map is there. During a tour the map goes back to my position.
 */
internal fun AppViewModel.cancelFoundPlace() {
    placeMenus.closeMapOverlays("cancelled")
    placeMenus.removePin("its menu: Cancel")
    if (recState.value != null && tracker.location.value != null) { backToPlan("Found place cancelled"); return }
    if (!map.followMe) map.farEnds()
    Problems.trace("map", "Found place cancelled: the map stays")
}

/** Back in Plan with a map menu, a place card or a track open: a found place's menu as its „Abbrechen“, the others just close. */
internal fun AppViewModel.backInPlan() = when {
    placeMenus.poiMenu?.let(searchFlow::isCandidate) == true -> cancelFoundPlace()
    placeMenus.mapOverlayOpen -> placeMenus.closeMapOverlays()
    else -> routesFlow.closeShown()
}

/** The map shows the plan again after [what] (owner 2026-11-13 / 2026-11-27): the whole plan, during a tour my position. */
internal fun AppViewModel.backToPlan(what: String) {
    val target = LongRouteCancelCamera.after(plan.points.toList(), route?.points, touring = recState.value != null,
        hasPosition = tracker.location.value != null)
    Problems.trace("map", "$what: camera → ${target::class.simpleName}" +
        ((target as? LongRouteCancelCamera.Target.Fit)?.let { " (${it.points.size} points)" } ?: ""))
    when (target) {
        LongRouteCancelCamera.Target.Me -> map.locate()
        is LongRouteCancelCamera.Target.Fit -> { map.followMe = false; map.freeLookAt = null; events += UiEvent.Fit(target.points) }
        LongRouteCancelCamera.Target.Stay -> Unit
    }
}
