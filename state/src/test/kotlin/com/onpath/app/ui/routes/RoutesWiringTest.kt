package com.onpath.app.ui.routes

import com.onpath.app.testkit.sourceFile
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The view model's wiring of [RoutesSlice] / [RoutesGoSlice] (rebuild phase 2 pieces 13, 14) – only what no functional test sees.
 * The slices' flows are RoutesFlowTest and its neighbours; the view model's store, host and forwarders run end to end in
 * CorePlanE2ETest, CoreFieldE2ETest, MultiDayTourE2ETest, DoneTourReviewE2ETest, RouteThumbE2ETest, CorePlanLinkE2ETest,
 * RoutesActivityFilterE2ETest; the order of declaration is ViewModelInitOrderTest / RecalcStartOrderTest and StartSmokeE2ETest
 * (cleanup 2026-12-15: their line pins went). What stays: the host's backup and sync hooks – class 1, which no E2E test of a
 * route watches (RoutesFlowTest sees that the slice calls them, not where the view model sends them).
 */
class RoutesWiringTest {
    private val vm = sourceFile("ui/AppViewModel.kt").readText()

    private val host: String get() {
        val start = "private val routesHost = object : com.onpath.app.ui.routes.RoutesHost {"
        assertTrue("anchor found: $start", vm.contains(start))
        return vm.substringAfter(start).substringBefore("    val routesFlow")
    }

    @Test fun theHostHandsEachCallToTheViewModelMemberTheOldBodyUsed() {
        for (line in listOf(
            "override fun syncMarkSeen(t: Tour) = this@AppViewModel.syncMarkSeen(t)",
            "override fun routeSavedPlan(id: Long) = syncedRouting.routeSyncedPlans(listOf(id), routed = dayPick::routed)",
            "override fun syncRoutingCheck(t: Tour, pts: List<GeoPoint>) = this@AppViewModel.syncedRouting.syncRoutingCheck(t, pts)",
            "override fun tourChanged(id: Long) = Backups.tourChanged(getApplication(), id)",
            "override fun syncForget(uuid: String) { sync.files.marks.remove(uuid) }",
            "override fun syncChanged(why: String) = sync.changed(why)",
        )) assertTrue("the host says: $line", host.contains(line))
    }
}
