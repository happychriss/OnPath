package com.onpath.app.recording

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import com.onpath.app.debug.Problems
import com.onpath.app.setup.VoiceSetup
import java.util.Locale
import java.util.concurrent.Executor
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit

/** One voice of a [SpeechEngine]. */
class EngineVoice(
    val name: String, val locale: Locale, val offline: Boolean, val installed: Boolean, val quality: Int, val latency: Int,
)

/** The phone's speech engines and its default one. */
class EngineList(val installed: List<VoiceSetup.Engine> = emptyList(), val default: VoiceSetup.Engine? = null)

/** What an engine says about a sentence (any thread). */
interface SentenceEvents {
    fun started(id: String?)
    fun done(id: String?)
    /** Cut by the next sentence. */
    fun cut(id: String?)
    fun error(id: String?, code: Int?)
}

/**
 * A bound text-to-speech engine as [Speaker] uses it. Everything but [speak] may take long (Android's calls wait for the
 * engine's process, and for each other): never on the main thread.
 */
interface SpeechEngine {
    fun engines(): EngineList
    fun voices(): List<EngineVoice>
    /** `TextToSpeech.isLanguageAvailable`. */
    fun languageCode(locale: Locale): Int
    /** Speaks with [voice] (null = the engine's own for [locale]) at [rate] from now on. */
    fun use(voice: EngineVoice?, locale: Locale, rate: Float, events: SentenceEvents)
    /** Says [text] at once, cutting what is being said; `TextToSpeech`'s code. */
    fun speak(text: String, id: String): Int
    fun close()
}

/** What [Speaker] needs of the phone: its main thread, its clock, its engines and its sound. [AndroidSpeech], or a test's. */
interface SpeechPhone {
    fun post(f: () -> Unit)
    fun postDelayed(ms: Long, f: () -> Unit)
    fun nowMs(): Long
    /** Binds [engine] (null = the phone's default); [onInit] gets `TextToSpeech`'s status, on any thread, even before this returns. */
    fun connect(engine: String?, onInit: (Int) -> Unit): SpeechEngine
    /** A thread for one engine. */
    fun engineThread(): Executor
    fun version(pkg: String): String?
    fun inCall(): Boolean
    fun muted(): Boolean
    /** Music ducks for a direction / comes back. */
    fun takeFocus()
    fun releaseFocus()
}

class AndroidSpeech(private val context: Context) : SpeechPhone {
    private val main = Handler(Looper.getMainLooper())
    private val audio get() = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val attrs = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE)
        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
        .build()
    private var focus: AudioFocusRequest? = null

    override fun post(f: () -> Unit) { main.post(f) }
    override fun postDelayed(ms: Long, f: () -> Unit) { main.postDelayed(f, ms) }
    override fun nowMs() = SystemClock.elapsedRealtime()

    override fun connect(engine: String?, onInit: (Int) -> Unit): SpeechEngine =
        Engine(TextToSpeech(context.applicationContext, { onInit(it) }, engine))

    /** One thread that ends by itself when nothing is left to ask. */
    override fun engineThread(): Executor =
        ThreadPoolExecutor(1, 1, 5, TimeUnit.SECONDS, LinkedBlockingQueue()) { r -> Thread(r, "speech-engine").apply { isDaemon = true } }
            .apply { allowCoreThreadTimeOut(true) }

    override fun version(pkg: String): String? = try {
        context.packageManager.getPackageInfo(pkg, 0).versionName
    } catch (e: Exception) { null } // expected: an engine package the app cannot see – the line then shows "v?"

    override fun inCall(): Boolean = audio.mode == AudioManager.MODE_IN_CALL || audio.mode == AudioManager.MODE_IN_COMMUNICATION
    override fun muted(): Boolean = Speaker.muted(context)

    override fun takeFocus() {
        try {
            if (Build.VERSION.SDK_INT >= 26) {
                val f = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK).setAudioAttributes(attrs).build()
                focus = f
                audio.requestAudioFocus(f)
            }
        } catch (e: Exception) { Problems.warn("voice", "Music could not be made quieter for a direction", e) }
    }

    override fun releaseFocus() {
        try { focus?.let { audio.abandonAudioFocusRequest(it) } } catch (e: Exception) {
            Problems.warn("voice", "Audio focus not given back after a direction", e)
        }
        focus = null
    }

    private inner class Engine(private val t: TextToSpeech) : SpeechEngine {
        override fun engines(): EngineList {
            val all = t.engines.orEmpty().map { Speaker.engine(it.name, it.label.orEmpty()) }
            return EngineList(all, t.defaultEngine?.let { d -> all.firstOrNull { it.pkg == d } ?: Speaker.engine(d) })
        }

        /** The engine's own objects, for [use]. */
        private var voices = emptyMap<EngineVoice, android.speech.tts.Voice>()

        override fun voices(): List<EngineVoice> {
            voices = t.voices.orEmpty().associateBy {
                EngineVoice(it.name, it.locale, !it.isNetworkConnectionRequired,
                    TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED !in it.features.orEmpty(), it.quality, it.latency)
            }
            return voices.keys.toList()
        }

        override fun languageCode(locale: Locale) = t.isLanguageAvailable(locale)

        override fun use(voice: EngineVoice?, locale: Locale, rate: Float, events: SentenceEvents) {
            t.setAudioAttributes(attrs)
            t.setSpeechRate(rate)
            if (voice != null) t.voice = voices.getValue(voice) else t.language = locale
            t.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(id: String?) = events.started(id)
                override fun onDone(id: String?) = events.done(id)
                override fun onStop(id: String?, interrupted: Boolean) = events.cut(id)
                override fun onError(id: String?, errorCode: Int) = events.error(id, errorCode)
                @Deprecated("Deprecated in Java") override fun onError(id: String?) = events.error(id, null)
            })
        }

        override fun speak(text: String, id: String) = t.speak(text, TextToSpeech.QUEUE_FLUSH, Bundle(), id)
        override fun close() { t.stop(); t.shutdown() }
    }
}
