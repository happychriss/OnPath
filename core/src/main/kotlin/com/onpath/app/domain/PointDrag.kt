package com.onpath.app.domain

import com.onpath.app.routing.GeoPoint
import com.onpath.app.routing.PlanPoints

/**
 * Moving a plan point on the map (F-PLAN-04): hold it until it vibrates, then slide – the point lifts and follows the finger;
 * lifting the finger puts it down (one Undo step, the route is computed again). Held and let go without sliding, it opens
 * its menu. Pure; the touch events come from the map host (ui/MapHost), which draws it with ui/PointDragLayer.
 */
object PointDrag {
    /** The finger's way from where it went down that makes a held point move – a slip while letting go still opens the menu. */
    const val START_DP = 16f

    /** The moved point stands this far above the finger, so the finger never covers the spot it lands on. */
    const val LIFT_DP = 56f

    /**
     * Whether plan point [index] may be moved: on a tour only what lies ahead ([passed] = the points behind the user,
     * navigation/TourSplit). A round trip's start and end move together – with the start passed, neither does.
     */
    fun liftable(plan: List<GeoPoint>, index: Int, passed: Set<Int>): Boolean =
        index in plan.indices && PlanPoints.movesWith(plan, index).none { it in passed }

    /** The plan points next to [index], by their index: the moved point is drawn joined to them until the route is computed. */
    fun neighbours(plan: List<GeoPoint>, index: Int): List<Int> {
        if (index !in plan.indices) return emptyList()
        val own = PlanPoints.movesWith(plan, index)
        return own.flatMap { listOf(it - 1, it + 1) }.filter { it in plan.indices && it !in own }.distinct().sorted()
    }

    /**
     * One press of the map, from the finger going down to its lift. From the vibration on a point that may move the press
     * belongs to the point ([owns]): the map gets nothing more of it, so it neither pans nor reports a hold of its own.
     */
    class Press {
        /** What the map host does now: lift the point, let it follow, open its menu, put it down, or put it back. */
        enum class Event { NONE, LIFT, MOVE, MENU, DROP, BACK }

        private enum class Phase { IDLE, DOWN, HELD, LIFTED, OVER }
        private var phase = Phase.IDLE

        /** The plan point under the finger when it went down. */
        var point = -1; private set

        val owns: Boolean get() = phase == Phase.HELD || phase == Phase.LIFTED || phase == Phase.OVER

        /** A finger went down on [point] (-1 = none that may move): a new press. */
        fun down(point: Int) { this.point = point; phase = if (point >= 0) Phase.DOWN else Phase.IDLE }

        /**
         * The hold is long enough: its ring is full, or the map reports its long press first – the ring fills by the frame
         * clock and comes late when frames are slow. True once per press, when the point takes it: now it vibrates.
         * Never true for a hold on the empty map: [Phase.DOWN] is only set by [down], for a press that began on a point that may move.
         */
        fun armed(): Boolean = (phase == Phase.DOWN).also { if (it) phase = Phase.HELD }

        /** The finger is [wayDp] away from where it went down. Before the vibration such a slide is the map's. */
        fun move(wayDp: Float): Event = when {
            phase == Phase.DOWN && wayDp >= START_DP -> { phase = Phase.IDLE; Event.NONE }
            phase == Phase.HELD && wayDp >= START_DP -> { phase = Phase.LIFTED; Event.LIFT }
            phase == Phase.LIFTED -> Event.MOVE
            else -> Event.NONE
        }

        /** The finger left the screen. */
        fun up(): Event {
            val was = phase
            phase = Phase.IDLE
            return when (was) { Phase.HELD -> Event.MENU; Phase.LIFTED -> Event.DROP; else -> Event.NONE }
        }

        /** A second finger, or Android took the touch away: nothing happens; the rest of the press stays quiet. */
        fun cancel(): Event {
            val was = phase
            phase = if (owns) Phase.OVER else Phase.IDLE
            return if (was == Phase.LIFTED) Event.BACK else Event.NONE
        }
    }
}
