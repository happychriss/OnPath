package com.onpath.app.routing

import com.onpath.strings.*
import com.onpath.app.time.Clocks

/**
 * Rule 1 of "the route is not ready" (docs/team/items/2026-12-04-route-not-ready.md): **the user goes first at the router.**
 * One router serves two kinds of work. A request the user waits for (the open plan, a day opened, re-routing on a tour, a
 * hold, the activity check – every request without [RouteLimits.background]) takes the router at once: it cancels the
 * background work that is running ([RouteLimits.cancel]) and waits only for that search to stop. Background work (trips
 * from the browser, the reach probe) never waits for the router: a background request while a user request runs, or
 * while the router is busy, gives way at once – its cancel fires and it ends with [RoutingException.Kind.BUSY] – and is
 * started again by its owner when the router is [free].
 *
 * Field case (S10, 0.18.19): the background routing of an 877-km trip held the router's lock; the user's route waited
 * ~23 s and the reach probe tried 7 profiles × 5 s, all BUSY, then said "② nicht erreichbar".
 *
 * One gate per router ([shared] for the app's one BRouter); the engine runs every request through [run] with its own
 * lock. Thread-safe.
 */
class RouterGate(private val now: () -> Long = { Clocks.nowMs() }) {
    private var users = 0
    private var lastUserEnd = Long.MIN_VALUE / 2
    private val running = LinkedHashSet<RouteCancel>()

    /**
     * Background work may start: no user request runs and none ended within [QUIET_MS] (a plan run asks leg by leg – the
     * short pause between two legs is no room for background work).
     */
    val free: Boolean get() = synchronized(this) { users == 0 && now() - lastUserEnd >= QUIET_MS }

    /**
     * One request: [lock] takes the engine's lock (null = wait as long as it takes, else at most that many ms; false = not
     * taken), [unlock] gives it back, [work] runs while it is held. A user request first cancels the running background
     * work; a background request ([RouteLimits.background]) tries the lock once without waiting.
     */
    fun <T> run(limits: RouteLimits?, lock: (Long?) -> Boolean, unlock: () -> Unit, work: () -> T): T =
        if (limits?.background == true) background(limits, lock, unlock, work) else user(limits, lock, unlock, work)

    private fun <T> user(limits: RouteLimits?, lock: (Long?) -> Boolean, unlock: () -> Unit, work: () -> T): T {
        val giveWay = synchronized(this) { users++; running.toList() }
        try {
            giveWay.forEach { it.cancel() } // RouteCancel.cancel reports a failing hook itself
            if (!lock(limits?.timeoutMs)) throw RoutingException(busyText(), timedOut = true)
            try { return work() } finally { unlock() }
        } finally {
            synchronized(this) { users--; lastUserEnd = now() }
        }
    }

    private fun <T> background(limits: RouteLimits, lock: (Long?) -> Boolean, unlock: () -> Unit, work: () -> T): T {
        val cancel = limits.cancel
        val admitted = synchronized(this) { (users == 0).also { if (it && cancel != null) running += cancel } }
        if (!admitted) throw gaveWay(cancel)
        try {
            if (!lock(0L)) throw gaveWay(cancel)
            try {
                // a user request came between the admission and the lock: it already cancelled this one
                if (cancel?.isCancelled == true) throw gaveWay(cancel)
                return work()
            } finally { unlock() }
        } finally {
            if (cancel != null) synchronized(this) { running -= cancel }
        }
    }

    private fun gaveWay(cancel: RouteCancel?): RoutingException {
        cancel?.cancel() // the owner's planner stops as for a cancel: finished legs stay in its leg cache, nothing straight
        return RoutingException(busyText(), kind = RoutingException.Kind.BUSY)
    }

    companion object {
        /** After the last user request, the router counts as [free] only after this long. */
        const val QUIET_MS = 2_000L

        /** "The router is busy" in the user's language (the text [RoutingException.Kind.of] reads as BUSY). */
        fun busyText(): String = Txt.s(Res.string.plan_err_busy)

        /** The app's one BRouter (one search at a time in the process: planning in the app, re-routing in the service). */
        val shared = RouterGate()
    }
}

/**
 * This engine for background work (rule 1, [RouterGate]): every request is marked [RouteLimits.background] – it never waits
 * for the router and gives way to the user. A request without limits gets [BACKGROUND_LIMIT_MS] and no cancel.
 */
fun RoutingEngine.inBackground(): RoutingEngine {
    val inner = this
    return object : RoutingEngine {
        override fun route(waypoints: List<GeoPoint>, activity: Activity, sacLimit: Int): RouteResult =
            inner.route(waypoints, activity, sacLimit, RouteLimits(BACKGROUND_LIMIT_MS, background = true))
        override fun route(waypoints: List<GeoPoint>, activity: Activity, sacLimit: Int, limits: RouteLimits): RouteResult =
            inner.route(waypoints, activity, sacLimit, limits.copy(background = true))
        override fun lastLockWaitMs(): Long = inner.lastLockWaitMs()
    }
}

/** [inBackground]'s time limit for a request that came without one. */
const val BACKGROUND_LIMIT_MS = 120_000L
