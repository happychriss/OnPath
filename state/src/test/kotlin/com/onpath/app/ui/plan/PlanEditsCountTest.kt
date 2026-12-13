package com.onpath.app.ui.plan

import com.onpath.app.routing.GeoPoint
import com.onpath.app.testkit.ProblemsRule
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

/**
 * [PlanDocument.edits] – the plan's own changes, what a round trip's way back to its cards compares (owner 2026-12-13: Back
 * after „Übernehmen“ goes to the cards only while the plan is the one taken): every edit, Undo and Redo counts, the
 * router's snap of the points onto their ways does not.
 */
class PlanEditsCountTest {
    @get:Rule val problems = ProblemsRule()

    private class Store : PlanStore {
        override var points: List<GeoPoint> = emptyList()
        override var pinned: Set<GeoPoint> = emptySet()
        override var savedName: String? = null
        override var savedId: Long = -1L
        override var savedPoints: List<GeoPoint>? = null
        override var anchorsJson: String? = null
    }

    private fun g(lat: Double) = GeoPoint(lat, 6.94)

    @Test fun editsUndoAndRedoCountTheSnapDoesNot() {
        val d = PlanDocument(Store())
        d.edit { addAll(listOf(g(51.16), g(51.17), g(51.16))) }
        val taken = d.edits
        d.moveSnapped(d.points.toList(), listOf(g(51.1601), g(51.1702), g(51.1603)))
        assertEquals("the router's snap is no change of the plan", taken, d.edits)
        d.edit { add(1, g(51.18)) }
        assertEquals(taken + 1, d.edits)
        d.undo()?.let(d::replace)
        val afterUndo = d.edits
        assertEquals("Undo is a change", true, afterUndo > taken + 1)
        d.redo()?.let(d::replace)
        assertEquals("Redo too", true, d.edits > afterUndo)
        val n = d.edits
        d.undo(); d.undo(); d.undo() // the last ones find nothing to undo
        d.redo()?.let(d::replace)
        assertEquals(true, d.edits > n)
    }
}
