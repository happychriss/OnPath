package com.onpath.app.recording

import android.app.Application
import android.content.Context
import android.media.AudioAttributes
import android.os.Bundle
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.speech.tts.Voice
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.SQLiteMode
import java.time.Duration
import java.util.Collections
import java.util.Locale
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * The voice loads without holding the main thread (measured 2026-12-14: 0.1–0.5 s on a Pixel 7 with 474 voices, 1 s on
 * the S10, up to 1.8 s on a slow emulator – at the first sentence of a tour and again at each restart of the engine).
 * The engine here locks like Android's `TextToSpeech`: while its voices are read, `stop()` / `shutdown()` wait too.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
@SQLiteMode(SQLiteMode.Mode.LEGACY) // else Robolectric loads its native library and breaks Paparazzi in the same JVM (run 49333271504)
class SpeakerOffMainTest {
    private val context = RuntimeEnvironment.getApplication() as Context
    private val looper = shadowOf(Looper.getMainLooper())
    private val mainThread = Thread.currentThread()
    private val engines = Collections.synchronizedList(mutableListOf<Engine>())
    private var speaker: Speaker? = null

    /** [gate] closed = the reading of the voices hangs (at most 5 s, so that a red test ends). */
    private inner class Engine(val gate: CountDownLatch, val voiceName: String, val onInit: TextToSpeech.OnInitListener) : TextToSpeech(context, null) {
        val lock = Any()
        val reading = CountDownLatch(1)
        val closed = CountDownLatch(1)
        val said = mutableListOf<String>()
        val mainCalls: MutableSet<String> = Collections.synchronizedSet(mutableSetOf())
        @Volatile var used: String? = null
        private fun <T> call(what: String, f: () -> T): T {
            if (Thread.currentThread() === mainThread) mainCalls += what
            return synchronized(lock, f)
        }
        override fun getEngines(): List<EngineInfo> = call("engines") { listOf(EngineInfo().apply { name = GOOGLE; label = "Google" }) }
        override fun getDefaultEngine(): String = GOOGLE
        override fun getVoices(): Set<Voice> = call("voices") {
            reading.countDown()
            gate.await(5, TimeUnit.SECONDS)
            setOf(
                Voice("en", Locale.ENGLISH, 400, 200, false, emptySet()), Voice("de", Locale.GERMAN, 400, 200, false, emptySet()),
                Voice(voiceName, Locale.forLanguageTag(Speaker.language()), 500, 100, false, emptySet()),
            )
        }
        override fun isLanguageAvailable(loc: Locale?): Int = call("language") { LANG_AVAILABLE }
        override fun setVoice(voice: Voice?): Int = call("setVoice") { used = voice?.name; SUCCESS }
        override fun setSpeechRate(rate: Float): Int = call("rate") { SUCCESS }
        override fun setAudioAttributes(a: AudioAttributes?): Int = call("attributes") { SUCCESS }
        override fun setOnUtteranceProgressListener(l: UtteranceProgressListener?): Int = SUCCESS
        override fun speak(text: CharSequence?, mode: Int, params: Bundle?, id: String?): Int { said += text.toString(); return SUCCESS }
        override fun stop(): Int = call("stop") { SUCCESS }
        override fun shutdown() { call("shutdown") { closed.countDown() } }
    }

    private fun speaker(vararg gates: CountDownLatch): Speaker {
        val next = gates.iterator()
        return Speaker(context) { onInit, _ ->
            Engine(if (next.hasNext()) next.next() else open(), "voice-${engines.size + 1}", onInit).also { engines += it }
        }.also { speaker = it }
    }

    private fun open() = CountDownLatch(0)
    private fun Engine.answers() { onInit.onInit(TextToSpeech.SUCCESS); looper.idle() }

    /** The main thread goes on until [done] (at most 4 s: the work comes back from another thread). */
    private fun until(what: String, done: () -> Boolean) {
        val end = System.nanoTime() + 4_000_000_000L
        while (!done()) { assertTrue("in time: $what", System.nanoTime() < end); looper.idle(); Thread.sleep(2) }
    }

    /** [f] on the main thread does not wait for the hanging engine (it would stand 5 s). */
    private fun <T> quick(what: String, f: () -> T): T {
        val t = System.nanoTime(); val r = f(); val ms = (System.nanoTime() - t) / 1_000_000
        assertTrue("$what held the main thread for $ms ms", ms < 2_000)
        return r
    }

    @After fun end() { speaker?.stop(); looper.idle() }

    @Test fun theMainThreadGoesOnWhileTheVoicesAreRead() {
        val gate = CountDownLatch(1)
        val s = speaker(gate)
        s.start()
        quick("reading the voices") { engines[0].answers() }
        assertEquals(Speaker.State.STARTING, s.state)
        gate.countDown()
        until("ready") { s.state == Speaker.State.READY }
        assertEquals("the best voice of the app's language", "voice-1", engines[0].used)
        assertEquals("nothing of the loading on the main thread", emptySet<String>(), engines[0].mainCalls)
    }

    @Test fun aSentenceDuringTheLoadingIsSaidOnce() {
        val gate = CountDownLatch(1)
        val s = speaker(gate)
        s.start()
        s.say("before the answer")
        quick("reading the voices") { engines[0].answers() }
        s.say("turn left")
        assertEquals(emptyList<String>(), engines[0].said)
        gate.countDown()
        until("ready") { s.state == Speaker.State.READY }
        looper.idle()
        assertEquals("the latest one, once", listOf("turn left"), engines[0].said)
    }

    @Test fun stopWhileTheVoicesAreReadDoesNotWait() {
        val gate = CountDownLatch(1)
        val s = speaker(gate)
        val states = mutableListOf<Speaker.State>()
        s.onState = { states += it }
        s.start()
        s.say("turn left")
        quick("reading the voices") { engines[0].answers() }
        assertTrue(engines[0].reading.await(2, TimeUnit.SECONDS))
        quick("stop") { s.stop() }
        gate.countDown()
        assertTrue("the engine is closed all the same", engines[0].closed.await(4, TimeUnit.SECONDS))
        repeat(20) { looper.idle(); Thread.sleep(5) }
        assertEquals("the late answer is dropped", emptyList<Speaker.State>(), states)
        assertEquals(emptyList<String>(), engines[0].said)
    }

    @Test fun anOlderStartsAnswerIsDroppedAfterANewStart() {
        val gate = CountDownLatch(1)
        val s = speaker(gate)
        s.start()
        quick("reading the voices") { engines[0].answers() }
        assertTrue(engines[0].reading.await(2, TimeUnit.SECONDS))
        quick("stop and start") { s.stop(); s.start() }
        s.say("turn right")
        engines[1].answers()
        until("ready with the new engine, the old one still hanging") { s.state == Speaker.State.READY }
        gate.countDown()
        assertTrue(engines[0].closed.await(4, TimeUnit.SECONDS))
        repeat(20) { looper.idle(); Thread.sleep(5) }
        assertTrue(s.voiceInfo, "voice-2" in s.voiceInfo)
        assertEquals(emptyList<String>(), engines[0].said)
        assertEquals(listOf("turn right"), engines[1].said)
    }

    @Test fun aHangingReadingIsNoticed_vibrationAndANewStart() {
        val gate = CountDownLatch(1)
        val s = speaker(gate)
        var failed = 0
        s.onFailed = { failed++ }
        s.start()
        s.say("turn left")
        quick("reading the voices") { engines[0].answers() }
        assertTrue(engines[0].reading.await(2, TimeUnit.SECONDS))
        assertFalse(s.failed)
        quick("the watch") { looper.idleFor(Duration.ofMillis(SentenceWatch.VOICES_AFTER_MS)) }
        assertTrue("the turn is vibrated", s.failed)
        assertEquals(1, failed)
        assertEquals("a new engine is asked", 2, engines.size)
        engines[1].answers()
        until("ready") { s.state == Speaker.State.READY }
        looper.idle()
        assertEquals("the sentence goes to the new engine, once", listOf("turn left"), engines[1].said)
        assertNotEquals("turn left", engines[0].said.firstOrNull())
        gate.countDown()
    }

    @Test fun aReadVoiceIsNotReportedAsSilentLater() {
        val s = speaker()
        s.start()
        engines[0].answers()
        until("ready") { s.state == Speaker.State.READY }
        looper.idleFor(Duration.ofMillis(3 * SentenceWatch.SILENT_AFTER_MS))
        assertFalse(s.failed)
        assertEquals(1, engines.size)
    }

    private companion object { const val GOOGLE = Speaker.GOOGLE_TTS }
}
