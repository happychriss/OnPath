package com.onpath.app.domain

import com.onpath.app.data.Format
import com.onpath.app.data.Geo
import com.onpath.app.routing.PlannedRoute
import com.onpath.strings.Res
import com.onpath.strings.Txt
import com.onpath.strings.plan_leg_direct
import com.onpath.strings.plan_leg_direct_height

/**
 * The red line for legs taken as a direct line ([com.onpath.app.routing.PlannedLeg.direct]: under Planner.MINI_LEG_M, no way from
 * the router – Chriss 2026-12-05 „nicht heimlich“, „auch auf höhenmeter achten“): „Punkt 2 → 3: kein Weg gefunden, 11 m direkte
 * Linie[, 12 m Höhenunterschied]. Bitte prüfen.“ The same in the app (the plan sheet's red line) and the planner (its #notice).
 * Several such legs: the first, „(+N weitere)“ as for the gaps.
 */
object DirectLegs {
    /**
     * From this height difference between the leg's ends (m) the sentence names it. Below: the elevation data's own noise on a few
     * metres (the router's 1-arcsecond heights, the neighbouring legs' ends a few metres apart) – a 2 m step is no cliff and no reason
     * to check; 3 m on under 20 m is a slope of 15 % or more.
     */
    const val HEIGHT_MIN_M = 3.0

    fun text(route: PlannedRoute?): String? {
        val r = route ?: return null
        val idx = r.legs.indices.filter { r.legs[it].direct }
        if (idx.isEmpty()) return null
        val visible = idx.map { i -> r.legVisible.getOrNull(i) ?: i }.distinct()
        val i = idx.first()
        val leg = r.legs[i]
        val v = visible.first()
        val metres = Format.distance(Geo.length(leg.points).coerceAtLeast(1.0))
        val a = leg.points.first().ele; val b = leg.points.last().ele
        val height = if (a != null && b != null) kotlin.math.abs(b - a) else null
        val line = if (height != null && height >= HEIGHT_MIN_M) Txt.s(Res.string.plan_leg_direct_height, v + 1, v + 2, metres, Format.distance(height))
            else Txt.s(Res.string.plan_leg_direct, v + 1, v + 2, metres)
        return if (visible.size > 1) PlanGaps.withMore(line, visible.size - 1) else line
    }
}
