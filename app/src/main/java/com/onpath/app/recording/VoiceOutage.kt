package com.onpath.app.recording

import android.content.Context
import com.onpath.app.data.AppSettings
import com.onpath.app.data.Prefs
import com.onpath.app.debug.Problems
import com.onpath.app.navigation.Phrase
import com.onpath.app.navigation.VoiceText

/**
 * The spoken directions on a tour and their stand-in ([VoiceReady]): asked at every cue, each outage said once in the problem
 * log, and the turn whose sentence could not be played is vibrated at once ([turn] / [failed]). Main thread.
 */
class VoiceOutage(private val context: Context, private val vibrate: (LongArray) -> Unit) {
    private var last: VoiceReady.No? = null
    private var turn: LongArray? = null
    private var turnAt = 0L

    /** The voice speaks now (with [speaker], null = not started on this tour). */
    fun speaks(cfg: AppSettings, speaker: Speaker?): Boolean {
        val prefs = Prefs(context)
        val why = VoiceReady.why(cfg.junctionGuide, prefs.voiceHeard, prefs.voiceStatus, speaker?.canSpeak,
            speaker?.failed == true, Speaker.muted(context))
        if (why != last) {
            last = why
            if (why != null && why != VoiceReady.No.SETTING) Problems.warn("voice", "The voice does not speak ($why): turns are vibrated instead")
        }
        return why == null
    }

    /**
     * Says [phrase] with [speaker] (traced: the problem log shows what the voice was asked to say). While the engine still
     * loads it is vibrated at once ([meanwhile]) and the sentence waits; a turn's only shortly, never said behind the rider.
     */
    fun say(phrase: Phrase, speaker: Speaker) {
        val text = VoiceText.of(phrase)
        Problems.trace("voice", "To say: $text")
        if (speaker.state == Speaker.State.STARTING) meanwhile(phrase)?.let(vibrate)
        speaker.say(text, if (phrase is Phrase.Junction) SentenceWatch.TURN_WAIT_MS else SentenceWatch.WAIT_MS)
    }

    /** A turn the voice tells: [pattern] is vibrated if its sentence fails within [TURN_MS]. */
    fun turn(pattern: LongArray, nowMs: Long) { turn = pattern; turnAt = nowMs }

    /** A sentence could not be played: the turn it was for is vibrated ([Problems] has the engine's error). */
    fun failed(nowMs: Long) {
        turn?.takeIf { nowMs - turnAt <= TURN_MS }?.let(vibrate)
        turn = null
    }

    companion object {
        private const val TURN_MS = 6_000L

        /** What is felt when [phrase] is due and the voice still loads; null = a turn, its junction cue vibrates by itself. */
        fun meanwhile(phrase: Phrase): LongArray? = when (phrase) {
            is Phrase.Junction -> null
            is Phrase.OffRoute -> RecordingService.OFF_ROUTE_VIBRATION
            else -> longArrayOf(0, 120) // shorter than a turn's pulse (JunctionCues.pattern)
        }
    }
}
