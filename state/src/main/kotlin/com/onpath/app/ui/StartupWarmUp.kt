package com.onpath.app.ui

import com.onpath.app.debug.Problems
import com.onpath.strings.Res
import com.onpath.strings.allStringResources

/**
 * Loads the text tables' classes once at app start on a background thread, so the first frame that needs them does not
 * (S10 2026-12-04: `SettingsPage.<clinit>` held the main thread 1.7 s at the first Plan frame).
 *
 * Why it is slow: the generated string tables (`CommonMainString0..N`) hold ~500 lazy entries each; the first touch of
 * one loads and initialises that whole class (hundreds of small lambda classes on Android). [SettingsPage]'s titles are
 * spread over several tables, so its class init paid for them. JVM measure (desktop, warm JIT): 59 ms for
 * `SettingsPage.entries`, 54 ms more for every other table – a cold phone is ~30× slower.
 *
 * Nothing changes in behaviour: class init is thread-safe in the JVM / ART – a main thread that needs a table while this
 * thread loads it waits for the rest of that load. The thread runs at normal priority (as the main thread), not the lowest:
 * a lowest-priority thread holding a class init that main waits for could be starved on a busy phone (priority inversion)
 * and make main wait longer than loading the table itself. No texts are read (no language, no context). A failure is a
 * note in the problem log, never a crash (the main thread then loads as before).
 */
object StartupWarmUp {

    /** Loads the tables now on the calling thread; returns how many texts are known (tests). */
    @OptIn(org.jetbrains.compose.resources.ExperimentalResourceApi::class)
    fun warm(): Int {
        SettingsPage.entries.size // the class named in the S10 trace, with the tables of its titles
        return Res.allStringResources.size // every other table (each entry's StringResource: no text is read)
    }

    /** [warm] on its own daemon thread at normal priority (see the class comment); returns at once. */
    fun start(): Thread = Thread({
        try { warm() } catch (e: Throwable) {
            Problems.warn("app", "Texts not loaded ahead at start; the first screen that needs them loads them", e)
        }
    }, "onpath-warmup").apply { isDaemon = true; priority = Thread.NORM_PRIORITY; start() }
}
