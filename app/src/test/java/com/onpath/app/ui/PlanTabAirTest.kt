package com.onpath.app.ui

import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * The PLANEN tab on the plan card (tester feedback, owner 2026-12-13 punkt 12, picture punkt12-planen-abstand): 8 dp air
 * above it instead of sitting in the card's round corner, left on one line with the search field and the chips (all in
 * the body's 16 dp side padding – the tab gets no own side offset). Screenshots: planEmpty and the other plan frames.
 */
class PlanTabAirTest {
    private val panel = File("src/main/java/com/onpath/app/ui/PlanPanel.kt").readText()

    @Test fun eightDpAboveTheTabFlushWithTheContent() {
        assertEquals(8.dp, PlanSpacing.ABOVE_TAB)
        val tab = panel.lines().single { "handleStart = {" in it }
        assertTrue("the tab gets its air on top: $tab", "Box(Modifier.padding(top = PlanSpacing.ABOVE_TAB)) { PlanModeLabel(" in tab)
        assertTrue("no side offset of its own: $tab", "start =" !in tab && "horizontal" !in tab)
    }
}
