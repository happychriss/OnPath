package com.onpath.app.ui

import com.onpath.app.domain.tour.StopAhead
import com.onpath.app.navigation.SpeedWindow
import com.onpath.app.navigation.VoiceGuide
import com.onpath.app.routing.TurnDetector
import com.onpath.app.routing.TurnKind
import com.onpath.strings.*

// What the turn card names – split out of NavigateScreen.kt.

/** [roundabout]: non-null = the turn is a roundabout, with the exit to take (0 = unknown). */
data class TurnHint(val kind: TurnKind, val distanceM: Double, val roundabout: Int? = null,
                    /** BRouter's angle of the roundabout turn (> 0 right): where the drawn sign's exit goes. */
                    val roundaboutAngle: Float? = null,
                    /** The new route starts behind: "Umdrehen" with the U sign (owner). */
                    val turnRound: Boolean = false,
                    /** No turn near: "↑ Geradeaus · 2,4 km" to the next one (the card always there, owner). */
                    val straight: Boolean = false,
                    /** The kind of way the turn goes onto, as the voice says it ("Links auf den Radweg"); null = no word. */
                    val onto: com.onpath.app.navigation.WayKind? = null,
                    /** The next plan stop comes first: "1,2 km · Stopp 2 · Leiteralm" with the stop's sign ([NextStop]). */
                    val stop: StopAhead? = null,
                    /** The turn right after this one ("Links, dann rechts"); it takes the way word's place on the one line. */
                    val then: ThenTurn? = null) {
    /** This turn alone. */
    val first: String get() = if (stop != null) stop.label else if (straight) Txt.s(Res.string.nav_straight_on) else if (turnRound) Txt.s(Res.string.nav_turn_round)
        else roundabout?.let { com.onpath.app.routing.JunctionCue.ROUNDABOUT.text(it) }
            ?: onto?.takeIf { then == null }?.let { com.onpath.app.navigation.VoiceText.onto(kind.label, it) } ?: kind.label
    val label: String get() = withThen(first)

    /** [text] about this turn and the one after it. */
    fun withThen(text: String): String = when {
        then == null || stop != null || straight -> text
        then.kind == kind && roundabout == null && !turnRound -> Txt.s(Res.string.nav_then_again, text, then.word)
        else -> Txt.s(Res.string.nav_then, text, then.word)
    }
}

/** The turn named after another one; [kind] null = a roundabout. */
data class ThenTurn(val kind: TurnKind?) {
    val word: String get() = Txt.s(when (kind) {
        null -> Res.string.nav_then_roundabout
        TurnKind.SLIGHT_LEFT -> Res.string.nav_then_slight_left
        TurnKind.LEFT -> Res.string.nav_then_left
        TurnKind.SHARP_LEFT -> Res.string.nav_then_sharp_left
        TurnKind.U_TURN_LEFT -> Res.string.nav_then_hairpin_left
        TurnKind.SLIGHT_RIGHT -> Res.string.nav_then_slight_right
        TurnKind.RIGHT -> Res.string.nav_then_right
        TurnKind.SHARP_RIGHT -> Res.string.nav_then_sharp_right
        TurnKind.U_TURN_RIGHT -> Res.string.nav_then_hairpin_right
    })
}

/**
 * The turn right after the shown [hint], when it is closer behind it than [withinM] (the voice's rule: it names both).
 * [alongM] = the progress [hint]'s distance counts from; [roundaboutM] = the distance to the next roundabout.
 */
internal fun turnThen(turns: List<com.onpath.app.routing.Turn>, alongM: Double, hint: TurnHint, roundaboutM: Double?, withinM: Double): ThenTurn? {
    val at = alongM + hint.distanceM
    val turn = turns.firstOrNull { it.distanceFromStart > at + 1 }
    val round = roundaboutM?.takeIf { hint.roundabout == null }?.let { alongM + it }?.takeIf { it > at }
    if (round != null && (turn == null || round < turn.distanceFromStart)) return ThenTurn(null).takeIf { round - at < withinM }
    return turn?.takeIf { !it.turnRound && it.distanceFromStart - at < withinM }?.let { ThenTurn(it.kind) }
}

/**
 * How close the turn after the shown one must follow to be named with it: [VoiceGuide.thenWithinM] at the speed the voice
 * plans with. For one turn it only grows, so a turn once named does not come and go with the speed.
 */
internal class ThenWithin(private val bike: Boolean) {
    private val speeds = SpeedWindow()
    private var nowMs = 0L
    private var turnAt = Double.NaN
    private var withinM = 0.0

    fun note(l: android.location.Location) = note(if (l.hasSpeed()) l.speed.toDouble() else null, l.elapsedRealtimeNanos / 1_000_000L)
    fun note(mps: Double?, atMs: Long) { if (atMs != nowMs) speeds.note(mps, atMs); nowMs = atMs }

    /** For the turn [atM] metres along the line. */
    fun at(atM: Double): Double {
        val now = VoiceGuide.thenWithinM(speeds.speedOrNull(nowMs), bike)
        withinM = if (kotlin.math.abs(atM - turnAt) < 1.0) maxOf(withinM, now) else now
        turnAt = atM
        return withinM
    }
}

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
