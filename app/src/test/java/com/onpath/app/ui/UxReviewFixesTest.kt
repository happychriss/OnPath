package com.onpath.app.ui

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Wiring of the UX logic rules that live in Compose
 * screens / the ViewModel and so cannot be run on the JVM: the source is checked instead (like PlanStatusTest).
 */
class UxReviewFixesTest {
    private val map = File("src/main/java/com/onpath/app/ui/MapScreen.kt").readText()

    /** Problem 3 (owner Q1): the activity in Plan during a tour opens the same check-and-switch sheet as Navigate. */
    @Test fun activityInPlanDuringATourOpensTheCheckSheet() {
        val plan = map.substringAfter("PlanMode(vm, rec,").substringBefore("navigate = {")
        assertTrue(plan, plan.contains("onActivity = { if (rec != null) vm.activityCheckSlice.openActivityCheck() else showActivity = true }"))
        assertTrue(map.contains("ActivitySwitchSheet(it, vm.activityCheckSlice::chooseActivity, vm.activityCheckSlice::closeActivityCheck"))
        // a proposal chosen in Plan is answered in Navigate (Take new route / Keep) = ActivityCheckFlowTest
        // .chosenInPlanDuringATourTheQuestionIsAskedInNavigateAfterTheCommand (the slice's own lines, test clean-up G09, 2026-11-19)
    }

    /** Owner 2026-11-27: the restore question only when Documents/OnPath is on the phone – a new user never sees it. */
    @Test fun restoreIsOfferedOnlyWhenAnOldBackupFolderIsThere() {
        assertTrue(RestoreOfferRule.offer(offeredBefore = false, toursInApp = 0, folderThere = true))
        assertFalse("a new user: no folder", RestoreOfferRule.offer(offeredBefore = false, toursInApp = 0, folderThere = false))
        assertFalse("asked once", RestoreOfferRule.offer(offeredBefore = true, toursInApp = 0, folderThere = true))
        assertFalse("tours in the app already", RestoreOfferRule.offer(offeredBefore = false, toursInApp = 3, folderThere = true))
    }

    @Test fun firstStartDialogsComeOneAfterTheOther() {
        val main = File("src/main/java/com/onpath/app/MainActivity.kt").readText()
        // no system dialog at the first screen: the welcome page, location only from the guide after its explanation
        assertTrue(main.contains("else vm.setup.setupWelcome = true"))
    }

}
