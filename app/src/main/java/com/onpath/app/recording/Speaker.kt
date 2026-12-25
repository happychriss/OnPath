package com.onpath.app.recording

import android.content.Context
import android.media.AudioManager
import android.speech.tts.TextToSpeech
import com.onpath.app.data.Prefs
import com.onpath.app.debug.Problems
import com.onpath.app.navigation.VoiceGuide
import com.onpath.app.setup.VoiceSetup
import com.onpath.app.setup.VoiceStatus
import com.onpath.strings.Txt
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executor

/**
 * The one place OnPath speaks (voice guidance, `docs/design/voice-guidance.md`): the phone's own text-to-speech –
 * Google's or the maker's engine, no Play Services in our code. The language is the app's text language ([Txt.language]),
 * so voice and texts always match – a new app language needs nothing here.
 *
 * Which engine and voice: [VoiceSetup] decides (pure, unit-tested) from what the engines say – the phone's default engine
 * first, Google's directly when the default has no offline voice (seen on a Samsung S10), an offline voice
 * before one that needs the internet. What it found is in [result] / [detail] (voice step, diagnostics).
 * Navigation-guidance audio that lets music duck; quiet during a phone call. Never throws; problems go to [Problems].
 *
 * The state lives on the main thread; what asks the engine while it loads (its voices, setting one, closing it) runs on a
 * thread of its own per engine ([offMain]): measured 0.1–0.5 s on a Pixel 7, 1 s on the S10, at a tour's first sentence
 * and at every new start of a silent engine.
 */
class Speaker(private val phone: SpeechPhone) {
    constructor(context: Context) : this(AndroidSpeech(context))

    enum class State { STARTING, READY, NO_VOICE, NO_LANGUAGE, NO_ENGINE }

    @Volatile var state = State.STARTING
        private set
    /** READY with a voice that needs the internet (no offline voice on the phone). */
    @Volatile var online = false
        private set
    /** Called (on the main thread) when the engines were checked: ready, or why not. */
    @Volatile var onState: ((State) -> Unit)? = null

    /** The voice in use (Diagnostics): engine, name, offline. */
    @Volatile var voiceInfo: String = "–"
        private set
    /** What the last check of the engines found; null = not checked yet. */
    @Volatile var result: VoiceSetup.Result? = null
        private set
    /** The check as one line (engines, versions, voices) – the problem log and the diagnostics export. */
    @Volatile var detail: String = "voice not checked yet"
        private set

    /** The voice can speak (or is still starting): else the tour gives its directions by vibration. */
    val canSpeak: Boolean get() = state == State.STARTING || state == State.READY

    /**
     * How long the engine takes from the call to the first sound (ms, a running mean of what it measured; owner's ride:
     * 0.1–0.9 s, 1.5 s at the first sentence) – the voice says a turn that much earlier.
     */
    @Volatile var startMs: Long = VoiceGuide.SPEECH_START_MS
        private set
    private val asked = ConcurrentHashMap<String, Long>()
    /**
     * The turns are vibrated ([VoiceReady]): a sentence could not be played – for the rest of the tour –, or the engine
     * missed its start – only until it is ready after all ([startMissed]).
     */
    @Volatile var failed = false
        private set
    /** [failed] only because of a missed start: [ready] takes it back. Main thread. */
    private var startMissed = false
    /** Called (on the main thread) when a sentence could not be played. */
    @Volatile var onFailed: (() -> Unit)? = null
    private fun sentenceFailed() { failed = true; phone.post { onFailed?.invoke() } }

    private var tts: SpeechEngine? = null
    private var pending: String? = null
    /** Counts the sentences that waited for the engine: a watch of [watchPending] belongs to one of them. */
    private var pendingNo = 0
    /** Directions and the engine's start that get no answer (a hung or frozen engine): counted as not spoken. Main thread. */
    private val watch = SentenceWatch(SentenceWatch.SILENT_AFTER_MS)
    /** Engines bound anew after a silence on this speaker (at most [MAX_REBINDS]: a dead engine is not woken forever). */
    private var rebinds = 0
    /** Bumped by [start] / [stop]: an engine's late answer for an older check is dropped. */
    @Volatile private var generation = 0
    /** The thread that asks the engine in [tts]; a hung one keeps only its own thread. */
    private var engineThread: Executor? = null
    private val probes = mutableListOf<VoiceSetup.Probe>()
    /** The phone's engines, read once with the first one's answer. */
    private var engines = EngineList()
    private val installed get() = engines.installed
    private val default get() = engines.default
    /** Bound only to speak with the voice [VoiceSetup.decide] chose (an online voice in another engine). */
    private var want: VoiceSetup.Result? = null

    /** The setup test's listener and the sentence it waits for (never a silent test). */
    @Volatile private var test: ((VoiceSetup.VoiceTest) -> Unit)? = null
    @Volatile private var testId: String? = null

    /** Starts the engine (call before the first sentence is due – [ReadyVoice]: it then comes without delay); after a failed check it checks again. */
    fun start() {
        if (tts != null) return
        generation++
        probes.clear(); want = null
        state = State.STARTING; online = false
        bind(null)
    }

    /**
     * The engine is watched until it is ready: no answer to [what] within [withinMs] → [silent]. Judged only after what
     * already waits for the main thread: an answer given in time may stand there behind a busy app (its first picture).
     */
    private fun watchEngine(what: String, withinMs: Long) {
        val gen = generation
        watch.engineAsked(phone.nowMs(), withinMs)
        phone.postDelayed(withinMs) {
            phone.post {
                if (gen == generation && state == State.STARTING && watch.engineSilent(phone.nowMs())) {
                    if (!failed) startMissed = true
                    silent("the speech engine did not answer $what", withinMs)
                }
            }
        }
    }

    /**
     * [work] on the engine's own thread, [then] with its result on the main thread – dropped when the speaker was stopped
     * or started again meanwhile.
     */
    private fun <T> offMain(work: () -> T, then: (T) -> Unit) {
        val gen = generation
        (engineThread ?: return).execute {
            val r = runCatching(work)
            phone.post {
                if (gen != generation) return@post
                r.mapCatching(then).onFailure {
                    Problems.warn("voice", "Voice could not be set up; directions by vibration and screen only", it)
                    failed(State.NO_VOICE)
                }
            }
        }
    }

    /**
     * The engine stayed silent ([why]): the turn is given by vibration as when a sentence fails ([sentenceFailed]), and the
     * engine is bound anew (stop + start) – a frozen or hung engine is not waited for.
     */
    private fun silent(why: String, afterMs: Long = SentenceWatch.SILENT_AFTER_MS) {
        val pkg = result?.engine?.pkg ?: "?"
        val again = rebinds < MAX_REBINDS
        Problems.warn("voice", "Voice silent: $why ($pkg, $afterMs ms): turns are vibrated" +
            if (again) "; the speech engine is started again" else "; not started again (${MAX_REBINDS}× already)")
        sentenceFailed()
        if (!again) return
        rebinds++
        val t = test; val p = pending
        stop()
        test = t; pending = p
        start()
    }

    private fun bind(engine: String?) {
        val gen = generation
        watchEngine("its start", SentenceWatch.SILENT_AFTER_MS)
        engineThread = phone.engineThread()
        try {
            // the answer can come inside the constructor (no engine): handled on the main thread once `tts` is set
            tts = phone.connect(engine) { status -> phone.post { if (gen == generation) inited(engine, status) } }
        } catch (e: Exception) {
            Problems.warn("voice", "Text-to-speech (${engine ?: "the phone's engine"}) could not be started", e)
            tts = null
            phone.post { if (gen == generation) inited(engine, TextToSpeech.ERROR) }
        }
    }

    /** The engine answered its start: what it says is read on its own thread ([read]), then the voice is chosen. */
    private fun inited(engine: String?, status: Int) {
        watchEngine("for its voices", SentenceWatch.VOICES_HUNG_MS)
        val t = tts; val known = engines
        offMain({ read(t, engine, status, known) }) { a ->
            engines = a.engines
            want?.let { w -> return@offMain speakWith(t, a, w) }
            probes += a.probe
            if (t != null && VoiceSetup.usable(a.probe, language())) {
                checked(VoiceSetup.decide(language(), default, installed, probes))
                ready(t, best(a.voices, offline = true), online = false)
            } else next(a)
        }
    }

    /** What an engine said after its start. */
    private class Answer(val engines: EngineList, val probe: VoiceSetup.Probe, val voices: List<EngineVoice>)

    /** Asks the engine (its own thread; touches no state). */
    private fun read(t: SpeechEngine?, engine: String?, status: Int, known: EngineList): Answer {
        val list = if (known.installed.isEmpty() && t != null) readEngines(t) else known
        val pkg = engine ?: list.default?.pkg ?: "default engine"
        val eng = list.installed.firstOrNull { it.pkg == pkg } ?: engine(pkg)
        if (status != TextToSpeech.SUCCESS || t == null)
            return Answer(list, VoiceSetup.Probe(eng, started = false, version = phone.version(pkg), code = status), emptyList())
        val voices = voices(t)
        val lang = try { VoiceSetup.lang(t.languageCode(locale())) } catch (e: Exception) {
            Problems.warn("voice", "Text-to-speech $pkg did not say whether it speaks ${locale().toLanguageTag()}", e); VoiceSetup.Lang.UNKNOWN
        }
        return Answer(list, VoiceSetup.Probe(eng, true, lang, voices.map(::info), phone.version(pkg)), voices)
    }

    /** No offline voice in this engine: Google's next, or the decision. */
    private fun next(a: Answer) {
        VoiceSetup.nextEngine(language(), installed, probes)?.let { g ->
            Problems.trace("voice", "No offline voice in ${probes.lastOrNull()?.engine?.pkg}: trying $g")
            shutDown(); bind(g); return
        }
        val r = VoiceSetup.decide(language(), default, installed, probes)
        checked(r)
        when (r.kind) {
            VoiceSetup.Kind.ONLINE -> {
                if (a.probe.started && r.engine?.pkg == a.probe.engine.pkg && tts != null) speakWith(tts, a, r)
                else { want = r; shutDown(); bind(r.engine?.pkg) }
            }
            VoiceSetup.Kind.READY -> { want = r; shutDown(); bind(r.engine?.pkg) } // the usable engine was an earlier one
            VoiceSetup.Kind.MISSING -> failed(State.NO_VOICE)
            VoiceSetup.Kind.NO_LANGUAGE -> failed(State.NO_LANGUAGE)
            VoiceSetup.Kind.NO_ENGINE -> failed(State.NO_ENGINE)
        }
    }

    /** Bound to the engine [r] chose: speak with its best voice (offline first, else the online one). */
    private fun speakWith(t: SpeechEngine?, a: Answer, r: VoiceSetup.Result) {
        want = null
        if (!a.probe.started || t == null) {
            Problems.warn("voice", "Text-to-speech ${r.engine?.pkg} did not start again (status ${a.probe.code})")
            return failed(State.NO_VOICE)
        }
        val offline = best(a.voices, offline = true)
        ready(t, offline ?: best(a.voices, offline = false), online = offline == null && r.kind == VoiceSetup.Kind.ONLINE)
    }

    private fun checked(r: VoiceSetup.Result) {
        result = r
        detail = VoiceSetup.describe(language(), r, probes, installed)
        if (r.kind == VoiceSetup.Kind.READY) Problems.info("voice", detail) else Problems.warn("voice", detail)
    }

    /** [voice] is set on the engine's thread; then the speaker is READY and says what waited. */
    private fun ready(t: SpeechEngine, voice: EngineVoice?, online: Boolean) {
        val engine = result?.engine?.pkg ?: "?"
        val events = events(generation)
        // no voice = an engine that lists none but says it speaks the language
        offMain({ t.use(voice, locale(), SPEECH_RATE, events) }) {
            watch.engineAnswered()
            voiceInfo = if (voice != null)
                "$engine: ${voice.name} (${voice.locale.toLanguageTag()}, ${if (online) "needs the internet" else "offline"}, quality ${voice.quality})"
            else "$engine: language ${locale().toLanguageTag()} (no voice list)"
            this.online = online
            state = State.READY
            if (startMissed) { startMissed = false; failed = false }
            Problems.info("voice", "Voice ready: $voiceInfo")
            onState?.invoke(state)
            pending?.let { pending = null; say(it, SentenceWatch.WAIT_MS, test) }
        }
    }

    /** What the engine says about a sentence; an engine stopped since ([gen]) reports no failure any more. */
    private fun events(gen: Int) = object : SentenceEvents {
        override fun started(id: String?) = this@Speaker.started(id)
        override fun done(id: String?) { id?.let { asked.remove(it) }; phone.post { watch.answered(id) }; phone.releaseFocus() }
        // cut by the next sentence – the next one takes the focus over
        override fun cut(id: String?) { id?.let { asked.remove(it) }; phone.post { watch.answered(id) } }
        override fun error(id: String?, code: Int?) { if (gen == generation) sentenceError(id, code) }
    }

    private fun failed(s: State) {
        watch.engineAnswered()
        state = s; online = false
        voiceInfo = "no voice for ${locale().toLanguageTag()} (${result?.kind ?: s})"
        pending = null
        shutDown() // the next start() checks again (a voice loaded meanwhile is found)
        onState?.invoke(s)
        test?.let { t -> test = null; t(VoiceSetup.VoiceTest(VoiceSetup.Outcome.NO_VOICE)) }
    }

    /** Sentence [id] could not be played. */
    private fun sentenceError(id: String?, code: Int?) {
        id?.let { asked.remove(it) }
        phone.post { watch.answered(id) }
        phone.releaseFocus()
        val net = code == TextToSpeech.ERROR_NETWORK || code == TextToSpeech.ERROR_NETWORK_TIMEOUT
        Problems.warn("voice", "A spoken sentence could not be played (${result?.engine?.pkg ?: "?"}, error ${code ?: "?"}" +
            if (net && online) "; the voice needs the internet: directions by vibration from now on)" else ")")
        if (net && online) state = State.NO_VOICE // the tour vibrates instead (canSpeak)
        sentenceFailed()
        if (id != null && id == testId) {
            testId = null
            test?.invoke(VoiceSetup.VoiceTest(VoiceSetup.Outcome.FAILED, code))
        }
    }

    /**
     * Says [text], replacing anything still being said. Quiet during a call; before the engine is ready it waits, at most
     * [waitMs]; a newer sentence takes its place, as it would cut it when spoken.
     */
    fun say(text: String, waitMs: Long = SentenceWatch.WAIT_MS) = say(text, waitMs, null)

    /**
     * The phone setup's test: says [text] and always answers [onResult] (on any thread) – checking, spoken, muted, or why
     * not. After a failed check it checks the engines again (a voice loaded meanwhile is found).
     */
    fun sayTest(text: String, onResult: (VoiceSetup.VoiceTest) -> Unit) {
        when (VoiceSetup.tap(canSpeakNow = state == State.READY, checking = state == State.STARTING && tts != null)) {
            VoiceSetup.Tap.SPEAK -> { test = onResult; say(text, SentenceWatch.WAIT_MS, onResult) }
            VoiceSetup.Tap.WAIT -> { test = onResult; pending = text; onResult(VoiceSetup.VoiceTest(VoiceSetup.Outcome.CHECKING)) }
            VoiceSetup.Tap.CHECK_AGAIN -> {
                stop()
                test = onResult; pending = text
                onResult(VoiceSetup.VoiceTest(VoiceSetup.Outcome.CHECKING))
                start()
            }
        }
    }

    private fun say(text: String, waitMs: Long, onTest: ((VoiceSetup.VoiceTest) -> Unit)?) {
        when (state) {
            State.STARTING -> {
                pending = text
                onTest?.invoke(VoiceSetup.VoiceTest(VoiceSetup.Outcome.CHECKING))
                if (onTest == null) watchPending(waitMs)
                return
            }
            State.NO_VOICE, State.NO_LANGUAGE, State.NO_ENGINE -> { onTest?.invoke(VoiceSetup.VoiceTest(VoiceSetup.Outcome.NO_VOICE)); return }
            State.READY -> Unit
        }
        try {
            if (phone.inCall()) {
                Problems.trace("voice", "Not said (phone call): $text")
                onTest?.invoke(VoiceSetup.outcome(canSpeak = true, inCall = true, speakCode = null))
                return
            }
            phone.takeFocus()
            val id = "onpath-${System.nanoTime()}"
            if (onTest != null) testId = id
            // at once: a turn that is due cuts what is still being said (owner: never swallowed)
            asked[id] = phone.nowMs()
            val r = tts?.speak(text, id) ?: TextToSpeech.ERROR
            if (r != TextToSpeech.SUCCESS) {
                asked.remove(id)
                Problems.warn("voice", "Text-to-speech refused a sentence (${result?.engine?.pkg ?: "?"}, code $r)")
                phone.releaseFocus(); sentenceFailed()
            } else {
                Problems.trace("voice", "Said: $text")
                if (onTest == null) watchSentence(id) // the setup's test sentence has its own watch below
            }
            if (onTest != null) {
                onTest(VoiceSetup.outcome(canSpeak = true, inCall = false, speakCode = r))
                if (r == TextToSpeech.SUCCESS) phone.postDelayed(VoiceSetup.SILENT_AFTER_MS) {
                    if (testId == id) {
                        testId = null
                        Problems.warn("voice", "The test sentence never started playing (${result?.engine?.pkg ?: "?"}, ${VoiceSetup.SILENT_AFTER_MS} ms)")
                        test?.invoke(VoiceSetup.VoiceTest(VoiceSetup.Outcome.SILENT))
                    }
                }
            }
        } catch (e: Exception) {
            Problems.warn("voice", "A spoken sentence failed", e)
            sentenceFailed()
            onTest?.invoke(VoiceSetup.VoiceTest(VoiceSetup.Outcome.FAILED))
        }
    }

    /** The engine started sentence [id]: its start-up goes into [startMs] (and the trace, for the next field ride). */
    private fun started(id: String?) {
        phone.post { watch.answered(id) }
        if (id != null && id == testId) {
            testId = null
            test?.invoke(VoiceSetup.VoiceTest(if (phone.muted()) VoiceSetup.Outcome.MUTED else VoiceSetup.Outcome.SPOKEN))
        }
        val at = id?.let { asked.remove(it) } ?: return
        val ms = (phone.nowMs() - at).coerceIn(0, START_CAP_MS)
        startMs = (startMs * 2 + ms) / 3
        Problems.trace("voice", "Speech started after $ms ms (planned with $startMs ms)")
    }

    /** Direction [id] is watched: no answer from the engine within [SentenceWatch.SILENT_AFTER_MS] → [silent]. */
    private fun watchSentence(id: String) {
        val gen = generation
        watch.asked(id, phone.nowMs())
        phone.postDelayed(SentenceWatch.SILENT_AFTER_MS) {
            if (gen == generation && watch.overdue(phone.nowMs()).isNotEmpty())
                silent("a direction never started playing")
        }
    }

    /**
     * [pending] waits for an engine that is still starting or reading its voices, and is said when it is ready – at most
     * [waitMs], then it lapses: the voice stays, the next sentences are spoken. Vibrating meanwhile is the tour's job.
     */
    private fun watchPending(waitMs: Long) {
        val no = ++pendingNo
        phone.postDelayed(waitMs) {
            if (no != pendingNo || pending == null || test != null || state != State.STARTING) return@postDelayed
            pending = null
            Problems.warn("voice", "A sentence waited $waitMs ms for the speech engine and was not said; the voice stays")
        }
    }

    fun stop() {
        generation++
        test = null; testId = null; pending = null; want = null
        watch.clear()
        shutDown()
        state = State.STARTING; phone.releaseFocus()
    }

    /** Closes the engine on its own thread: Android lets `stop()` wait while the voices are still being read. */
    private fun shutDown() {
        val t = tts ?: return
        tts = null
        engineThread?.execute {
            try { t.close() } catch (e: Exception) { Problems.warn("voice", "Text-to-speech did not shut down cleanly", e) }
        }
    }

    private fun readEngines(t: SpeechEngine): EngineList = try { t.engines() } catch (e: Exception) {
        Problems.warn("voice", "The phone's speech engines could not be listed", e); EngineList()
    }

    private fun voices(t: SpeechEngine): List<EngineVoice> = try { t.voices() } catch (e: Exception) {
        Problems.warn("voice", "Voices of the speech engine could not be read", e); emptyList()
    }

    private fun info(v: EngineVoice) = VoiceSetup.VoiceInfo(v.name, v.locale.language, v.offline, v.installed)

    /** The best installed voice for the app language, [offline] or needing the internet; null = none. */
    private fun best(voices: List<EngineVoice>, offline: Boolean, speaks: (String) -> Boolean = VoiceSetup.speaks(language())): EngineVoice? = voices
        .filter { speaks(it.locale.language) && it.offline == offline && it.installed }
        .sortedWith(compareByDescending<EngineVoice> { it.locale.country == Locale.getDefault().country }
            .thenByDescending { it.quality }.thenBy { it.latency })
        .firstOrNull()

    companion object {
        /** The media volume is 0: nothing spoken would be heard. */
        fun muted(context: Context): Boolean = try {
            (context.getSystemService(Context.AUDIO_SERVICE) as AudioManager).getStreamVolume(AudioManager.STREAM_MUSIC) == 0
        } catch (e: Exception) { Problems.warn("voice", "Media volume not read", e); false }

        /** Google's speech services ("Speech Services by Google"): tried directly when the phone's engine has no voice. */
        const val GOOGLE_TTS = "com.google.android.tts"
        const val GOOGLE_STORE = "market://details?id=$GOOGLE_TTS"
        const val GOOGLE_WEB = "https://play.google.com/store/apps/details?id=$GOOGLE_TTS"

        fun engine(pkg: String, label: String = "") = VoiceSetup.Engine(pkg, label, google = pkg == GOOGLE_TTS)

        /** A little slower than the engine's default: older users (owner). */
        const val SPEECH_RATE = 0.9f
        /** Engines bound anew after a silence, per speaker (a tour): then the turns stay vibrated. */
        const val MAX_REBINDS = 2
        /** A start-up measured longer than this (a call, the engine woken) counts as this. */
        const val START_CAP_MS = 2_500L

        /** What the phone check stores for [s] ([online]: READY with a voice that needs the internet). */
        fun status(s: State, online: Boolean = false): VoiceStatus = when (s) {
            State.READY -> if (online) VoiceStatus.ONLINE else VoiceStatus.READY
            State.NO_VOICE -> VoiceStatus.MISSING
            State.NO_LANGUAGE -> VoiceStatus.NO_LANGUAGE
            State.NO_ENGINE -> VoiceStatus.NO_ENGINE
            State.STARTING -> VoiceStatus.UNKNOWN
        }

        /** The app's text language as a locale (voice = texts). */
        fun locale(): Locale = Locale.forLanguageTag(Txt.language())

        fun language(): String = locale().language

        /** Stores what [s] found for the phone check (status, the engine to name, the line for diagnostics). */
        fun remember(prefs: Prefs, s: Speaker) {
            prefs.voiceStatus = status(s.state, s.online)
            prefs.voiceFix = s.result?.let(VoiceSetup::fix)
            prefs.voiceDetail = "${s.detail}; in use: ${s.voiceInfo}"
        }
    }
}
