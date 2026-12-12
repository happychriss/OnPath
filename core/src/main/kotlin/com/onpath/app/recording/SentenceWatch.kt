package com.onpath.app.recording

/**
 * Which spoken sentences the speaker watches for a start that never comes ([Speaker]: `speak` returned SUCCESS, but the
 * engine sends no `onStart` / `onDone` / `onError` – a frozen or hung engine). A sentence it gives up on counts as not
 * spoken: the turn it was for is given by vibration, as when the voice is missing. The engine's start (`TextToSpeech`
 * init) is watched the same way. Pure, times in ms of one clock (elapsedRealtime); the caller polls [overdue].
 */
class SentenceWatch(private val silentAfterMs: Long) {
    private val asked = LinkedHashMap<String, Long>()
    private var engineAskedAt: Long? = null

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

    /** The engine was asked to start ([Speaker.start]) at [nowMs]. */
    fun engineAsked(nowMs: Long) { engineAskedAt = nowMs }

    /** The engine answered its start (any status). */
    fun engineAnswered() { engineAskedAt = null }

    /** The engine has not answered its start within [silentAfterMs] (reported once). */
    fun engineSilent(nowMs: Long): Boolean {
        val at = engineAskedAt ?: return false
        if (nowMs - at < silentAfterMs) return false
        engineAskedAt = null
        return true
    }

    fun clear() { asked.clear(); engineAskedAt = null }

    companion object {
        /**
         * No `onStart` / no init answer this long = silent. Measured 2026-12-11 (`Speech started after N ms`, the voice
         * check's init): Pixel 7 4–1089 ms (the first sentence after an idle engine ~1.0–1.1 s), init ~0.5 s; emulator
         * 1–495 ms, init ~0.3 s; the owner's field ride 2026-11-07 0.1–0.9 s, 1.5 s at the first sentence. 2× the worst
         * seen – and inside [VoiceOutage]'s 6 s, so the turn the sentence was for is still vibrated.
         */
        const val SILENT_AFTER_MS = 3_000L
    }
}
