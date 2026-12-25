package com.onpath.app.recording

import com.onpath.app.navigation.Phrase
import com.onpath.app.navigation.Turn
import com.onpath.app.setup.VoiceSetup
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Collections
import java.util.Locale
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executor
import java.util.concurrent.Executors
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

/**
 * The voice loads without holding the main thread (measured 2026-12-14: 0.1–0.5 s on a Pixel 7 with 474 voices, up to
 * 10.7 s there beside a busy processor, 1 s on the S10 – at the first sentence of a tour and at each restart of the engine).
 * Plain JVM: the test thread is the main thread, [Phone] its queue and clock; the engines run on real threads. An engine
 * locks like Android's `TextToSpeech`: while its voices are read, closing it waits too.
 */
class SpeakerOffMainTest {
    private val mainThread = Thread.currentThread()
    private val phone = Phone()
    private val speaker = Speaker(phone)

    private inner class Phone : SpeechPhone {
        private val queue = LinkedBlockingQueue<() -> Unit>()
        private val later = mutableListOf<Pair<Long, () -> Unit>>()
        @Volatile private var now = 1_000L
        val engines = mutableListOf<Engine>()
        val gates = ArrayDeque<CountDownLatch>()
        private val threads = mutableListOf<java.util.concurrent.ExecutorService>()

        override fun post(f: () -> Unit) { queue.put(f) }
        override fun postDelayed(ms: Long, f: () -> Unit) { later += (now + ms) to f }
        override fun nowMs() = now
        override fun connect(engine: String?, onInit: (Int) -> Unit) =
            Engine(gates.removeFirstOrNull() ?: CountDownLatch(0), "voice-${engines.size + 1}", onInit).also { engines += it }
        override fun engineThread(): Executor =
            Executors.newSingleThreadExecutor { Thread(it, "test-engine").apply { isDaemon = true } }.also { threads += it }
        override fun version(pkg: String) = "1"
        override fun inCall() = false
        override fun muted() = false
        override fun takeFocus() {}
        override fun releaseFocus() {}

        /** What is posted runs, on the main thread. */
        fun idle() { while (true) (queue.poll() ?: return)() }
        /** The main thread runs on until [done]; posted work wakes it. */
        fun until(what: String, done: () -> Boolean) {
            while (!done()) (queue.poll(WAIT_S, TimeUnit.SECONDS) ?: throw AssertionError("never: $what (state ${speaker.state})"))()
        }
        /** Everything asked of the engines is answered and the answers are dealt with, until nobody has anything left. */
        fun settle() {
            do { idle(); threads.toList().forEach { it.submit {}.get(WAIT_S, TimeUnit.SECONDS) } } while (queue.isNotEmpty())
        }
        fun advance(ms: Long) {
            now += ms
            later.filter { it.first <= now }.also { later -= it.toSet() }.forEach { it.second() }
            idle()
        }
        fun end() { threads.forEach { it.shutdownNow() } }
    }

    /** [gate] closed = the reading of the voices hangs. */
    private inner class Engine(val gate: CountDownLatch, val voiceName: String, val onInit: (Int) -> Unit) : SpeechEngine {
        private val lock = Any()
        val reading = CountDownLatch(1)
        val closed = CountDownLatch(1)
        val said = mutableListOf<String>()
        val onMain: MutableSet<String> = Collections.synchronizedSet(mutableSetOf())
        @Volatile var used: String? = null
        @Volatile var events: SentenceEvents? = null

        private fun <T> call(what: String, f: () -> T): T {
            if (Thread.currentThread() === mainThread) { onMain += what; throw AssertionError("$what asked on the main thread") }
            return synchronized(lock, f)
        }
        override fun engines() = call("engines") { EngineList(listOf(GOOGLE), GOOGLE) }
        override fun voices() = call("voices") {
            reading.countDown()
            gate.await()
            listOf(voice("en", Locale.ENGLISH, 400), voice("de", Locale.GERMAN, 400), voice(voiceName, Speaker.locale(), 500))
        }
        override fun languageCode(locale: Locale) = call("language") { 0 }
        override fun use(voice: EngineVoice?, locale: Locale, rate: Float, events: SentenceEvents) =
            call("use") { used = voice?.name; this.events = events }
        override fun speak(text: String, id: String): Int { said += text; return 0 }
        override fun close() = call("close") { closed.countDown() }

        /** The engine answered its start: the main thread goes on at once, its voices are being read. */
        fun answers() { onInit(0); phone.idle(); assertTrue("the voices are asked for", reading.await(WAIT_S, TimeUnit.SECONDS)) }
    }

    private fun voice(name: String, locale: Locale, quality: Int) = EngineVoice(name, locale, offline = true, installed = true, quality, latency = 200)
    /** The next engine's reading hangs until the gate opens. */
    private fun hangs() = CountDownLatch(1).also { phone.gates += it }
    private fun ready() = phone.until("ready") { speaker.state == Speaker.State.READY }

    @After fun end() { speaker.stop(); phone.end(); assertEquals("no engine call on the main thread", emptySet<String>(), phone.engines.flatMap { it.onMain }.toSet()) }

    @Test fun aSentenceDuringTheLoadingIsSaidOnce() {
        val gate = hangs()
        speaker.start()
        speaker.say("before the answer")
        phone.engines[0].answers()
        speaker.say("turn left")
        assertEquals("the main thread goes on while the voices are read", Speaker.State.STARTING, speaker.state)
        assertEquals(emptyList<String>(), phone.engines[0].said)
        gate.countDown()
        ready()
        phone.settle()
        assertEquals("the best voice of the app's language", "voice-1", phone.engines[0].used)
        assertEquals("the latest one, once", listOf("turn left"), phone.engines[0].said)
    }

    @Test fun stopWhileTheVoicesAreReadDoesNotWait() {
        val gate = hangs()
        val states = mutableListOf<Speaker.State>()
        speaker.onState = { states += it }
        speaker.start()
        speaker.say("turn left")
        phone.engines[0].answers()
        speaker.stop() // the gate is still closed: waiting here would never end
        gate.countDown()
        phone.settle()
        assertEquals("the engine is closed all the same", 0, phone.engines[0].closed.count)
        assertEquals("the late answer is dropped", emptyList<Speaker.State>(), states)
        assertEquals(emptyList<String>(), phone.engines[0].said)
    }

    @Test fun anOlderStartsAnswerIsDroppedAfterANewStart() {
        val gate = hangs()
        speaker.start()
        phone.engines[0].answers()
        speaker.stop(); speaker.start()
        speaker.say("turn right")
        phone.engines[1].answers()
        ready() // the old one still hangs
        gate.countDown()
        phone.settle()
        assertEquals("the old engine is closed", 0, phone.engines[0].closed.count)
        assertTrue(speaker.voiceInfo, "voice-2" in speaker.voiceInfo)
        assertEquals(emptyList<String>(), phone.engines[0].said)
        assertEquals(listOf("turn right"), phone.engines[1].said)
    }

    /**
     * GitHub's emulator, E2E run 51832625350 (NewcomerE2ETest): the engine had answered after 0.4 s, the app's first picture
     * held the main thread for 2.4 s – the 3 s ran out before the answer's turn came, and the voice counted as silent.
     */
    @Test fun anAnswerBehindABusyMainThreadCounts_onlyNoAnswerIsSilence() {
        speaker.start()
        phone.engines[0].onInit(0) // given in time; the main thread gets to it only after the 3 s
        phone.advance(SentenceWatch.SILENT_AFTER_MS)
        assertFalse("the engine is not silent", speaker.failed)
        ready()
        assertEquals("no second engine", 1, phone.engines.size)

        speaker.stop(); speaker.start() // this one never answers
        phone.advance(SentenceWatch.SILENT_AFTER_MS - 1)
        assertFalse(speaker.failed)
        phone.advance(1)
        assertTrue("silence is noticed after 3 s", speaker.failed)
        assertEquals("a new engine is asked", 3, phone.engines.size)
        phone.advance(SentenceWatch.SILENT_AFTER_MS)
        phone.advance(SentenceWatch.SILENT_AFTER_MS)
        assertEquals("the last one is not given up for another", 4, phone.engines.size)
        assertTrue(speaker.failed)
        phone.engines[3].onInit(0) // late, but there
        ready()
        assertFalse("the voice counts again: never a whole tour of vibration for a missed start", speaker.failed)
        speaker.say("turn right")
        assertEquals(listOf("turn right"), phone.engines[3].said)
        phone.engines[3].events!!.error("turn right", -1)
        phone.idle()
        assertTrue("a sentence that cannot be played still counts for the tour", speaker.failed)
    }

    @Test fun aHangingReadingIsNoticed_vibrationAndANewStart() {
        hangs()
        var vibrated = 0
        speaker.onFailed = { vibrated++ }
        speaker.start()
        speaker.say("turn left")
        phone.engines[0].answers()
        phone.advance(SentenceWatch.VOICES_HUNG_MS - 1)
        assertFalse(speaker.failed)
        phone.advance(1)
        assertTrue("now the voice counts as failed", speaker.failed)
        assertEquals("the turns are vibrated from now on", 1, vibrated)
        assertEquals("a new engine is asked", 2, phone.engines.size)
        phone.engines[1].answers()
        ready()
        speaker.say("turn right")
        assertEquals("the late turn is not said, the next one is", listOf("turn right"), phone.engines[1].said)
        assertEquals(emptyList<String>(), phone.engines[0].said)
    }

    /**
     * GitHub's emulator, E2E run 49396929598: a cold engine took more than 2.5 s for its voices; given up, started again
     * twice, each new start slower – the first sentence came 20 s late and the voice counted as failed for the tour. A
     * slow reading is waited for, as when it ran on the main thread; only one that never ends counts as silence.
     */
    @Test fun aSlowReadingIsWaitedFor_theFirstSentenceWaits_aTurnOnlyShortly_theVoiceStays() {
        val gate = hangs()
        speaker.start()
        phone.engines[0].answers()
        assertNull("a turn is vibrated by its junction cue", VoiceOutage.meanwhile(Phrase.Junction(20.0, Turn.LEFT)))
        assertNotNull("everything else is felt at once", VoiceOutage.meanwhile(Phrase.Start(1_000.0, null, null)))
        speaker.say("turn left", SentenceWatch.TURN_WAIT_MS)
        phone.advance(SentenceWatch.TURN_WAIT_MS) // said later, the turn would be behind the rider
        speaker.say("Off we go")
        phone.advance(SentenceWatch.WAIT_MS - 1)
        gate.countDown()
        ready()
        phone.settle()
        assertFalse("the voice stays", speaker.failed)
        assertEquals("no second engine", 1, phone.engines.size)
        assertEquals("said as soon as the voice is there", listOf("Off we go"), phone.engines[0].said)
    }

    @Test fun aSentenceThatWaitedTooLongLapses() {
        val gate = hangs()
        speaker.start()
        phone.engines[0].answers()
        speaker.say("Off we go")
        phone.advance(SentenceWatch.WAIT_MS)
        gate.countDown()
        ready()
        phone.settle()
        assertEquals(emptyList<String>(), phone.engines[0].said)
        speaker.say("turn right")
        assertEquals("the next one is said", listOf("turn right"), phone.engines[0].said)
    }

    /**
     * GitHub's emulator, E2E run 51817517896 (NewcomerE2ETest): the setup's voice had long been ready, the tour bound an engine
     * of its own with its first sentence; it needed 3.7 s and „Off we go“ was never said.
     */
    @Test fun theVoiceStartedAtTheTapSaysTheToursFirstSentenceAtOnce() {
        val made = mutableListOf(speaker)
        val voice = ReadyVoice(phone::postDelayed) { made.removeFirst() }
        voice.prepare()
        voice.prepare() // a second tap on „Los geht's“: the same voice
        phone.engines[0].answers()
        ready()
        phone.advance(3 * SentenceWatch.SILENT_AFTER_MS)
        assertFalse("a voice that waits is not silent", speaker.failed)
        val tour = voice.take()
        phone.advance(ReadyVoice.KEEP_MS) // an unused voice would be closed now: this one is the tour's
        tour.say("Off we go")
        assertEquals("said at once, by the engine loaded before", listOf("Off we go"), phone.engines.single().said)
    }

    @Test fun anEngineStoppedSinceReportsNoFailure() {
        speaker.start()
        phone.engines[0].answers()
        ready()
        val old = phone.engines[0].events!!
        speaker.stop(); speaker.start()
        old.error("cut", -1)
        phone.idle()
        assertFalse("the new tour's turns are not vibrated for it", speaker.failed)
    }

    private companion object {
        val GOOGLE = VoiceSetup.Engine(Speaker.GOOGLE_TTS, "Google", google = true)
        /** Only a broken test waits this long. */
        const val WAIT_S = 20L
    }
}
