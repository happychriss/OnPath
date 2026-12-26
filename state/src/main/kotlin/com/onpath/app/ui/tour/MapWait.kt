package com.onpath.app.ui.tour

/**
 * How long „Los geht's“ waits for the route's maps while nobody looks (the app behind another one or the lock screen): the recording
 * runs since the tap, but only the started tour guides – better a tour without all maps than none. With OnPath in front the box is
 * there and the user decides, so nothing runs out.
 */
class MapWait(private val idleMs: Long = IDLE_MS, private val allMs: Long = ALL_MS) {
    private var behindSince: Long? = null
    private var idleSince: Long? = null

    /** Asked at every look: the tour starts without the maps now. [loading]: they are on their way. */
    fun over(now: Long, inFront: Boolean, loading: Boolean): Boolean {
        if (inFront) { behindSince = null; idleSince = null; return false }
        val behind = behindSince ?: now.also { behindSince = it }
        idleSince = if (loading) null else idleSince ?: now
        return now - behind >= allMs || idleSince?.let { now - it >= idleMs } == true
    }

    companion object {
        /** Nothing loads (no network, an error, the server holds it) for this long. */
        const val IDLE_MS = 60_000L
        /** They load and load. */
        const val ALL_MS = 10 * 60_000L
    }
}
