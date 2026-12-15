package com.onpath.app.ui

// The multi-day screen model of the plan sheet. Since MD-1 the plan sheet shows no whole-trip overview, only the
// followed day's head.

/**
 * A followed day's head line in the plan sheet (MD-2 / MD-4 / MD-12): „Tag 4 von 6“ (plain information – no „‹ Alle Tage“ on the
 * phone, owner), and [leavesTrip]: the day leaves its trip (start / goal, activity or T level changed) – the
 * line saying why before saving.
 */
data class DayHeadUi(val label: String, val leavesTrip: Boolean = false,
                     /** The line that says why it leaves the trip (MD-4 start / goal, MD-12 activity / T level); null = MD-4's. */
                     val leaveNote: String? = null)
