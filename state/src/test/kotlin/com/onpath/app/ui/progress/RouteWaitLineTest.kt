package com.onpath.app.ui.progress

import com.onpath.app.domain.WaitStepState
import com.onpath.app.domain.WaitSteps
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import java.util.Locale

/**
 * Captain 2026-12-06 (the owner's rule, Fassung C, everywhere): the route's wait window has a bar (its pieces), so its time
 * left stands at the bar's right end like every other wait window – „läuft seit 0:42 · etwa 1–2 min“ loses both numbers.
 * The time left is the run estimate's upper end ([com.onpath.app.routing.RouteCost.RANGE_HIGH], the „2“ of „1–2 min“)
 * minus the time it runs; past it no label, the line „dauert etwas länger…“.
 */
class RouteWaitLineTest {
    private val before = Locale.getDefault()
    @Before fun german() = Locale.setDefault(Locale.GERMANY)
    @After fun back() = Locale.setDefault(before)

    private fun ui(elapsedS: Int, estimateS: Double?) =
        RouteWaitUi(40, WaitSteps.of(listOf("A → B" to null, "prüfen" to null), 0), null, elapsedS = elapsedS, estimateS = estimateS)

    private fun assertNoNumber(where: String, line: String?) =
        assertFalse("$where: no number in the sentence: $line", line?.contains(Regex("\\d")) == true)

    @Test fun theEstimateStandsAtTheBarNotInTheSentence() {
        // 90 s estimate → „etwa 1–2 min“ before; its upper end 135 s, 42 s run: 93 s left → „2 Min.“
        val w = ui(42, 90.0).window
        assertEquals("the time left at the bar's right end", "Noch ca. 2 Min.", w.barLabel)
        assertNoNumber("with an estimate", w.line)
        assertEquals(1, w.pieces)
        assertEquals(WaitStepState.NOW, w.steps[0].state)
    }

    @Test fun pastTheEstimateNoLabelButTakesLonger() {
        val w = ui(140, 90.0).window
        assertNull("past the estimate's upper end: no number at the bar", w.barLabel)
        assertEquals("dauert etwas länger…", w.line)
    }

    @Test fun withoutAnEstimateNoTimeAnywhere() {
        val none = ui(42, null).window
        assertNull(none.barLabel)
        assertNoNumber("without an estimate", none.line)
        val short = ui(2, 4.0).window
        assertNull("a run of a few seconds says no time", short.barLabel)
        assertNoNumber("a short run", short.line)
    }
}
