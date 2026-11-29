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

        /**
         * What shows [waitedMs] after the wait began. [background]: nobody waits for it. [menu]: a menu stands on the map – no
         * loop over it; [question]: a box or a question is open – it goes first, nothing beside it.
         */
        fun of(waitedMs: Long, background: Boolean = false, menu: Boolean = false, question: Boolean = false): WaitForm =
            NOTHING // not built yet: waits for the map-loading branches
    }
}
