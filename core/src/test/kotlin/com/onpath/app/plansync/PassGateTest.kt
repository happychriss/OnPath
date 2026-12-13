package com.onpath.app.plansync

import com.onpath.app.plansync.PassGate.Step
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The rule for a sync during a recording (Chriss 2026-12-06, „Ja, so, vor dem Release“; captain's go on C): only
 * what was asked for syncs: the manual ⟳ / pull, the phone's own changes (save, rename, delete, star → PlanSync.changed) and –
 * Chriss 2026-12-13 – My routes / Browser sync being open (the pass on open, its 15 s poll). The tour's end runs the full pass.
 */
class PassGateTest {
    @Test fun inARecordingOnlyAChangeOrTheManualSyncRunsAndOnlyHalf() {
        val gate = PassGate()
        assertEquals("a change / the ⟳ during a tour: send and fetch", Step.HALF, gate.next(touring = true, send = true))
        assertEquals("the app back, the network back during a tour: nothing", Step.SKIP, gate.next(touring = true))
        assertEquals("the tour's end: the full pass", Step.FULL, gate.next(touring = false))
        assertEquals("no tour: always the full pass", Step.FULL, gate.next(touring = false, send = true))
    }

    @Test fun thePairingHandshakeStillWinsOnceDuringATour() {
        val gate = PassGate()
        gate.arm()
        assertEquals(Step.HANDSHAKE, gate.next(touring = true, send = true))
        assertEquals("one per scan", Step.HALF, gate.next(touring = true, send = true))
        assertEquals(Step.SKIP, gate.next(touring = true))
    }

    @Test fun inARecordingMyRoutesPollsAndPullsOnOpenEveryOtherScreenAsksNothing() {
        assertEquals("the poll on My routes during a tour", SyncPoll.BASE_MS, SyncPoll.everyMs(visible = true, paired = true, recording = true, routesScreen = true))
        assertEquals("no poll on the other screens", 0L, SyncPoll.everyMs(visible = true, paired = true, recording = true, routesScreen = false))
        assertTrue("the pass on open during a tour", SyncPoll().openDue(1_000_000, paired = true, busy = false))
        assertTrue("the ⟳ / pull starts during a tour too", SyncPoll.pullStarts(paired = true, quiet = false))
        assertFalse("the server's quiet wins over the ⟳", SyncPoll.pullStarts(paired = true, quiet = true))
    }
}
