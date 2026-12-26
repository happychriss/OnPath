package com.onpath.app.ui

import com.onpath.app.cells.CellId
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Chriss 2026-12-26: × puts the overview pill away for this area; a small pan does not bring it back, another area has its own.
 * Here, not in :app: it writes Compose state, which leaves the picture tests of the same JVM without their second layout pass.
 */
class OverviewClosedTest {
    private val cell = CellId(543, 361)

    @Test fun closedForThisAreaOnly() {
        val closed = OverviewClosed()
        assertFalse(closed.covers(setOf(cell)))
        closed.close(setOf(cell))
        assertTrue(closed.covers(setOf(cell, CellId(cell.x + 1, cell.y - 1))))
        assertFalse(closed.covers(setOf(cell, CellId(cell.x + 3, cell.y))))
        assertFalse("nothing missing in view: nothing closed", closed.covers(emptySet()))
    }
}
