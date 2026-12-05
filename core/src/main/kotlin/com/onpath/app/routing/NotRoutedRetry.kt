package com.onpath.app.routing

/**
 * How often a plan with legs that were not worked out (an engine failure, an unexpected error – [PlannedRoute.notWorkedOut],
 * route-not-ready rule 2) is tried again, the same in the app and the planner (captain 2026-12-04): once by itself as soon as
 * the router is free; failing again with the same legs, the plan shows the warning with the leg and only then offers
 * „Erneut versuchen“ – never a loop that keeps routing on a damaged file and drains the battery. One per plan screen.
 */
class NotRoutedRetry {
    enum class Step {
        /** Nothing to do: every leg worked out (or failed for a reason trying again does not change). */
        NONE,
        /** Route the plan once more by itself, when the router is free. */
        AGAIN,
        /** Tried by itself already: show the warning with „Erneut versuchen“; nothing runs until the user asks. */
        ASK,
    }

    private var legs: Set<Pair<GeoPoint, GeoPoint>> = emptySet()
    private var tries = 0

    /** After a plan run that left [failed] not worked out: what to do next. */
    @Synchronized fun after(failed: List<Pair<GeoPoint, GeoPoint>>): Step {
        if (failed.isEmpty()) { legs = emptySet(); tries = 0; return Step.NONE }
        val now = failed.toSet()
        if (now == legs) tries++ else { legs = now; tries = 1 }
        return if (tries <= 1) Step.AGAIN else Step.ASK
    }

    /** The user pressed „Erneut versuchen“: that run counts as the one more try – failing again, the warning comes back. */
    @Synchronized fun userAsked() { if (tries > 1) tries = 1 }
}
