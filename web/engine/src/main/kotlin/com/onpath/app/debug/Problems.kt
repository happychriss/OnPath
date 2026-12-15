package com.onpath.app.debug

/**
 * Web stand-in for core's Problems log – it stays because the real one cannot run in the browser build: it starts a
 * scheduled executor and writes problems.json with java.nio / FileDescriptor (TeaVM has none of them; checked 2026-11-19:
 * the Wasm build fails on Executors, ConcurrentLinkedQueue (EventLog), File.toPath, FileOutputStream.getFD). Same calls,
 * keeps the last messages so the page can show them (and prints them to the browser console via stderr).
 * Level and Event are here only so the core files that name them (EventLog, MainStall, MapLibreLogLevel) compile.
 * [snapshot] / [clear] (and [Entry]) as in core, so a shared test can check that a failure was reported (D1, 2026-12-15:
 * PlanCodeTest / SyncTrackTest run here too); the stand-in does not merge equal entries.
 */
object Problems {
    enum class Level { INFO, WARN, ERROR, CRASH }
    data class Event(val time: Long, val area: String, val message: String)

    /** As core's entry; here [first] / [last] are 0 (no clock needed) and [count] is 1. */
    data class Entry(val level: Level, val area: String, val message: String, val detail: String?, val first: Long, val last: Long, val count: Int)

    private val recent = ArrayDeque<String>()
    private val entries = ArrayDeque<Entry>()

    fun info(area: String, message: String, t: Throwable? = null) = report(area, message, t, Level.INFO)
    fun warn(area: String, message: String, t: Throwable? = null) = report(area, message, t, Level.WARN)
    fun error(area: String, message: String, t: Throwable? = null) = report(area, message, t, Level.ERROR)
    fun trace(area: String, message: String) = add("TRACE", area, message, null)
    fun report(area: String, message: String, t: Throwable? = null, level: Level = Level.WARN) {
        if (muted == area to message) return
        entries.addLast(Entry(level, area, message, t?.toString(), 0L, 0L, 1))
        while (entries.size > 50) entries.removeFirst()
        add(level.name, area, message, t)
    }

    /** The reported problems (not the traces), newest first – as core's. */
    fun snapshot(): List<Entry> = entries.reversed()

    fun clear() { entries.clear(); recent.clear() }

    /** Web only: every message also goes here while set (WebPlaceAdd hands a shared decision's traces back as its „why“). */
    var tap: ((area: String, message: String) -> Unit)? = null

    /** Web only: the one message [quiet] leaves out (area to message), while set. */
    private var muted: Pair<String, String>? = null

    /**
     * Web only: runs [block] without the message [message] in [area] – a shared decision's report the page makes itself
     * (WebPlanChain.end: a failed run is reported once, by the page). Every other message goes through.
     */
    fun <T> quiet(area: String, message: String, block: () -> T): T {
        val before = muted
        muted = area to message
        try { return block() } finally { muted = before }
    }

    private fun add(level: String, area: String, message: String, t: Throwable?) {
        if (muted == area to message) return
        tap?.invoke(area, message)
        val line = "$level $area: $message" + (t?.let { " ($it)" } ?: "")
        System.err.println("[Problems] $line")
        recent.addLast(line)
        while (recent.size > 50) recent.removeFirst()
    }

    fun drain(): List<String> = recent.toList().also { recent.clear() }
}
