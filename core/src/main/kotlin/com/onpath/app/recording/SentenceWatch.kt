package com.onpath.app.recording

/**
 * Which spoken sentences the speaker watches for a start that never comes ([Speaker]: `speak` returned SUCCESS, but the
 * engine sends no `onStart` / `onDone` / `onError` – a frozen or hung engine). A sentence it gives up on counts as not
 * spoken: the turn it was for is given by vibration, as when the voice is missing. The engine's start (`TextToSpeech`
 * init) is watched the same way. Pure, times in ms of one clock (elapsedRealtime); the caller polls [overdue].
 */
class SentenceWatch(private val silentAfterMs: Long) {
    private val asked = LinkedHashMap<String, Long>()
    private var engineDue: Long? = null

    /**
     * `speak` accepted direction [id] at [nowMs] (spoken with QUEUE_FLUSH: the earlier ones are dropped). (The phone setup's test sentence has its own longer watch,
     * [com.onpath.app.setup.VoiceSetup.SILENT_AFTER_MS].)
     */
    fun asked(id: String, nowMs: Long) {
        asked.clear() // QUEUE_FLUSH: the new direction replaces what was still waiting – only it can stay silent now
        asked[id] = nowMs
    }

    /** The engine started, finished, stopped or refused [id]: no longer watched. */
    fun answered(id: String?) { id?.let { asked.remove(it) } }

    /** The sentences that got no answer within [silentAfterMs] (removed: each is reported once). */
    fun overdue(nowMs: Long): List<String> {
        val late = asked.filterValues { nowMs - it >= silentAfterMs }.keys.toList()
        late.forEach { asked.remove(it) }
        return late
    }

    /** The engine was asked at [nowMs] to start, or for its voices; it has [withinMs] (replaces what it was asked before). */
    fun engineAsked(nowMs: Long, withinMs: Long = silentAfterMs) { engineDue = nowMs + withinMs }

    /** The engine is ready, or is known not to be. */
    fun engineAnswered() { engineDue = null }

    /** The engine has not answered in its time (reported once). */
    fun engineSilent(nowMs: Long): Boolean {
        if (nowMs < (engineDue ?: return false)) return false
        engineDue = null
        return true
    }

    fun clear() { asked.clear(); engineDue = null }

    companion object {
        /**
         * No `onStart` / no init answer this long = silent. Measured (`Speech started after N ms`, the voice
         * check's init): Pixel 7 4–1089 ms (the first sentence after an idle engine ~1.0–1.1 s), init ~0.5 s; emulator
         * 1–495 ms, init ~0.3 s; the owner's field ride 0.1–0.9 s, 1.5 s at the first sentence. 2× the worst
         * seen – and inside [VoiceOutage]'s 6 s, so the turn the sentence was for is still vibrated.
         */
        const val SILENT_AFTER_MS = 3_000L

        /**
         * The engine answered its start and is asked for its voices (off the main thread): a slow reading is waited for,
         * as when it held the main thread; only one this long counts as hung. Measured: Pixel 7 0.1–0.5 s,
         * S10 1 s, slow emulators up to 1.8 s; GitHub's emulator once more than 2.5 s (E2E run 49396929598 – a watch of
         * 2.5 s gave the voice up there: three engines, the first sentence 20 s late, the voice failed for the tour).
         * What is due meanwhile is vibrated at once; its sentence waits [WAIT_MS] / [TURN_WAIT_MS].
         */
        const val VOICES_HUNG_MS = 20_000L

        /** A sentence due before the engine is ready waits this long, then it lapses (measured there: ready after 3.7 s, up to 8 s). */
        const val WAIT_MS = 8_000L

        /** A turn's sentence waits only this long: said later, the turn would be behind the rider. */
        const val TURN_WAIT_MS = 3_000L
    }
}
