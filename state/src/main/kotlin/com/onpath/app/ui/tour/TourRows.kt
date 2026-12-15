package com.onpath.app.ui.tour

import com.onpath.app.data.Tour
import com.onpath.app.data.TourPlan
import com.onpath.app.rides.RideStore

/**
 * What the tour pieces write into the tour database (blocking, may throw – called only inside `withContext(io)` / a launch
 * on `io`). It holds the writes of the activity check (`updateActivity`), the tour's end (`updateStats`,
 * `setDeleted`, the ride store) and the plan copy (`setTourPlan`, …). The app implements it over `TourDb`
 * with named arguments (pinned in `TourWiringTest`); tests implement it over the JDBC tables (`JdbcTours`).
 */
interface TourRows {
    /** The tour still marked as recording (a restart mid-tour; the start-up check), null = none. */
    fun findActiveRecording(): Tour?

    /** The activity switched during a recording: stored on the tour row (activity name, T level). */
    fun updateActivity(id: Long, activity: String, sac: Int)

    /** An interrupted tour's stats and state ("done"): the rows changed (0 = the tour row is gone). */
    fun updateStats(id: Long, distance: Double, ascent: Double, descent: Double, duration: Double, state: String): Int

    /** A tour into the recycle bin ([deletedMs]) or back (null); false when the tour is gone. */
    fun setDeleted(id: Long, deletedMs: Long?): Boolean

    /** The plan a recorded tour followed: the newest version replaces the one before (throws on failure; the caller reports it). */
    fun setTourPlan(id: Long, plan: TourPlan)

    /** The rides' store ([com.onpath.app.rides.RideApply] reads and writes the tour's rides through it). */
    fun rides(): RideStore
}
