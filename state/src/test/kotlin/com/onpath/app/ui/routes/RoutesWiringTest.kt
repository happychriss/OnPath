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
    private val host = sourceFile("ui/routes/AppRoutesHost.kt").readText()

    @Test fun theHostHandsEachCallToTheViewModelMemberTheOldBodyUsed() {
        for (line in listOf(
            "override fun syncMarkSeen(t: Tour) = vm.syncMarkSeen(t)",
            "override fun routeSavedPlan(id: Long) = vm.syncedRouting.routeSyncedPlans(listOf(id), routed = vm.dayPick::routed)",
            "override fun syncRoutingCheck(t: Tour, pts: List<GeoPoint>) = vm.syncedRouting.syncRoutingCheck(t, pts)",
            "override fun tourChanged(id: Long) = Backups.tourChanged(vm.getApplication(), id)",
            "override fun syncForget(uuid: String) { vm.sync.files.marks.remove(uuid) }",
            "override fun syncChanged(why: String) = vm.sync.changed(why)",
        )) assertTrue("the host says: $line", host.contains(line))
    }
}
