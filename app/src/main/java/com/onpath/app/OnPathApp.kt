package com.onpath.app

import android.app.ActivityManager
import android.app.Application
import android.os.Debug
import android.os.SystemClock
import android.util.Log
import com.onpath.app.data.AppLanguage
import com.onpath.app.debug.Health
import com.onpath.app.debug.MapLibreLogLevel
import com.onpath.app.debug.Problems
import com.onpath.app.live.LiveEdge
import com.onpath.app.recording.AppVisibility
import com.onpath.app.recording.BatteryWatch
import com.onpath.app.recording.RecordingService
import com.onpath.app.routing.PlanLinks
import com.onpath.app.ui.StartupWarmUp
import com.onpath.app.ui.search.SearchSession
import com.onpath.strings.Txt
import org.maplibre.android.MapLibre
import org.maplibre.android.log.Logger
import org.maplibre.android.log.LoggerDefinition
import java.util.concurrent.atomic.AtomicLong

class OnPathApp : Application() {
    override fun onCreate() {
        super.onCreate()
        // this build's planner, before anything builds a link or opens the mailbox
        PlanLinks.host = BuildConfig.PLANNER_HOST
        // Problems first: everything after this may report into it (debug/Problems.kt).
        Problems.logSink = { level, tag, msg, t ->
            when (level) {
                Problems.Level.INFO -> Log.i(tag, msg, t)
                Problems.Level.WARN -> Log.w(tag, msg, t)
                Problems.Level.ERROR, Problems.Level.CRASH -> Log.e(tag, msg, t)
            }
        }
        Problems.init(filesDir)
        installCrashCapture()
        // the chosen language first; a text that cannot be read is a problem, not a crash
        AppLanguage.apply(this)
        Txt.onError = { msg, e -> Problems.error("text", msg, e) }
        // the text tables' classes load off the main thread (S10: 1.7 s SettingsPage.<clinit> at the first Plan frame)
        StartupWarmUp.start()
        installMapLibreLogger()
        // Must happen before any MapView is created. No API key / network needed.
        MapLibre.getInstance(this)
        RecordingService.createChannels(this)
        // on screen or not: the off-route question is a heads-up only when the app is not on screen (AppVisibility)
        registerActivityLifecycleCallbacks(AppVisibility.callbacks)
        // the search index's size in the health line (only when it was built – the line never builds it)
        Health.searchEntries = {
            SearchSession.peekAreas(filesDir)?.latest?.size
        }
        Health.start() // a health line every 10 min in the event log
        // live sharing (docs/design/live-tracking.md): its lane beside the recording; idle unless a tour is shared
        LiveEdge.attach(this)
        // „Akku sparen“ for the recording, and the battery estimate of a navigated tour (R-10, owner)
        BatteryWatch.attach(this)
    }

    /** Android may reset the default locale to the phone's on a configuration change: keep the chosen language. */
    override fun onConfigurationChanged(newConfig: android.content.res.Configuration) {
        super.onConfigurationChanged(newConfig)
        AppLanguage.apply(this)
    }

    /** A crash is written to the problem log (synchronously) before Android ends the app – shown at the next start. */
    private fun installCrashCapture() {
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, e ->
            Problems.report("app", "OnPath stopped unexpectedly (${thread.name})", e, Problems.Level.CRASH)
            previous?.uncaughtException(thread, e)
        }
    }

    /**
     * MapLibre's own warnings and errors – including those of the native map engine (missing glyphs, tiles that
     * cannot be parsed, style problems) – go to the problem log instead of only logcat.
     * MapLibre also reports harmless internal notes via Logger.e/w; [MapLibreLogLevel] decides the level, so only
     * errors that break the map are announced on screen.
     */
    private fun installMapLibreLogger() {
        Logger.setLoggerDefinition(object : LoggerDefinition {
            override fun v(tag: String, msg: String) {}
            override fun v(tag: String, msg: String, tr: Throwable?) {}
            override fun d(tag: String, msg: String) {}
            override fun d(tag: String, msg: String, tr: Throwable?) {}
            override fun i(tag: String, msg: String) { Log.i(tag, msg) }
            override fun i(tag: String, msg: String, tr: Throwable?) { Log.i(tag, msg, tr) }
            override fun w(tag: String, msg: String) = report(MapLibreLogLevel.Priority.WARN, tag, msg, null)
            override fun w(tag: String, msg: String, tr: Throwable?) = report(MapLibreLogLevel.Priority.WARN, tag, msg, tr)
            override fun e(tag: String, msg: String) = report(MapLibreLogLevel.Priority.ERROR, tag, msg, null)
            override fun e(tag: String, msg: String, tr: Throwable?) = report(MapLibreLogLevel.Priority.ERROR, tag, msg, tr)
        })
        Logger.setVerbosity(Logger.WARN)
    }

    /** Harmless internal notes are INFO, only map-breaking errors are ERROR (announced) – see [MapLibreLogLevel]. */
    private fun report(priority: MapLibreLogLevel.Priority, tag: String, msg: String, tr: Throwable?) {
        Problems.report("map", "MapLibre ($tag): $msg", tr, MapLibreLogLevel.of(priority, tag, msg, tr != null))
        if (msg == BAD_ALLOC) noteMemory()
    }

    /**
     * MapLibre got no memory while drawing: how much there was at that moment, at most once a minute (it can come with
     * every frame, on the render thread). Little native heap and much free memory = a wrong size inside MapLibre, not a
     * full phone.
     */
    private fun noteMemory() {
        val now = SystemClock.elapsedRealtime()
        val last = memoryNotedAt.get()
        if ((last != 0L && now - last < MEMORY_NOTE_MS) || !memoryNotedAt.compareAndSet(last, now)) return
        try {
            val m = ActivityManager.MemoryInfo()
            getSystemService(ActivityManager::class.java).getMemoryInfo(m)
            Problems.warn("map", "Memory when MapLibre got none: native heap ${Debug.getNativeHeapAllocatedSize() / MB} MB, " +
                "phone free ${m.availMem / MB} MB, low memory ${m.lowMemory}")
        } catch (e: Exception) {
            Problems.warn("map", "Memory when MapLibre got none: not readable", e)
        }
    }

    private val memoryNotedAt = AtomicLong()

    private companion object {
        const val BAD_ALLOC = "std::bad_alloc"
        const val MEMORY_NOTE_MS = 60_000L
        const val MB = 1_048_576
    }
}
