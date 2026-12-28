package com.onpath.app.navigation

import com.onpath.app.routing.Activity

/** When the map leaves the stretch of an open „Neue Route nehmen?“ for the position: riding on, before the next turn (Chriss 2026-12-27). */
object QuestionTurn {
    /** The turn is this near: about 20 s on the bike, 40 s on foot. */
    fun nearM(a: Activity): Double = if (a == Activity.HIKE) 50.0 else 120.0

    /** Less than this since the question came = standing (GPS drifts): the map stays with the question. */
    const val MOVED_M = 25.0
}
