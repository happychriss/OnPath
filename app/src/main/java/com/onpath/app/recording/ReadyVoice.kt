package com.onpath.app.recording

import android.content.Context
import android.os.Handler
import android.os.Looper
import com.onpath.app.data.Prefs
import java.util.Locale

/**
 * The next tour's [Speaker], started at the tap on "Los geht's": a speech engine can take seconds to answer, and the first
 * sentence is due the moment the tour starts. The recording service takes it over ([take]); a voice no tour took is closed
 * after [KEEP_MS] (the start was put off), so the phone's engine is not kept awake. Main thread.
 */
class ReadyVoice(private val postDelayed: (Long, () -> Unit) -> Unit, private val create: () -> Speaker) {
    private var waiting: Speaker? = null
    private var language: Locale? = null
    /** Counts the taps: only the last one's [KEEP_MS] closes the voice. */
    private var asked = 0

    fun prepare() {
        val no = ++asked
        postDelayed(KEEP_MS) { if (no == asked) drop() }
        if (waiting != null && language == Speaker.locale()) return
        drop()
        language = Speaker.locale()
        waiting = create().also { it.start() }
    }

    /**
     * The tour's speaker, the caller's from now on: the prepared one, ready or still loading. A new one when none was
     * prepared, or when the engines have to be asked again (no offline voice found, a silent engine, another language).
     */
    fun take(): Speaker {
        val s = waiting
        if (s != null && language == Speaker.locale() && s.canSpeak && !s.online && !s.failed) return s.also { waiting = null }
        drop()
        return create()
    }

    private fun drop() { waiting?.stop(); waiting = null }

    companion object {
        /** The box before the start (maps still loading) or a setup step may take a while; a later tap starts it again. */
        const val KEEP_MS = 3 * 60_000L

        private var app: ReadyVoice? = null
        fun get(context: Context): ReadyVoice = app ?: context.applicationContext.let { c ->
            val main = Handler(Looper.getMainLooper())
            ReadyVoice({ ms, f -> main.postDelayed(f, ms) }) { Speaker(c) }
        }.also { app = it }

        /** The tap on "Los geht's": the voice loads if a tour would speak (the media volume may still change). */
        fun tourComes(context: Context) {
            val prefs = Prefs(context)
            if (VoiceReady.why(prefs.settings.junctionGuide, prefs.voiceHeard, prefs.voiceStatus, canSpeak = null,
                    failed = false, muted = false) == null) get(context).prepare()
        }
    }
}
