package com.onpath.app.recording

import com.onpath.app.data.JunctionGuide
import com.onpath.app.setup.Felt
import com.onpath.app.setup.VoiceStatus

/**
 * Whether the spoken directions speak now (Chriss 2026-11-29: the voice speaks as soon as it is ready, nothing to set; any
 * trouble with it, or the media volume at 0 → the turns are vibrated). Pure; the recording service asks it at every cue.
 */
object VoiceReady {
    /** Why the voice does not speak; every one but [SETTING] = the turns are vibrated (with the vibration settings). */
    enum class No { SETTING, NOT_HEARD, NO_VOICE, FAILED, MUTED }

    /**
     * null = it speaks. [status] = what the last check of the phone's engines found (stored), [canSpeak] = the running
     * speech output (null = not started on this tour), [failed] = a sentence could not be played on this tour, [muted] =
     * the media volume is 0.
     */
    fun why(guide: JunctionGuide, heard: Felt, status: VoiceStatus, canSpeak: Boolean?, failed: Boolean, muted: Boolean): No? = when {
        guide != JunctionGuide.VOICE -> No.SETTING
        heard == Felt.NO -> No.NOT_HEARD
        failed -> No.FAILED
        canSpeak == false || canSpeak == null && status in MISSING -> No.NO_VOICE
        muted -> No.MUTED
        else -> null
    }

    private val MISSING = setOf(VoiceStatus.MISSING, VoiceStatus.NO_LANGUAGE, VoiceStatus.NO_ENGINE)
}
