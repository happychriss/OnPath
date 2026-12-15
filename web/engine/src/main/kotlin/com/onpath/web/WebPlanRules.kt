@file:JvmName("WebApiKt") // one facade with WebApi.kt: the page's exports stay top-level names of the module
@file:JvmMultifileClass
package com.onpath.web

import com.onpath.app.routing.Activity
import com.onpath.app.routing.PlanResult
import com.onpath.app.routing.LongRoute
import com.onpath.app.domain.PlanStatus
import com.onpath.strings.*
import org.teavm.jso.JSExport

/**
 * The app's plan rules the page asks before it routes (docs/design/web-planner.md): the long-route question
 * ([LongRoute], AppViewModel.recalc / answerLongRoute) and what Cancel does ([PlanStatus.onCancel]).
 */
object WebPlanRules {
    /**
     * Owner: a plan far beyond a day (a point in another country by mistake) is asked about first – nothing is routed
     * or loaded until the answer. `{"ask":false}` or the question with the app's texts (TourBar.LongRouteDialog).
     * Never in a multi-day tour ([multiDay], owner 2026-11-18: it asked on every point of München–Venedig) – a long
     * route is what it is for, and its day rows show a long day in orange.
     */
    fun longRoute(points: String, activity: String, multiDay: Boolean = false): String {
        val pts = Engine.parsePoints(points)
        val act = Activity.valueOf(activity)
        if (multiDay || !LongRoute.needsAsk(pts, act)) return "{\"ask\":false}"
        return "{\"ask\":true" + longAsk(LongRoute.estimateS(pts, act), act) + "}"
    }

    /**
     * The long-plan question's fields for an estimate of [s] seconds (the app's LongRouteDialog: title, text, buttons, and the
     * not-routed line after its Cancel): `,"seconds":…,"title":…,…` – to be put into a JSON object.
     */
    fun longAsk(s: Double, act: Activity): String {
        return ",\"seconds\":" + Engine.num(s, 0) +
            ",\"title\":" + Engine.str(Txt.s(Res.string.nav_long_route_title)) +
            ",\"text\":" + Engine.str(LongRoute.text(s, act)) +
            // no „Trotzdem planen“ in the planner (owner 2026-11-28): „Berechnen“
            ",\"plan\":" + Engine.str(Txt.s(Res.string.plan_calculate)) +
            ",\"cancel\":" + Engine.str(Txt.s(Res.string.common_cancel)) +
            ",\"notRouted\":" + Engine.str(PlanStatus.notRoutedText(com.onpath.app.domain.NotRouted.LONG)) +
            ",\"again\":" + Engine.str(Txt.s(Res.string.plan_calculate)) // not the app's „Trotzdem planen“ (PlanStatus.kt:87, owner 2026-11-28)
    }

    /**
     * The browser's long-leg question, the app's LongRouteDialog (owner 2026-11-28: app and planner alike): title + text of
     * the slowest leg still to route ("Lange Strecke: etwa 3–6 Minuten", "Hilden → München, 475 km am Stück."), buttons
     * „Abbrechen“ ([cancel]: the points stay without a route) · „Berechnen“ ([plan]) – no „Zwischenziel“ sentence or
     * button. A leg beyond the browser's memory ([beyond]): only „OK“ ([cancel]), which takes the point back; the page says
     * it in its own words (no "plan in the browser" – it is the browser). The not-routed line after „Abbrechen“ offers
     * „Berechnen“, which asks again (never a blind yes). [names]: plan index → name.
     */
    fun longLeg(ask: com.onpath.app.routing.LongAsk, names: Map<Int, String>): String {
        fun name(i: Int) = names[i]?.takeIf { it.isNotBlank() }
        val km = Engine.num(ask.km, 0)
        val head = ",\"leg\":" + ask.leg + ",\"km\":" + km + ",\"beyond\":" + ask.beyond +
            ",\"cancel\":" + Engine.str(Txt.s(if (ask.beyond) Res.string.common_ok else Res.string.common_cancel)) +
            ",\"notRouted\":" + Engine.str(PlanStatus.notRoutedText(com.onpath.app.domain.NotRouted.LONG)) +
            ",\"again\":" + Engine.str(Txt.s(Res.string.plan_calculate)) +
            // one source for app and planner (owner 2026-11-28 11:09): RouteCost.askTitle / askText, also beyond the memory
            ",\"title\":" + Engine.str(com.onpath.app.routing.RouteCost.askTitle(ask)) +
            ",\"text\":" + Engine.str(com.onpath.app.routing.RouteCost.askText(ask, name(ask.leg), name(ask.leg + 1), stopHint = false))
        if (ask.beyond) return head
        return head + ",\"seconds\":" + Engine.num(ask.estimateS, 0) +
            ",\"words\":" + Engine.str(com.onpath.app.routing.RouteCost.words(ask.estimateS)) +
            ",\"plan\":" + Engine.str(Txt.s(Res.string.plan_calculate))
    }

    /**
     * Plan points the route does not reach (the app's [com.onpath.app.domain.PlanGaps], worked out in [PlanResult.gaps]: a
     * summit above the T level, a point off any path – the router stops at the nearest allowed way – or a stop it skips
     * although it lies on a way, Bug 01): the sheet's red line, combined with a failed leg like PlanPanel does (one line,
     * "+N more"), and the grey dashed pieces. [names] = index → name. JSON {text, gaps}.
     */
    fun gapsJson(res: PlanResult, names: Map<Int, String>, reach: com.onpath.app.routing.PlanReach? = null,
                 detours: List<com.onpath.app.routing.PlanDetour> = emptyList()): String {
        val gaps = res.gaps
        // what reaches the first gap's point (PlanReach, owner 2026-11-07) says it instead of the missing metres – with the
        // detour the level costs when the check found one ("Umweg 17,4 km notwendig, ② erst ab Wandern T2 erreichbar")
        val reachText = com.onpath.app.domain.PlanGaps.reachText(gaps, reach, detours)
        val gapText = com.onpath.app.domain.PlanGaps.text(gaps, res.activity) { names[it]?.takeIf { n -> n.isNotBlank() } }
        // no gap: a point the T level sends on a long detour ("② macht 4,2 km Umweg"); never beside a failed leg
        val detourText = if (gaps.isEmpty() && res.route.error == null) com.onpath.app.domain.PlanGaps.detourText(detours) else null
        // the first of: a detour, the reach line as it is (the app's planGapText), the missing metres – then the failed legs
        // in it (captain 2026-12-11, B): the goal named when the last leg has no way, the router's sentence never lost
        val lastLeg = res.route.legs.lastOrNull()
        val goalNoWay = lastLeg?.noWay == true
        val text = com.onpath.app.domain.PlanGaps.withFailedLegs(detourText ?: reachText ?: gapText, gaps,
            res.points.lastIndex, goalNoWay, res.route.error)
        // the way that reaches it (a tap shows it like a steep section: amber on the map, fitted); only the goal without a
        // way: the stretch without one
        val way = if (detourText != null) detours.first().way // the drawn route around the point (the app's detourWay)
            else reach?.takeIf { reachText != null }?.way?.let { w -> w + gaps.first().point }
            ?: lastLeg?.takeIf { goalNoWay && gaps.isEmpty() }?.points
        return "{\"text\":" + (text?.let { Engine.str(it) } ?: "null") + ",\"way\":" +
            (way?.joinToString(",", "[", "]") { "[" + Engine.num(it.lat, 6) + "," + Engine.num(it.lon, 6) + "]" } ?: "null") +
            ",\"gaps\":" + gaps.joinToString(",", "[", "]") { g ->
            val (at, zoom) = com.onpath.app.domain.PlanGaps.showTarget(g)
            "{\"index\":" + g.index + ",\"point\":[" + Engine.num(g.point.lat, 6) + "," + Engine.num(g.point.lon, 6) + "],\"end\":[" +
                Engine.num(g.routeEnd.lat, 6) + "," + Engine.num(g.routeEnd.lon, 6) + "],\"show\":[" + Engine.num(at.lat, 6) + "," +
                Engine.num(at.lon, 6) + "," + Engine.num(zoom, 1) + "]}"
        } + "}"
    }
}

// ---- exports for the page (TeaVM; the module's names, see WebApi.kt) ----
// plan rules before routing
@JSExport fun longRoute(points: String, activity: String, multiDay: Boolean): String = WebPlanRules.longRoute(points, activity, multiDay)
