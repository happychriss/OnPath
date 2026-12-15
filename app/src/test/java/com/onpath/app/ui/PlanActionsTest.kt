package com.onpath.app.ui

import com.onpath.app.testkit.sourceFile
import com.onpath.app.domain.RouteRules
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Owner 2026-10-31 (0.13.5): the plan sheet's ⋯ menu is gone. The sheet has a row of three small icons with a label
 * under each – ✕ Close plan (was "Clear route"; asks "Discard changes?" only with unsaved changes), ⇅ Reverse, ↻ Round
 * trip. Save is ☰ → Save route (under My routes whenever there is a plan; while unsaved also the "Nicht gespeichert ›" sign beside the mode label); Save as copy, Export GPX
 * and Share plan are in My routes → ⋮; Time details = a tap on the time.
 */
class PlanActionsTest {
    private fun src(f: String) = sourceFile(f).readText()

    /** Owner 2026-11-06: ✕ asks nothing any more (also during a tour) – the plan goes under Zuletzt, one Undo brings it back. */
    @Test fun closePlanAsksNothing() {
        assertTrue(src("ui/MapScreen.kt").contains("onNewPlan = if (vm.plan.points.isNotEmpty()) vm.planEdit::clearPlan else null"))
        assertTrue(src("ui/MapScreen.kt").contains("onClear = vm.planEdit::clearPlan")) // piece 21: the ✕ calls the edit slice's clearPlan itself, the forwarder `requestClear` is gone
        // the plan is kept under Zuletzt first, before it leaves the map: PlanEditFlowTest.clearKeepsThePlanForZuletztFirstThenEmptiesInOneUndoStepAndNeverAsks
        // what is unsaved (decides what goes under Zuletzt) = RouteRulesTest.isUnsaved…
        assertFalse(src("ui/RouteDialogs.kt").contains("DiscardPlanDialog"))
    }

    /** Owner 2026-11-01: "Meine Routen" first, Save route under it. */
    @Test fun myRoutesIsTheTopItemSaveUnderIt() {
        assertTrue(RouteRules.saveInMenu(2))
        assertFalse(RouteRules.saveInMenu(1))
        // order and content of ☰ (My routes · Save route · Neu planen · Nur aufzeichnen · Settings, no Start recording, no browser
        // row, no dot, no UnsavedSign): PlanMenuGalleryTest's pictures under verifyPaparazziDebug
    }
}
