package com.onpath.app.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** The tour's bottom bar (owner 2026-11-06): readable colours, light ones too (the locked look of the hold lock). */
class TourActionBarTest {
    private val bar = File("src/main/java/com/onpath/app/ui/TourActionBar.kt").readText()

    private fun contrast(a: Color, b: Color): Double {
        val (l1, l2) = listOf(a.luminance() + 0.05, b.luminance() + 0.05).sortedDescending()
        return l1 / l2
    }

    @Test fun readableColours() {
        assertTrue(contrast(TourActions.OnGoTonal, TourActions.GoTonal) >= 7.0)
        assertTrue(contrast(TourActions.OnEditTonal, TourActions.EditTonal) >= 7.0)
        assertTrue(contrast(OnPathColors.CardWhite, OnPathColors.ActionEdit) >= 4.5)
        assertTrue(contrast(OnPathColors.ActionGo, OnPathColors.CardWhite) >= 4.5)
    }

    /**
     * Tester feedback (owner 2026-12-13, punkt 11): „Tour beenden“ white with an edge, neutral – never green, never red;
     * „Weiter“ stays green filled. Both states: strong (a tap) = solid edge, pale (hold) = dashed edge, so the locked
     * „Weiter“ (light green, filled) and „Tour beenden“ (white, dashed) stay told apart.
     */
    @Test fun endIsNeutralWhiteWithAnEdge() {
        assertEquals(OnPathColors.CardWhite, TourActions.EndGround)
        for (c in listOf(TourActions.EndInk, TourActions.EndEdge, TourActions.EndHeld)) assertTrue("not neutral: $c", grey(c))
        assertTrue(contrast(TourActions.EndInk, TourActions.EndGround) >= 7.0)
        assertTrue("edge must show (≥ 3:1)", contrast(TourActions.EndEdge, TourActions.EndGround) >= 3.0)
        assertTrue(contrast(OnPathColors.CardWhite, TourActions.EndHeld) >= 4.5) // the hold band's white words
        // the two pale buttons differ in ground: Weiter light green filled, Tour beenden white
        assertNotEquals(TourActions.GoTonal, TourActions.EndGround)
        assertTrue("Tour beenden no longer the dark green", !bar.contains("TourActions.EndStrong"))
        assertTrue("the pale Tour beenden has a dashed edge", bar.contains("dashed = true"))
    }

    private fun grey(c: Color): Boolean = maxOf(c.red, c.green, c.blue) - minOf(c.red, c.green, c.blue) < 0.06f

}
