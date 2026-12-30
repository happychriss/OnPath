package com.onpath.app.domain.tour

/**
 * When a navigated tour warns about the battery and saves by itself (owner 2026-12-30, R-10): the user must hear that the battery
 * will not last to the destination, on a short tour too. Two stages, each at most once per tour:
 * - [Stage.FORECAST]: the destination would be reached with less than [BatteryEstimate.ASK_BELOW_PCT]. Until the use is measured
 *   ([BatteryEstimate.usePerHour]) it counts with [ASSUMED_PER_HOUR], and only at [ASSUME_FROM_PCT] or below – a full
 *   battery on a long day is no reason to warn. Not while the user saves already.
 * - [Stage.LOW]: [LOW_PCT] or less, in any case.
 * With the warning „Akku sparen“ goes on for this tour. Switched off by hand it does not come on by itself again on this
 * tour; charging takes back only what was switched on here, and a cable pulled while the battery is still tight brings it back
 * without a new warning. An open warning stays until it is answered, the phone charges, the destination is reached or the
 * tour ends. Pure; one owner.
 */
class BatteryWarnings(stored: State = State()) {
    enum class Stage { FORECAST, LOW }

    /**
     * What a tour keeps over a restart (R-07): [answered] = the last stage done with, [auto] = saving was switched on here,
     * [declined] = the user switched it off, [resume] = charging took it back.
     */
    data class State(val answered: Stage? = null, val auto: Boolean = false, val declined: Boolean = false, val resume: Boolean = false) {
        fun encode(tour: Long): String = listOf(tour, answered?.name ?: "", auto, declined, resume).joinToString(":")

        companion object {
            /** The state stored for [tour]; another tour's, none or an unknown one = a fresh tour. */
            fun decode(s: String?, tour: Long): State {
                val p = s?.split(":")?.takeIf { it.size == 5 && it[0] == "$tour" } ?: return State()
                return State(Stage.entries.firstOrNull { it.name == p[1] }, p[2] == "true", p[3] == "true", p[4] == "true")
            }
        }
    }

    /** What to do now: say the stage [opened]; switch „Akku sparen“ to [save] (null = leave it). */
    data class Step(val opened: Stage? = null, val save: Boolean? = null)

    var state: State = stored
        private set
    /** The warning that waits for its answer now. */
    var open: Stage? = null
        private set

    /** The newest numbers; [level] null = not known, [saving] = „Akku sparen“ is on now, whoever switched it. */
    fun update(level: Int?, charging: Boolean, usePerHour: Double?, toGoS: Double?, saving: Boolean, arrived: Boolean): Step {
        if (charging) {
            answer()
            if (!state.auto) return Step()
            state = state.copy(auto = false, resume = true)
            return Step(save = false)
        }
        if (level == null) return Step()
        if (arrived) { answer(); return Step() }
        val opened = due(level, usePerHour, toGoS, saving, open ?: state.answered)
        if (opened != null) open = opened
        if (saving || state.declined || (opened == null && !(state.resume && tight(level, usePerHour, toGoS)))) return Step(opened)
        state = state.copy(auto = true, resume = false)
        return Step(opened, save = true)
    }

    /** Answered, or no longer a question: this stage is done with for this tour. */
    fun answer() { open?.let { state = state.copy(answered = it) }; open = null }

    /** The user switched „Akku sparen“ by hand (the notification, the box or ⚙): from now on it is the user's own. */
    fun switched(on: Boolean) { state = state.copy(auto = false, declined = state.declined || !on, resume = false) }

    companion object {
        /** At this level it warns in any case. */
        const val LOW_PCT = 10
        /** The use before it is measured: the budget for navigation with the screen on (requirements, section 8). */
        const val ASSUMED_PER_HOUR = 15.0
        /** The assumed use counts only from this level down. */
        const val ASSUME_FROM_PCT = 30

        /** Will the battery not last to the destination, or is it low? */
        fun tight(level: Int, usePerHour: Double?, toGoS: Double?): Boolean = level <= LOW_PCT ||
            BatteryEstimate.belowAtGoal(level, usePerHour ?: ASSUMED_PER_HOUR.takeIf { level <= ASSUME_FROM_PCT }, toGoS)

        /** The stage to open now, given the last one opened or answered on this tour ([done]). */
        private fun due(level: Int, usePerHour: Double?, toGoS: Double?, saving: Boolean, done: Stage?): Stage? = when {
            level <= LOW_PCT -> Stage.LOW.takeIf { done != Stage.LOW }
            done != null || saving -> null
            else -> Stage.FORECAST.takeIf { tight(level, usePerHour, toGoS) }
        }
    }
}
