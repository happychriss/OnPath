package com.onpath.app.ui

import com.onpath.app.routing.TurnDetector
import com.onpath.app.routing.TurnKind

// What the turn card names – split out of NavigateScreen.kt.

/** Off the line by more than this: no turn hint (the off-route chip / warning takes over). */
internal const val TURN_HIDE_OFF_M = 40.0

/** The hint shown: the next roundabout when it comes before the next drawn turn (+ [ROUNDABOUT_SLACK_M]), else the turn. */
internal fun turnHint(turn: Pair<TurnKind, Double>?, roundabout: Pair<Int, Double>?): TurnHint? = when {
    roundabout != null && (turn == null || roundabout.second <= turn.second + ROUNDABOUT_SLACK_M) ->
        TurnHint(turn?.first ?: TurnKind.RIGHT, roundabout.second, roundabout = roundabout.first)
    turn != null -> TurnHint(turn.first, turn.second)
    else -> null
}

/** A roundabout this little after the drawn turn is the same place (its entry bend). */
internal const val ROUNDABOUT_SLACK_M = 40.0

/** The card may name a turn, a roundabout, "straight on": only on the route. */
internal fun turnShown(offM: Double?, offRouteAlert: Boolean): Boolean = !offRouteAlert && (offM ?: 0.0) <= TURN_HIDE_OFF_M

/** The next turn ahead and its distance, or null (no line, no fix, off route, or > 500 m away). */
internal fun nextTurnHint(
    turns: List<com.onpath.app.routing.Turn>, totalM: Double, remainingM: Double?, offM: Double?, offRouteAlert: Boolean,
): Pair<com.onpath.app.routing.Turn, Double>? {
    if (turns.isEmpty() || remainingM == null || !turnShown(offM, offRouteAlert)) return null
    return TurnDetector.nextTurn(turns, (totalM - remainingM).coerceAtLeast(0.0))
}

/**
 * A question about another activity is open while riding on: the map comes back before the next turn ([MapViewSlice.questionTurn]).
 * Asked here because the card names no turn while anything is asked (`RecState.offRouteAlert` = any prompt).
 */
@androidx.compose.runtime.Composable
internal fun QuestionTurnWatch(map: MapViewSlice, nav: com.onpath.app.navigation.NavState?, turns: List<com.onpath.app.routing.Turn>,
                               totalM: Double, remainingM: Double?, offM: Double?) {
    if ((nav?.prompt as? com.onpath.app.navigation.NavPrompt.Question)?.switch == null) return
    val inM = nextTurnHint(turns, totalM, remainingM, offM, offRouteAlert = false)?.second ?: return
    androidx.compose.runtime.LaunchedEffect(inM) { map.questionTurn(inM) }
}
