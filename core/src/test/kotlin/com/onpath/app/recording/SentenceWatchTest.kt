package com.onpath.app.recording

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Full suite on the Pixel 7, 2026-12-11 (captain): a sentence `speak` accepts but the engine never starts (Android froze
 * com.google.android.tts, or it hangs) must not leave a turn untold – no word and no vibration. The same for an engine
 * whose start never answers: every cue then waits as `pending`, the tour counts the voice as speaking (STARTING).
 */
class SentenceWatchTest {
    private val limit = 3_000L

    @Test fun aDirectionThatNeverStartsIsNoticed() {
        val w = SentenceWatch(limit)
        w.asked("cue-1", nowMs = 10_000)
        assertEquals("not yet", emptyList<String>(), w.overdue(10_000 + limit - 1))
        assertEquals("no onStart within the limit: not spoken", listOf("cue-1"), w.overdue(10_000 + limit))
        assertEquals("reported once", emptyList<String>(), w.overdue(10_000 + 2 * limit))
    }

    @Test fun aDirectionThatStartsIsNotReported() {
        val w = SentenceWatch(limit)
        w.asked("cue-1", 0)
        w.answered("cue-1")
        assertTrue(w.overdue(10 * limit).isEmpty())
    }

    @Test fun anEngineWhoseStartNeverAnswersIsNoticed() {
        val w = SentenceWatch(limit)
        w.engineAsked(5_000)
        assertFalse(w.engineSilent(5_000 + limit - 1))
        assertTrue("the engine's start got no answer within the limit", w.engineSilent(5_000 + limit))
        assertFalse("reported once", w.engineSilent(5_000 + 2 * limit))
    }

    @Test fun anEngineThatAnswersIsNotSilent() {
        val w = SentenceWatch(limit)
        w.engineAsked(0)
        w.engineAnswered()
        assertFalse(w.engineSilent(10 * limit))
    }

    @Test fun theVoicesHaveTheirOwnTimeAfterTheStart() {
        val w = SentenceWatch(limit)
        w.engineAsked(0)
        w.engineAsked(2_900, withinMs = 2_500) // the start was answered late: the voices are asked for
        assertFalse("the start's own check comes too early now", w.engineSilent(limit))
        assertFalse(w.engineSilent(5_399))
        assertTrue(w.engineSilent(5_400))
    }

    @Test fun aDirectionCutByTheNextOneIsNotReported() {
        val w = SentenceWatch(limit)
        w.asked("cue-1", 0)
        w.asked("cue-2", 500) // QUEUE_FLUSH: cue-1 is gone, whether or not the engine says onStop for it
        w.answered("cue-2")
        assertTrue(w.overdue(10 * limit).isEmpty())
    }

    @Test fun theMeasuredLimitLeavesTheTurnTimeToBeVibrated() {
        assertTrue("worst start seen 1.5 s (field), 2× that", SentenceWatch.SILENT_AFTER_MS >= 3_000)
        assertTrue("slowest reading of the voices seen 1.8 s", SentenceWatch.VOICES_AFTER_MS > 1_800)
        assertTrue("VoiceOutage vibrates the turn within 6 s", SentenceWatch.SILENT_AFTER_MS + SentenceWatch.VOICES_AFTER_MS < 6_000)
    }
}
