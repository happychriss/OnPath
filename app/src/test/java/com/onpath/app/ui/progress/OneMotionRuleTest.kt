package com.onpath.app.ui.progress

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * „Nur eine Sache bewegt sich“ (owner 2026-11-27, captain: decoration off, live data on): the wait window registers itself
 * ([WaitMotion]), and every decorative busy sign asks [WaitMotion.othersMove] – the plan sheet's running bar, the ring at
 * the point being routed, the small spinners, the map-load pill. Live data (position, the direction arrow) is not asked.
 */
class OneMotionRuleTest {
    private fun src(p: String) = File("src/main/java/com/onpath/app/ui/$p").readText()

    @Test fun theWaitWindowRegistersItself() {
        val w = src("progress/WaitWindow.kt").substringAfter("fun WaitWindowDialog(")
        assertTrue(w.contains("WaitMotion.opened()") && w.contains("WaitMotion.closed()"))
    }

    /** The route's own offline label is words and a still sign (captain 2026-11-30); the orange one of a map in the background turns, never beside a wait window (F-PLAN-33, Chriss 2026-11-30). */
    @Test fun theOfflineStateTopRightDoesNotTurn() {
        val block = src("MapFooter.kt").substringAfter("fun MapCreditTop(").substringBefore("object CreditPlace")
        for (w in listOf("rotate(", "InfiniteTransition", "ProgressIndicator", "animate")) assertTrue("$w in MapCreditTop", !block.contains(w))
    }

    @Test fun everyDecorativeBusySignAsks() {
        val asks = mapOf(
            "progress/WaitPill.kt" to listOf("if (text == null || !WaitMotion.othersMove()) return"),
            "Panels.kt" to listOf("if (planBusy && com.onpath.app.ui.progress.WaitMotion.othersMove())"),
            "NotRoutedBar.kt" to listOf("if (busy && com.onpath.app.ui.progress.WaitMotion.othersMove())"),
            "suggest/SuggestSheet.kt" to listOf("if (taking && com.onpath.app.ui.progress.WaitMotion.othersMove())"),
            "MessageCard.kt" to listOf("if (b.busy && com.onpath.app.ui.progress.WaitMotion.othersMove())"),
            "MapBackgroundUi.kt" to listOf("ui.turning && WaitMotion.othersMove()"),
            "progress/BesideSign.kt" to listOf("if (!WaitMotion.othersMove()) return"),
            "BrowserRow.kt" to listOf("val turning = heldForOneTurn(busy) && com.onpath.app.ui.progress.WaitMotion.othersMove()"),
        )
        for ((file, lines) in asks) for (l in lines) assertTrue("$file: $l", src(file).contains(l))
    }
}
