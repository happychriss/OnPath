package com.onpath.app.time

/**
 * The one place :core reads the time from (port for "clock", docs/design/multiplatform.md req. 2). [nowMs] is wall time
 * (stored stamps, file ages), [nanos] a steady clock that only goes forward (durations, waits). The drivers are the JVM's
 * `System.currentTimeMillis` / `System.nanoTime` – the phone, the unit tests and the web planner (TeaVM) use them as they are;
 * a target without them (iOS) sets its own. The slices' injected `Clock` (:state, `ui/Ports.kt`) is a separate thing: it is
 * handed to one object, this is the default behind the `now: () -> Long = …` parameters. The rule test lists the files that
 * may still call `System.currentTimeMillis` / `System.nanoTime` themselves: only this one.
 */
object Clocks {
    @Volatile var wall: () -> Long = { System.currentTimeMillis() }
    @Volatile var steady: () -> Long = { System.nanoTime() }

    fun nowMs(): Long = wall()
    fun nanos(): Long = steady()
}
