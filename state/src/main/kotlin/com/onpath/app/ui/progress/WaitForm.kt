package com.onpath.app.ui.progress

/**
 * The three faces of waiting (Chriss 2026-11-29, docs/team/items/2026-11-29-three-ways-of-waiting.md): nothing at first, then the
 * loop (a white pill with a spinner in the middle of the visible map), then the box (the wait window). One rule and one place
 * for the limits, app and planner. Work in the background nobody waits for is no waiting.
 */
enum class WaitForm {
    NOTHING, LOOP, BOX;

    companion object {
        /** Under this nothing shows (it would only flash). */
        const val LOOP_MS = 400L
        /** From here the box takes over (his yes 21:13; 3 s was too short). */
        const val BOX_MS = 5_000L
        /** A paused wait (offline, waiting for Wi-Fi, the server busy) opens the box after this: the user can do something about it. */
        const val PAUSE_MS = 1_000L
        /** A map the user asked for: up to here nothing, the user waits – a quick map never flashes a box (Chriss 2026-12-11: 1 s). */
        const val MAP_MS = 1_000L

        /**
         * What shows [waitedMs] after the wait began. [background]: nobody waits for it. [menu]: a menu stands on the map – no
         * loop over it; [paused]: it cannot go on by itself ([PAUSE_MS]); [question]: a box or a question is open – it goes first, nothing beside it.
         * [map]: a map the user asked for (a place, a point, a tap, a route): every outcome is said in the box – it comes at [MAP_MS]
         * without the pill before it; a map there by then shows nothing (Chriss 2026-12-11).
         */
        fun of(waitedMs: Long, background: Boolean = false, menu: Boolean = false, question: Boolean = false,
               paused: Boolean = false, map: Boolean = false): WaitForm =
            when {
                background || question -> NOTHING
                map -> if (waitedMs >= MAP_MS) BOX else NOTHING
                waitedMs >= (if (paused) PAUSE_MS else BOX_MS) -> BOX
                waitedMs >= LOOP_MS && !menu -> LOOP
                else -> NOTHING
            }
    }
}

/**
 * Where the loop's white pill stands (Chriss 2026-11-29, picture pille-lage.png): the middle of the visible map. It never covers the
 * own position: with the dot under it (the map was just centred on it) it goes above the dot, or below it when there is no
 * room. Pure; all in pixels.
 */
object WaitPillPlace {
    /** The pill's top: [topPx]..[bottomPx] = the visible map, [pillH] / [pillW] its size, [dot] = the own position on screen (null = none). */
    fun topPx(topPx: Int, bottomPx: Int, widthPx: Int, pillW: Int, pillH: Int, dot: Pair<Float, Float>?, gapPx: Int): Int {
        val mid = topPx + ((bottomPx - topPx - pillH) / 2).coerceAtLeast(0)
        val (x, y) = dot ?: return mid
        val left = (widthPx - pillW) / 2
        val clear = x < left - gapPx || x > left + pillW + gapPx || y < mid - gapPx || y > mid + pillH + gapPx
        if (clear) return mid
        val above = (y - gapPx).toInt() - pillH
        if (above >= topPx) return above
        return (y + gapPx).toInt()
    }
}
