package com.onpath.app.ui

import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * The PLANEN tab on the plan card (tester feedback, owner 2026-12-13 punkt 12, picture punkt12-planen-abstand): 8 dp air
 * above it instead of sitting in the card's round corner, left on one line with the search field and the chips (all in
 * the body's 16 dp side padding – the tab gets no own side offset). Screenshots: planEmpty and the other plan frames.
 */
class PlanTabAirTest {
    @Test fun eightDpAboveTheTabFlushWithTheContent() {
        assertEquals(8.dp, PlanSpacing.ABOVE_TAB)
    }
}
