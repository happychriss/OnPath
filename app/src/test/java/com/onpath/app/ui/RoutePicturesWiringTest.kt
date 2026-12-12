package com.onpath.app.ui

import com.onpath.app.testkit.sourceFile
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Phase 2 piece 6: the route pictures and the demo rides moved from AppViewModel to plain classes in :app. What these
 * helpers decide is covered by ThumbRules / OverviewRules / RouteThumbsTest / OverviewPicturesTest / DemoPathTest /
 * NavSimStartTest / DemoRulesTest (:state); the picture work itself by RouteThumbE2ETest / OverviewSwipeE2ETest. This pins
 * the wiring: what the view model hands in and forwards, and the stored places / guards that moved verbatim.
 */
class RoutePicturesWiringTest {
    private val vm = sourceFile("ui/AppViewModel.kt").readText()
    private fun has(src: String, what: String, regex: Boolean = false) =
        assertTrue("not found: $what", if (regex) Regex(what).containsMatchIn(src) else src.contains(what))

    private fun block(start: String): String {
        val a = vm.indexOf(start); assertTrue("not found: $start", a >= 0)
        return vm.substring(a, vm.indexOf("        })\n", a))
    }

    @Test fun thePicturesHostAdapterForwardsEachMemberToItsOwn() {
        val b = block("object : RoutePicturesHost {")
        for (l in listOf(
            "override val mode: AppMode get() = this@AppViewModel.tourSession.mode",
            "override val recState: StateFlow<RecState?> get() = this@AppViewModel.recState",
            "override val settings: AppSettings get() = this@AppViewModel.settingsSlice.settings",
            "override val dataFiles: DataFiles get() = this@AppViewModel.dataFiles",
            "override val devToolsShown: Boolean get() = this@AppViewModel.settingsSlice.devToolsShown",
            "override fun detailedAreas() = this@AppViewModel.mapData.detailedAreas()",
            "override fun packageAreas() = this@AppViewModel.mapData.packageAreas()",
            "override suspend fun followedPlanLine(t: Tour) = this@AppViewModel.followedPlanLine(t)")) has(b, l)
    }

    @Test fun theDemoHostAdapterForwardsEachMemberToItsOwn() {
        val b = block("object : DemoRidesHost {")
        for (l in listOf(
            "override val route: PlannedRoute? get() = this@AppViewModel.route",
            "override val shown: ShownTrack? get() = this@AppViewModel.routesFlow.shown",
            "override val activity: Activity get() = this@AppViewModel.planRoute.activity",
            "override val recState: StateFlow<RecState?> get() = this@AppViewModel.recState",
            "override val tours: List<Tour> get() = this@AppViewModel.routes.tours",
            "override fun planFactors() = this@AppViewModel.planRoute.planFactors()",
            "override fun sayInfo(text: String, place: NoticePlace) = this@AppViewModel.notices.sayInfo(text, place)",
            "override fun sayError(text: String, place: NoticePlace) = this@AppViewModel.notices.sayError(text, place)",
            "override fun initialCamera() = this@AppViewModel.initialCamera()")) has(b, l)
    }
}
