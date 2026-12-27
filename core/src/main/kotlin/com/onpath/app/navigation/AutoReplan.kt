package com.onpath.app.navigation

import com.onpath.app.data.Format
import com.onpath.app.routing.Activity
import com.onpath.strings.*
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sign

/**
 * Settings → Navigation „Abseits der Route automatisch neu planen“ (owner + captain, default off – VISION's
 * "a new route comes only after asking" holds because the user switches it on himself). On: a found way back is taken
 * at once, exactly as a tap on „Neue Route“ ([Navigator.take]) – the plan stays (grey original), the recording goes on –
 * and Navigate shows „Neue Route · 300 m länger“ for a moment, the voice says „Neue Route, 300 Meter länger.“.
 * Still asked, as today: no way found ([NavPrompt.NoWay]), a stop left out or in question (B1: „Einen Halt auslassen
 * fragt weiter.“), after „Original behalten“, an activity switch, a question already on screen, and in Plan.
 * Pure.
 */
object AutoReplan {
    /**
     * The line [version] of the session was taken by itself; [extraM] = its new length minus the plan's rest;
     * [sameWayFor] = the activity switched to without a question, the way stays the same ([RouteDifference.same]).
     */
    data class Taken(val version: Int, val extraM: Double, val sameWayFor: Activity? = null)

    /**
     * The [Navigator]'s part: the setting ([on], set by the service from the settings, live) and the line it took
     * ([shown] while that line is followed). Taken by [Navigator.take] after walking on, the way from here is computed
     * first; [takenAgain] marks the line then.
     */
    class Memo {
        var on = false
        private var taken: Taken? = null
        private var pending: Double? = null

        fun shown(version: Int): Taken? = taken?.takeIf { it.version == version }

        /** A line was taken by a tap, a lead or a restore: no auto line. */
        fun tapped() { taken = null }

        /** The activity was switched and the way stays the same (Chriss 2026-12-27): no question, only the calm line. */
        fun sameWay(version: Int, activity: Activity) { taken = Taken(version, 0.0, activity) }

        /** No pending auto take any more (kept, back on the route). */
        fun drop() { pending = null }

        /** [Navigator.take] answered the found way back: taken now, or after a search from here ([takenAgain]). */
        fun after(step: Navigator.Step, version: Int, extraM: Double) {
            if (step.lineChanged) taken = Taken(version, extraM) else pending = extraM
        }

        /** The search from here ended in a taken line [version]; [freshExtraM] its difference when it is the new way. */
        fun takenAgain(version: Int, freshExtraM: Double?) {
            pending?.let { taken = Taken(version, freshExtraM ?: it) }
            pending = null
        }
    }

    /** Is the found way back [q] taken without asking? [before] = what Navigate showed while it was searched. */
    fun takes(on: Boolean, navigating: Boolean, before: NavPrompt?, q: NavPrompt.Question): Boolean =
        on && navigating && (before == NavPrompt.Searching || before is NavPrompt.NoWay) &&
            q.switch == null && q.skipStop == null && q.via == null

    /**
     * The difference as said and shown (one rule for screen and voice, voice-guidance „rounded numbers“): under
     * [SAME_M] 0 = „about as long“, under 1 km 50 m steps, from 1 km 0.1 km steps. Signed.
     */
    fun roundedM(m: Double): Double {
        val a = abs(m)
        val r = when {
            a < SAME_M -> 0.0
            a < 975 -> (a / 50).roundToInt() * 50.0
            else -> (a / 100).roundToInt() * 100.0
        }
        return if (r == 0.0) 0.0 else r * sign(m)
    }

    /** What Navigate shows for a moment: „E-Bike · Route bleibt gleich“, else the new route's difference. */
    fun line(t: Taken): String = t.sameWayFor?.let { Txt.s(Res.string.nav_switch_same_way, it.label) } ?: line(t.extraM)

    /** „Neue Route · 300 m länger“ / „… kürzer“ / „Neue Route · etwa gleich lang“. */
    fun line(extraM: Double): String {
        val r = roundedM(extraM)
        return when {
            r == 0.0 -> Txt.s(Res.string.nav_auto_same)
            r > 0 -> Txt.s(Res.string.nav_auto_longer, Format.distance(r))
            else -> Txt.s(Res.string.nav_auto_shorter, Format.distance(-r))
        }
    }

    /** Below this the new route is „about as long“ (GPS and snapping move the rest by a few dozen metres). */
    const val SAME_M = 50.0
}
