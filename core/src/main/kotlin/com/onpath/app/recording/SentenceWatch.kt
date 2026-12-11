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
     * `speak` accepted direction [id] at [nowMs]. (The phone setup's test sentence has its own longer watch,
     * [com.onpath.app.setup.VoiceSetup.SILENT_AFTER_MS].)
     */
    fun asked(id: String, nowMs: Long) {
        if (WATCHED) asked[id] = nowMs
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
    fun engineSilent(nowMs: Long): Boolean = false

    fun clear() { asked.clear(); engineAskedAt = null }

    private companion object {
        /** Today (2026-12-11) only the setup's test sentence is watched (Speaker): a direction on a tour is not. */
        const val WATCHED = false
    }
}
