package com.onpath.app.ui

import com.onpath.app.testkit.sourceFile
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The view model's side of the add slice – only what no functional test sees: the view model's end stops a running measure and
 * the routing threads (nothing a JVM test can watch: the view model is Android). The slice's flows are PlaceAddFlowTest and
 * PlaceMenusFlowTest, the real router of the hold (a leg without a way is a failure) is EngineHoldRouterTest (:state), the host
 * runs end to end in CorePlanE2ETest, CoreFieldE2ETest, CorePoiTapE2ETest, RandomTapsPlanE2ETest, CoreDeleteE2ETest.
 */
class PlaceAddAdaptersTest {
    private val vm = sourceFile("ui/AppViewModel.kt").readText()

    @Test fun theViewModelsEndStopsAMeasureAndTheRoutingThreads() {
        assertTrue(vm.contains("        placeAdd.close()\n        planRoute.close() // the four routing threads\n"))
    }
}
