package com.onpath.app.routing

import com.onpath.app.data.Geo
import com.onpath.app.debug.Problems
import com.onpath.app.domain.PlanGap
import com.onpath.app.domain.PlanGaps

/**
 * What reaches a plan point the route does not reach (owner 2026-11-07, Pixel "Meran → Mutkopf": at Hike T1 the line
 * stopped 552 m short of ② and the sheet only said "kein Weg für Wandern"). The plan sheet's red line then says
 * "② erst ab T2 erreichbar" ([PlanGaps.reachText]); a tap shows [way] on the map. No switch button (owner: "Ohne
 * Knopf" – the level is changed with the activity button).
 *
 * [fix]: [Fix.Level] a higher T level (hike), [Fix.Bike] a rougher bike activity (Gravelbike, MTB / E-MTB), [Fix.OnFoot]
 * only on foot (a bike plan; the lowest T level that does), [Fix.None] nothing. [way]: the piece that reaches it, from
 * where the route stopped; with [Fix.None] the missing piece itself (the grey dashed line).
 *
 * Pure (SharedCoreRuleTest); blocking – the caller runs it off the main thread, after the plan route, and only when a
 * stop is not reached.
 */
data class PlanReach(val index: Int, val fix: Fix, val way: List<GeoPoint>) {
    sealed interface Fix {
        data class Level(val sac: Int) : Fix
        data class Bike(val activity: Activity) : Fix
        data class OnFoot(val sac: Int) : Fix
        data object None : Fix
    }

    companion object {
        /** All tries together may take this long (a few hundred metres: normally ~40 ms a try on the phone) – the route is shown after them; no try waits for the router. */
        const val SEARCH_TIMEOUT_MS = 5_000L

        /** The bike activities worth trying after [a], gentle to rough (same motor: E-bike → E-MTB). */
        fun rougher(a: Activity): List<Activity> = when (a) {
            Activity.BIKE_TOURING -> listOf(Activity.BIKE_TREKKING, Activity.MTB)
            Activity.EBIKE -> listOf(Activity.BIKE_TREKKING, Activity.EMTB)
            Activity.BIKE_TREKKING -> listOf(Activity.MTB)
            Activity.MTB, Activity.EMTB, Activity.HIKE -> emptyList()
        }

        /**
         * The easiest change that reaches [gap]'s point, for a plan routed with [activity] at T [sac]. Routes only the
         * missing piece – from where the route stopped ([PlanGap.routeEnd], on a way the plan's level allows, so every
         * rougher level allows it too) to the point: a hike tries T(sac+1)..T5; a bike its [rougher] activities, then
         * on foot T1..T5. Reached = the router matched the point within [PlanGaps.FAR_M]. Null: nothing to search (a
         * skipped stop – it lies on a way) or [cancelled] (the plan changed).
         *
         * A near gap (a named or pinned point 30–150 m beside the way, [PlanGaps.of]): every profile ends within FAR_M of it, most
         * on the very spot the route already has. Reached = within [WaypointSnap.ON_WAY_M]; nothing gets there → null, the sheet
         * says the missing metres ([PlanGaps.text]) – the route is right, „① nicht erreichbar“ / „nur mit Gravelbike“ was not
         * (a town's middle as the start, Play test 2026-12-13).
         *
         * Background work (rule 1, [RouterGate]; S10 field case 0.18.19: 7 tries × 5 s waited for a busy router, then
         * "② nicht erreichbar"): every try is [RouteLimits.background] with its own cancel, so it never waits for the router
         * and a user route takes the router from it at once. When it gives way, the remaining tries stop at once and it
         * throws [RoutingException.Kind.BUSY] – nothing is said about the point; the caller asks again when the router is free.
         *
         * „Nicht erreichbar“ (and „erst ab T3“) only when every easier try was answered (rule 2 there): a try that is not a real
         * "no way" ([RoutingException.isNoRoute] – the time limit, missing data, a failure) ends the search with null, as does
         * [SEARCH_TIMEOUT_MS]; the sheet says the missing metres. [now]: the clock in ms.
         */
        fun find(eng: RoutingEngine, gap: PlanGap, activity: Activity, sac: Int, cancel: RouteCancel? = null,
                 now: () -> Long = System::currentTimeMillis, cancelled: () -> Boolean = { cancel?.isCancelled == true }): PlanReach? {
            if (gap.skipped || cancelled()) return null
            val ask = listOf(gap.routeEnd, gap.point)
            val near = gap.distanceM < PlanGaps.FAR_M
            val reachedM = if (near) WaypointSnap.ON_WAY_M else PlanGaps.FAR_M
            var stopped = false
            val end = now() + SEARCH_TIMEOUT_MS
            fun reaching(a: Activity, level: Int): List<GeoPoint>? {
                if (stopped || cancelled()) { stopped = true; return null }
                val left = end - now()
                if (left <= 0) {
                    Problems.trace("routing", "Reach: out of time before ${a.name} T$level – nothing is said about point ${gap.index + 1}")
                    stopped = true; return null
                }
                // its own cancel: the gate cancels it to give way, never the user's plan run
                val own = RouteCancel()
                val r = try {
                    eng.route(ask, a, level, RouteLimits(left, own, background = true))
                } catch (e: RoutingException) {
                    if (cancelled()) { stopped = true; return null }
                    // giving way to the user (or the router busy): not "no way" – every remaining try stops, the caller asks again
                    if (e.kind == RoutingException.Kind.BUSY || own.isCancelled) throw RoutingException(RouterGate.busyText(), kind = RoutingException.Kind.BUSY)
                    if (!e.isNoRoute) {
                        Problems.info("routing", "Reach: ${a.name} T$level to point ${gap.index + 1} got no answer (${e.kind}) – nothing is said about the point")
                        stopped = true; return null
                    }
                    // expected: this level / activity has no way to the point
                    Problems.trace("routing", "Reach: ${a.name} T$level – no way to point ${gap.index + 1} (${e.kind})")
                    return null
                } catch (e: Exception) {
                    Problems.warn("routing", "Reach: ${a.name} T$level to point ${gap.index + 1} failed; nothing is said about the point", e)
                    stopped = true; return null
                }
                val at = r.matched.getOrNull(1) ?: r.points.lastOrNull() ?: return null
                return r.points.takeIf { Geo.distance(at, gap.point) < reachedM && it.size >= 2 }
            }
            val walk = activity == Activity.HIKE
            var fix: Fix = Fix.None
            var way: List<GeoPoint>? = null
            if (walk) {
                for (t in (sac + 1)..5) { way = reaching(Activity.HIKE, t); if (way != null) { fix = Fix.Level(t); break } }
            } else {
                for (b in rougher(activity)) { way = reaching(b, sac); if (way != null) { fix = Fix.Bike(b); break } }
                if (way == null) for (t in 1..5) { way = reaching(Activity.HIKE, t); if (way != null) { fix = Fix.OnFoot(t); break } }
            }
            if (stopped || (near && way == null)) return null
            return PlanReach(gap.index, fix, way ?: ask)
        }
    }
}
