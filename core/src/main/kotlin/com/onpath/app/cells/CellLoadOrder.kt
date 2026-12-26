package com.onpath.app.cells

/**
 * The load order of map areas in [MapCells] (owner „Alle Tage, mit Vorrang“) – who is sent to the server
 * first, downloaded first and joined into the map without waiting for a batch:
 *
 * 0. the own position and the points the user waits at (POINT / NEAR, the own-point rule);
 * 1. the open plan – its route's corridor, the open day of a trip, the areas the loading window waits for;
 * 2. region packages (small: the region view of those);
 * 3. the trip's other days in [MapCells.prefer]'s order (open day, the days after it, then day 1 on – [TourCorridor.inDayOrder]);
 * 4. other tours' corridors (saved and browser tours);
 * 5. refreshes / updates of areas already on the phone.
 *
 * Nothing is dropped by it (MD-11): it only orders. Ties: own point first, then the reason, then the asking time.
 * Ranks 0 and 1 are "urgent": once downloaded they are joined as soon as no other urgent area (or region package) is about to
 * download, and a join of only background areas waits – at most [URGENT_HOLD_BATCHES] batch windows – while an urgent area is on
 * its way, so the urgent one goes into that generation instead of waiting behind it (field, Pixel 7: the own area
 * waited 113 s behind a 146-area join of a 33-day trip). A running join is never interrupted (it rewrites the whole store).
 */
internal object CellLoadOrder {
    const val URGENT_HOLD_BATCHES = 3
    /** The rest must need at least this much longer, else everything comes in one join. */
    const val OWN_FIRST_MIN_MS = 3_000L
    /** Pace of a join before one was measured on this phone. */
    const val JOIN_BPS = 20_000_000.0
    /** Java's step for Android's THREAD_PRIORITY_BACKGROUND (nice 10). */
    const val BEHIND_PRIORITY = Thread.NORM_PRIORITY - 1
    /** Less is too short to tell a pace from. */
    private const val PACE_MIN_BYTES = 1_000L

    /** [plan] = the open plan's own corridor (without the trip's other days), [trip] = the trip's areas, [waiting] = the window's. */
    fun rank(id: CellId, reason: CellReason, ownPoint: Boolean, waiting: Set<CellId>, plan: Set<CellId>, trip: Set<CellId>): Int = when {
        ownPoint || reason == CellReason.POINT || reason == CellReason.NEAR -> 0
        reason == CellReason.CORRIDOR && (id in waiting || id in plan) -> 1
        reason == CellReason.PACKAGE -> 2
        reason == CellReason.CORRIDOR && id in trip -> 3
        reason == CellReason.CORRIDOR -> 4
        else -> 5
    }

    /**
     * The user's own new area is downloaded: does it go on the map now, before its neighbours and region packages (owner
     * 2026-12-25)? Yes when these [restBytes] at the measured [loadBps] take longer than the join it costs more (the whole
     * store, [storeBytes] at [joinBps]) and longer than [minMs]. No measured pace: no, they come together.
     */
    fun ownFirst(restBytes: Long, loadBps: Double?, storeBytes: Long, joinBps: Double, minMs: Long): Boolean {
        val restMs = restBytes * 1000.0 / (loadBps ?: return false)
        return restBytes > 0 && restMs >= minMs && restMs > storeBytes * 1000.0 / joinBps
    }

    /**
     * The own area is on the map and the user looks at it: the join of what comes [behind] it (it rewrites the whole store for seconds)
     * leaves the processor to the map being drawn. On a slow device it ran for 35 s beside a flight, whose first frames never came
     * (GitHub run 51878283189). The thread goes back to its pool as it was.
     */
    inline fun behindTheMap(behind: Boolean, work: () -> Unit) {
        if (!behind) return work()
        val thread = Thread.currentThread(); val before = thread.priority
        thread.priority = BEHIND_PRIORITY
        try { work() } finally { thread.priority = before }
    }

    /** Bytes per second, null when it was too little to tell. */
    fun bps(bytes: Long, ms: Long): Double? = if (bytes < PACE_MIN_BYTES || ms <= 0) null else bytes * 1000.0 / ms

    /** An area on its way to the phone: sent, building, ready on the server or downloading (not held by a server limit). */
    fun onWay(s: CellState) = s == CellState.Requested || s is CellState.Building || s is CellState.Downloading || (s is CellState.Queued && s.wait == null)
}
