package com.onpath.app.sync

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SyncLimitsTest {
    @Test fun fiveHundredTours() { // owner 2026-12-06 13:21 (was 250)
        assertEquals(500, SyncLimits.MAX_TOURS)
        assertTrue(SyncLimits.canAdd(0))
        assertTrue(SyncLimits.canAdd(499)) // the 500th may still be saved
        assertFalse(SyncLimits.canAdd(500)) // the 501st is refused
        assertFalse(SyncLimits.canAdd(800))
    }

    @Test fun amberFromEightyPercent() {
        assertEquals(400, SyncLimits.WARN_TOURS)
        assertFalse(SyncLimits.nearlyFull(399))
        assertTrue(SyncLimits.nearlyFull(400))
    }
}
