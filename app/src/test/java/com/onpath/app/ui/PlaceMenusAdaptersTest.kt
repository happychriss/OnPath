package com.onpath.app.ui

import com.onpath.app.testkit.sourceFile
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The view model's side of the kept places (rebuild phase 2 piece 12) – only what no functional test sees. The menus' and the
 * kept places' flows are PlaceMenusFlowTest (:state); the view model's host and forwarders run end to end in CorePoiTapE2ETest,
 * KeptPlacesE2ETest, CorePlanE2ETest, CoreDeleteE2ETest, CoreFieldE2ETest, RandomTapsPlanE2ETest (cleanup 2026-12-15: their line
 * pins went). What stays: the backup and the browser sync hear of a changed kept place, and a restore / a browser sync drops the
 * cache – class-1 hooks no E2E test watches (KeptPlacesE2ETest checks the search, not the backup or the sync).
 */
class PlaceMenusAdaptersTest {
    private val vm = sourceFile("ui/AppViewModel.kt").readText()
    private val keptHead = "    val keptPlaces: com.onpath.app.ui.plan.KeptPlacesSlice = com.onpath.app.ui.plan.KeptPlacesSlice("
    private val keptEnd = "\n    )\n    /** The point the last edit added or moved: the map's spinner"
    private val keptBlock = vm.substringAfter(keptHead).substringBefore(keptEnd)

    @Test fun theStoreOfTheKeptPlacesPassesTheOldArgumentsOn() {
        assertTrue("the keptPlaces block", vm.contains(keptHead) && vm.substringAfter(keptHead).contains(keptEnd) &&
            keptBlock.contains("object : com.onpath.app.ui.plan.PlacesStore"))
        listOf(
            "override fun backupChanged() = com.onpath.app.backup.Backups.placesChanged(getApplication())",
            "override fun syncChanged() = sync.changed(\"kept places\")",
        ).forEach { assertTrue("the keptPlaces block must have: $it", keptBlock.contains(it)) }
        // the restore and the browser sync drop the cache of the kept places through their hosts
        assertTrue(vm.contains("            override var savedPlaces: com.onpath.app.search.SavedPlaces?\n                get() = keptPlaces.savedPlaces\n                set(v) { keptPlaces.savedPlaces = v }"))
        assertTrue(sourceFile("ui/sync/AppSyncHost.kt").readText().contains("override fun placesChanged() { vm.keptPlaces.savedPlaces = null }"))
    }
}
