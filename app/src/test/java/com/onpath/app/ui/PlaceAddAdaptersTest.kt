package com.onpath.app.ui

import com.onpath.app.testkit.sourceFile
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The view model's side of the add slice (rebuild phase 2 piece 11) – only what no functional test sees. The slice's flows are
 * PlaceAddFlowTest and PlaceMenusFlowTest (:state); the view model's host runs end to end in CorePlanE2ETest, CoreFieldE2ETest,
 * CorePoiTapE2ETest, RandomTapsPlanE2ETest, CoreDeleteE2ETest (cleanup 2026-12-15: their line pins went). What stays: the hold's
 * router is the leg cache + the engine and a leg without a way is a failure (an E2E without real routing data accepts a measure
 * on the paths and a failed one alike, so it cannot tell), and the view model's end stops a running measure (nothing a test watches).
 */
class PlaceAddAdaptersTest {
    private val vm = sourceFile("ui/AppViewModel.kt").readText()

    @Test fun theSlicesCollaboratorsAreTheViewModelsOwnAndTheRouterIsTheEngineStayingHere() {
        assertTrue(vm.contains("    private val holdRouter = com.onpath.app.ui.plan.HoldRouter { a, b, act, level, cancel -> routedLength(a, b, act, level, cancel) }\n"))
        assertTrue("routedLength was found", vm.contains("    private fun routedLength("))
        val routed = vm.substringAfter("    private fun routedLength(").substringBefore("\n    }\n")
        assertTrue(routed, routed.contains("planRoute.legCache.lookup(a, b, act, level)?.let { return it.leg.distanceM }"))
        assertTrue(routed, routed.contains("val r = Planner(planRoute.routingEngine(), cancel, legs = planRoute.legCache).plan(listOf(a, b), act, level)"))
        assertTrue(routed, routed.contains("if (r.legs.any { it.straight }) throw com.onpath.app.routing.RoutingException(r.error ?: \"no route for the leg\")"))
        // the view model's end stops a running measure
        assertTrue(vm.contains("        placeAdd.close()\n        planRoute.close() // the four routing threads\n"))
    }
}
