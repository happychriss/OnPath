package com.onpath.app.plansync

import com.onpath.app.sync.SyncRound

/**
 * Sync while the app stays open (owner 2026-10-30: "fully automatic, like WhatsApp Web"): a route saved in the browser
 * arrives without leaving the app. Pure rule, the clock comes from outside (`AppViewModel` drives it).
 *
 * - **When:** the app is on screen and paired; while a tour records only on My routes and Browser sync ([everyMs]). The app
 *   in the background polls nothing.
 * - **How often:** on My routes and Settings → Browser sync every [BASE_MS] (15 s, owner 2026-11-13: "a minute is blöd"
 *   when a tour is saved in the browser while My routes is open), on every other screen, the Plan map too, every [OTHER_MS]
 *   (30 s, Chriss 2026-12-13: the browser said for minutes that a tour is not on the phone yet; until then nothing there)
 *   after the last pass (any pass counts: after a change, back in the app …). A pass that finds nothing is one request: 4 a
 *   minute per phone at most. The server's busy back-off ([PlanSync] quiet time) wins over every trigger.
 * - **Back-off:** a pass that did not reach the server (offline, refused, files not written) doubles the interval up to
 *   [MAX_MS]; a pass that reached it resets it ([passEnded]).
 * - One pass at a time: the driver skips while a pass runs or waits ([com.onpath.app.plansync.PlanSync.busy]).
 * - **Right away on open** (owner 2026-10-30, "can it pull when My routes is opened?"): My routes opens, its Planned tab
 *   is chosen or Settings → Browser sync opens ([opened]) → a pass at once ([openDue]) – not if one ran, runs or waits
 *   within [OPEN_DEBOUNCE_MS]; during a tour too (Chriss 2026-12-13). The poll then counts from there.
 * - **Pull to refresh** / the browser row's ⟳ on My routes → Planned (owner 2026-11-13, Chriss 2026-12-06; only when
 *   paired): a pass at once ([pullStarts]), the spinner until it ends; while the server asked for quiet nothing is asked,
 *   the spinner stops. During a tour it runs too ([PassGate.Step.HALF]).
 * - **During a recording** (Chriss 2026-12-06, 2026-12-13 „solange meine Touren geöffnet ist, kann es ja ruhig … checken“):
 *   the ⟳ / pull, the phone's own changes, and My routes / Browser sync while they are open – at once and every [BASE_MS];
 *   on every other screen and in the pocket nothing (battery). The tour's end runs the full pass.
 */
class SyncPoll(private val baseMs: Long = BASE_MS, private val maxMs: Long = MAX_MS) {
    /** Passes in a row that did not reach the server: each doubles the interval ([intervalMs]). */
    private var failed = 0

    /** The current interval (ms) on a screen polled every [every] ms: doubled after each failed pass up to [maxMs]. */
    fun intervalMs(every: Long = baseMs): Long = (every shl failed).coerceAtMost(maxMs)

    /** When the last pass was asked for or ended (ms; 0 = none yet – the first poll is due at once). */
    private var lastMs = 0L

    /** A pass was asked for at [nowMs] (by the poll or another trigger): the next poll counts from here. */
    fun requested(nowMs: Long) { lastMs = nowMs }

    /** A pass ended at [nowMs]; [ok] = reached the server (true), did not (false), nothing ran (null: no change). */
    fun passEnded(nowMs: Long, ok: Boolean?) {
        if (ok == null) return
        lastMs = nowMs
        failed = if (ok) 0 else (failed + 1).coerceAtMost(MAX_DOUBLINGS)
    }

    /** How long until the next poll on a screen polled every [every] ms (0 = due now). */
    fun waitMs(nowMs: Long, every: Long = baseMs): Long = intervalMs(every).let { (lastMs + it - nowMs).coerceIn(0, it) }

    /**
     * A screen where routes matter was just opened ([opened]): pass at once? Paired, no pass running or
     * waiting ([busy]) and none asked for / ended within [OPEN_DEBOUNCE_MS].
     */
    fun openDue(nowMs: Long, paired: Boolean, busy: Boolean): Boolean =
        paired && !busy && (lastMs == 0L || nowMs - lastMs >= OPEN_DEBOUNCE_MS)

    /** What is shown, for the pass on open ([opened]). */
    enum class Shown { OTHER, ROUTES_PLANNED, ROUTES_DONE, SYNC_PAGE }

    companion object {
        const val BASE_MS = 15_000L
        /** On every screen but My routes / Browser sync (Chriss 2026-12-13). */
        const val OTHER_MS = 30_000L
        const val MAX_MS = 10 * 60_000L
        /** 15 s doubled so often is over [MAX_MS]. */
        private const val MAX_DOUBLINGS = 6
        /** A pass runs or waits when the poll is due: look again after this. */
        const val BUSY_RECHECK_MS = 5_000L
        /** No pass on open when one ran or was asked for this recently. */
        const val OPEN_DEBOUNCE_MS = 10_000L

        /** What is shown: Settings over My routes; app not on screen = [Shown.OTHER]. */
        fun shown(visible: Boolean, routesOpen: Boolean, plannedTab: Boolean, settingsOpen: Boolean, syncPage: Boolean): Shown = when {
            !visible -> Shown.OTHER
            settingsOpen -> if (syncPage) Shown.SYNC_PAGE else Shown.OTHER
            routesOpen -> if (plannedTab) Shown.ROUTES_PLANNED else Shown.ROUTES_DONE
            else -> Shown.OTHER
        }

        /**
         * [before] → [now]: the reason for a pass right away, or null. My routes opened (either tab), its Planned tab
         * chosen, Settings → Browser sync opened; not for Planned → Done or leaving.
         */
        fun opened(before: Shown, now: Shown): String? = when {
            now == before -> null
            now == Shown.SYNC_PAGE -> "browser sync opened"
            now == Shown.ROUTES_PLANNED && before == Shown.ROUTES_DONE -> "planned tab"
            (now == Shown.ROUTES_PLANNED || now == Shown.ROUTES_DONE) && before != Shown.ROUTES_PLANNED -> "my routes opened"
            else -> null
        }

        /**
         * Pull to refresh / the ⟳ on My routes → Planned: ask for a pass now (true – the spinner shows until it ends) or
         * not (false – the spinner stops at once): never unpaired (no gesture then) or while the server asked for quiet
         * ([PlanSync.quiet] – its back-off wins). During a tour yes (Chriss 2026-12-06).
         */
        fun pullStarts(paired: Boolean, quiet: Boolean): Boolean = paired && !quiet

        /**
         * How often to poll (ms), 0 = not at all: not on screen, not paired, or a tour records and no [routesScreen]
         * ([Companion.routesScreen] – the quicker one) is open.
         */
        fun everyMs(visible: Boolean, paired: Boolean, recording: Boolean, routesScreen: Boolean): Long =
            if (!visible || !paired || (recording && !routesScreen)) 0 else if (routesScreen) BASE_MS else OTHER_MS

        /**
         * The screen shown is one where routes matter: with Settings open only its Browser sync page; else My routes
         * (not the Plan map: [OTHER_MS] there).
         */
        fun routesScreen(routesOpen: Boolean, settingsOpen: Boolean, syncPage: Boolean): Boolean =
            if (settingsOpen) syncPage else routesOpen

        /** What a pass's report means for the back-off: reached the server (true), did not (false), nothing ran (null). */
        fun ok(r: SyncReport): Boolean? = when {
            r.error -> false
            r.result == null -> null
            else -> when (r.result.outcome) {
                is SyncRound.Outcome.Done, SyncRound.Outcome.Ended -> true
                SyncRound.Outcome.Offline, is SyncRound.Outcome.Refused -> false
                null -> null
            }
        }
    }
}
