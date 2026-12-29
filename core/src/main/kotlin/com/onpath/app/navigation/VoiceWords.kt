package com.onpath.app.navigation

import com.onpath.app.routing.JunctionCue

/** The turn a [Phrase] names. */
enum class Turn { LEFT, SLIGHT_LEFT, SHARP_LEFT, KEEP_LEFT, RIGHT, SLIGHT_RIGHT, SHARP_RIGHT, KEEP_RIGHT, U_TURN, ROUNDABOUT;
    companion object {
        fun of(c: JunctionCue): Turn = when (c) {
            JunctionCue.LEFT -> LEFT
            JunctionCue.SLIGHT_LEFT -> SLIGHT_LEFT
            JunctionCue.SHARP_LEFT -> SHARP_LEFT
            JunctionCue.KEEP_LEFT -> KEEP_LEFT
            JunctionCue.RIGHT -> RIGHT
            JunctionCue.SLIGHT_RIGHT -> SLIGHT_RIGHT
            JunctionCue.SHARP_RIGHT -> SHARP_RIGHT
            JunctionCue.KEEP_RIGHT -> KEEP_RIGHT
            JunctionCue.U_TURN_LEFT, JunctionCue.U_TURN_RIGHT -> U_TURN
            JunctionCue.ROUNDABOUT -> ROUNDABOUT
        }
    }
}

/**
 * The kind of way a turn goes onto (owner, Hilden: every park path was a "Feldweg"): from the way type of the
 * route ([com.onpath.app.routing.WayAttrs.wayType]) – TRACK only on a real track, CYCLEWAY a bike way, WAY a footway (on
 * the bike also a path), PATH a path on foot, ROAD a street; from the router's classes only when the line has no way types.
 */
enum class WayKind { PATH, TRACK, ROAD, CYCLEWAY, WAY }
