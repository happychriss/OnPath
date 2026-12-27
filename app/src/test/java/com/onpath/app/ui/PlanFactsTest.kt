package com.onpath.app.ui

import org.junit.Assert.assertEquals
import org.junit.Test

/** The plan card's one row of numbers (Chriss 2026-12-26): the largest sizes that fit; a wrap never costs a line for ↓. */
class PlanFactsTest {
    private val rows = listOf(listOf(60f, 70f, 60f), listOf(60f, 50f, 60f), listOf(44f, 50f, 50f))
    @Test fun theLargestSizesThatFit() = assertEquals(0, PlanFacts.pick(rows, room = 206f, gap = 8f))
    @Test fun smallerWhereItIsTight() = assertEquals(listOf(1, 2), listOf(PlanFacts.pick(rows, 205f, 8f), PlanFacts.pick(rows, 160f, 8f)))
    @Test fun noneFitsAtALargeFont() = assertEquals(-1, PlanFacts.pick(rows, 159f, 8f))
    @Test fun linesAWrapTakes() = assertEquals(listOf(1, 2, 3), listOf(300f, 150f, 80f).map { PlanFacts.lines(listOf(70f, 70f, 70f), it, 8f) })
}
