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
    private val store = sourceFile("ui/plan/AppPlacesStore.kt").readText()

    @Test fun theStoreOfTheKeptPlacesPassesTheOldArgumentsOn() {
        listOf(
            "override fun backupChanged() = Backups.placesChanged(vm.getApplication())",
            "override fun syncChanged() = vm.sync.changed(\"kept places\")",
        ).forEach { assertTrue("AppPlacesStore must have: $it", store.contains(it)) }
        // the restore and the browser sync drop the cache of the kept places through their hosts
        assertTrue(sourceFile("ui/AppImportExportHost.kt").readText().contains("override var savedPlaces: com.onpath.app.search.SavedPlaces?\n        get() = vm.keptPlaces.savedPlaces\n        set(v) { vm.keptPlaces.savedPlaces = v }"))
        assertTrue(sourceFile("ui/sync/AppSyncHost.kt").readText().contains("override fun placesChanged() { vm.keptPlaces.savedPlaces = null }"))
    }
}
