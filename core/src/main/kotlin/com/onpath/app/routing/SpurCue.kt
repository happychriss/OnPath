package com.onpath.app.routing

import com.onpath.app.data.Geo
import com.onpath.app.navigation.JogRule
import kotlin.math.abs

/**
 * The hint at the junction where a there-and-back beside the way was cut out ([Planner]'s trimSpike; Meran, Pixel 7
 * 2026-12-27). BRouter's hint there belongs to the way back out of the side way ("sharp right"), but nobody rides that way
 * any more: one comes along the first leg, and from there the same turn is a left. The card, the vibration and the voice
 * said right at a left turn. Here the hint is made anew from the heading one comes on and the heading one goes on, with
 * the limits of [JogRule]; straight on = no hint. Pure.
 */
object SpurCue {
    /** Another way within this of a direction is the way in that direction (BRouter's angles are local, ours over some metres). */
    private const val SAME_WAY_DEG = 45.0

    /**
     * The fork as it is met now: [come] = the line up to the fork (its last point is the fork with the hint into the side way,
     * if any), [go] = the line from the fork on (its first point is the fork with the hint of the way back, if any).
     * Null = no heading to measure. A roundabout's hint stays as it is.
     */
    fun at(come: List<GeoPoint>, go: List<GeoPoint>): GeoPoint? {
        val into = come.last(); val back = go.first()
        if (into.turn == JunctionCue.ROUNDABOUT || back.turn == JunctionCue.ROUNDABOUT) return back
        val before = reach(come.asReversed()) ?: return null
        val after = reach(go) ?: return null
        val net = Geo.angleDiff(Geo.bearing(before, back), Geo.bearing(back, after)).toFloat()
        val cue = when {
            abs(net) <= JogRule.STRAIGHT_DEG -> null
            abs(net) > JogRule.SHARP_DEG -> if (net < 0) JunctionCue.SHARP_LEFT else JunctionCue.SHARP_RIGHT
            abs(net) >= JogRule.TURN_DEG -> if (net < 0) JunctionCue.LEFT else JunctionCue.RIGHT
            else -> if (net < 0) JunctionCue.SLIGHT_LEFT else JunctionCue.SLIGHT_RIGHT
        }
        val ways = shape(into, back, net)
        // the way itself bends a little and another one leaves farther to the same side: "slightly right" would name that one
        val told = cue.takeUnless { abs(net) < JogRule.TURN_DEG && ways?.others.orEmpty().any { farther(it.angle, net) } }
        return back.copy(turn = told, exit = 0, turnAngle = if (told == null) 0f else net, shape = ways)
    }

    /** [other] leaves to the same side as [net], farther round but too close to it to be told apart by a word. */
    private fun farther(other: Float, net: Float) =
        other * net > 0 && abs(other) > abs(net) && abs(other) - abs(net) <= JogRule.STRAIGHT_DEG

    /** The point [JogRule.ARM_M] along [line] from its first point, never past the next hint; null = no length at all. */
    private fun reach(line: List<GeoPoint>): GeoPoint? {
        var d = 0.0
        for (i in 1 until line.size) {
            val seg = Geo.distance(line[i - 1], line[i])
            if (d + seg >= JogRule.ARM_M) {
                val f = (JogRule.ARM_M - d) / seg
                return GeoPoint(line[i - 1].lat + (line[i].lat - line[i - 1].lat) * f, line[i - 1].lon + (line[i].lon - line[i - 1].lon) * f)
            }
            d += seg
            if (line[i].turn != null && d > 1.0) return line[i]
        }
        return line.last().takeIf { d > 0.0 }
    }

    /**
     * The ways at the fork as one meets them now, the side way among them: from the hint into the side way (its angles start at
     * the same heading), else from the way back's hint, turned round. Null = neither knows them.
     */
    private fun shape(into: GeoPoint, back: GeoPoint, net: Float): JunctionShape? {
        into.shape?.let { s ->
            val on = nearest(s.others, net)
            return JunctionShape(net, s.inPrio, back.shape?.outPrio ?: on?.prio ?: s.inPrio,
                s.others.filter { it !== on } + JunctionShape.Branch(s.angle, s.outPrio), s.against)
        }
        val s = back.shape ?: return null
        val d = net - s.angle
        fun turned(l: List<JunctionShape.Branch>) = l.map { it.copy(angle = wrap(it.angle + d)) }
        val others = turned(s.others); val against = turned(s.against)
        // the way one comes on: seen from the side way it is one of the others (a oneway towards the fork: one against us)
        val from = nearest(others, 180f) ?: nearest(against, 180f)
        return JunctionShape(net, from?.prio ?: s.outPrio, s.outPrio,
            others.filter { it !== from } + JunctionShape.Branch(wrap(180f + d), s.inPrio), against.filter { it !== from })
    }

    private fun nearest(ways: List<JunctionShape.Branch>, angle: Float) =
        ways.minByOrNull { abs(wrap(it.angle - angle)) }?.takeIf { abs(wrap(it.angle - angle)) <= SAME_WAY_DEG }

    private fun wrap(a: Float): Float = (((a + 540f) % 360f) + 360f) % 360f - 180f
}
