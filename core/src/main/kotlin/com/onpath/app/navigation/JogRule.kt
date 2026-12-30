package com.onpath.app.navigation

import com.onpath.app.data.Geo
import com.onpath.app.map.TurnArrow
import com.onpath.app.routing.GeoPoint
import com.onpath.app.routing.JunctionCue
import kotlin.math.abs

/**
 * Close turns are one manoeuvre (owner, Hilden demo tour: "keine einzige Angabe passte"). Pure, shared with
 * the web planner, unit-tested (`JogRuleTest`).
 *
 * BRouter gives a hint at every junction. Where the route steps sideways – onto a pedestrian crossing and off it again,
 * from the sidewalk onto the street, round an offset crossroads – that is two hints a few metres apart: "right" onto
 * Benrather Straße and 8 m later "left" onto the crossing into the park. A person says "straight on across the road".
 *
 * - Two hints in a row, closer than [BIKE_M] (on foot [HIKE_M]), turning opposite ways (one left, one right) are one
 *   sideways step. On the bike only across a crossing / footway piece: along a street between the turns the step is
 *   [HIKE_M] (owner, Hilden: 19 m along a road are two turns, [reachOf]). Its turn is the heading before
 *   the first hint to the heading after the second, each measured over [ARM_M] but never across the neighbouring hint
 *   (Hilden: the bend of Poststraße 18 m before the crossing).
 * - Within [STRAIGHT_DEG] of straight on: neither is worth a cue (no vibration, no voice).
 * - Else the step is one cue: the hint turning the step's way; the other is quiet (an offset crossroads, "left").
 * - A hook ([unhook]): two hints within [HOOK_M] where the route goes over to the path beside it and doubles back there.
 *   One turn, the way it ends in ("right"), not "left, then turn around".
 * - A small offset with one hint only ([offsets]): the cue stays, its word is "slightly left / right", as the arrow on the
 *   map ([TurnArrow]) shows it.
 * - A roundabout is never part of a step (its own cue). Two turns the same way stay as they are ([JunctionCues] merges
 *   close cues).
 *
 * [needed] = [CueRule.needed] per hint, then this rule – the one answer for the vibration ([JunctionCues]), the voice
 * ([VoiceGuide]) and the trace of a followed line.
 */
object JogRule {
    const val BIKE_M = 20.0
    const val HIKE_M = 12.0
    const val ARM_M = 15.0
    const val STRAIGHT_DEG = 30.0
    /** Bike: the router's class from which the piece between two turns is a street (CueRule.bikeKind: ≤ 4 path / footway). */
    const val STREET_PRIO = 5

    /** Per hint of [line] after [approach] (points with a turn, in line order): worth a cue. [hike] = the on-foot rules. */
    fun needed(line: List<GeoPoint>, hike: Boolean): BooleanArray {
        val l = approach(line, hike)
        val cum = if (l.size >= 2) Geo.cumulative(l) else DoubleArray(l.size)
        return needed(l, cum, l.indices.filter { l[it].turn != null }, hike)
    }

    /** Bike / on foot: the heading one comes on is measured over this far before a junction ([approach]). */
    const val APPROACH_BIKE_M = 30.0
    const val APPROACH_HIKE_M = 20.0
    /** A turn grown by [approach] to at least this is a plain turn (BRouter: 45° … 135°), above [SHARP_DEG] sharp. */
    const val TURN_DEG = 45.0
    const val SHARP_DEG = 135.0

    /**
     * The radius rule, first half (owner, replay of tour 63 at Ellerstraße: no word at a corner of ~115°):
     * BRouter measures a junction's angle against the last few metres one comes on. Where a corner is drawn as a curve
     * of short pieces, the junction sits at its end and BRouter sees only the last 43° – "slight left, clearly the
     * straightest way", no cue. Here the heading one comes on is measured over [APPROACH_HIKE_M] (bike
     * [APPROACH_BIKE_M]) before the junction, never across the hint before it, and the junction's angles (the route's
     * and the other ways', all relative to that heading) turned by the difference – only when that makes the route's
     * turn larger the same way (a turn is never made smaller or quiet here; close opposite turns: [needed]). A turn grown
     * past [TURN_DEG] becomes "left" / "right" (past [SHARP_DEG] "sharp"). Returns [given] with the hints corrected,
     * hooks first ([unhook]).
     */
    fun approach(given: List<GeoPoint>, hike: Boolean): List<GeoPoint> {
        if (given.size < 3 || given.none { it.turn != null }) return given
        val line = unhook(given)
        val cum = Geo.cumulative(line)
        val reach = if (hike) APPROACH_HIKE_M else APPROACH_BIKE_M
        val out = line.toMutableList()
        var prevHint = Double.NEGATIVE_INFINITY
        for (i in line.indices) {
            val p = line[i]
            val cue = p.turn ?: continue
            val c = cum[i]
            val gap = c - prevHint
            prevHint = c
            if (i == 0 || cue == JunctionCue.ROUNDABOUT || cue == JunctionCue.U_TURN_LEFT || cue == JunctionCue.U_TURN_RIGHT || BendCue.isBend(p)) continue
            val arm = minOf(reach, gap * 0.9)
            if (arm < 5.0 || cum[i] - cum[i - 1] >= arm) continue   // the last piece is the approach itself
            val a = angleOf(p).toDouble()
            if (a == 0.0) continue
            val delta = Geo.angleDiff(Geo.bearing(at(line, cum, c - arm), p), Geo.bearing(line[i - 1], p))
            val grown = a + delta
            if (Math.signum(grown) != Math.signum(a) || abs(grown) <= abs(a) + 1.0) continue
            val g = grown.coerceIn(-SHARP_DEG - 20.0, SHARP_DEG + 20.0).toFloat()
            val left = g < 0
            val newCue = when {
                abs(g) > SHARP_DEG -> if (left) JunctionCue.SHARP_LEFT else JunctionCue.SHARP_RIGHT
                abs(g) >= TURN_DEG -> if (left) JunctionCue.LEFT else JunctionCue.RIGHT
                else -> cue
            }
            val d = (g - a).toFloat()
            out[i] = p.copy(turn = newCue, turnAngle = g, shape = p.shape?.let { s ->
                s.copy(angle = g, others = s.others.map { it.copy(angle = wrap(it.angle + d)) }, against = s.against.map { it.copy(angle = wrap(it.angle + d)) })
            })
        }
        return offsets(out, cum)
    }

    /** An offset is measured over at least this far on each side ([offsets]); less (a hint close by, the line's end) = left as it is. */
    private const val OFFSET_MIN_M = 10.0
    /** The kink at the junction itself is seen this close to it. */
    private const val KINK_M = 2.0

    /**
     * A small offset in the way (Pixel 7, 2026-12-27: the card said "left", the arrow on the map looked nearly straight on):
     * the way kinks a few metres before or after the junction the other way, without a hint of its own, so the "left" of the
     * junction is in all hardly a turn. The arrow follows the way; the word must say the same. A plain or sharp turn whose way
     * goes, over [ARM_M] before and after it (never across the neighbouring hint), within [STRAIGHT_DEG] of straight on
     * becomes "slightly left / right", its angle the one of the whole. Only the word: [JunctionShape] stays, so whether there
     * is a cue ([CueRule]) does not change. The way ends up on the other side of the turn: left alone.
     */
    private fun offsets(line: MutableList<GeoPoint>, cum: DoubleArray): List<GeoPoint> {
        val idx = line.indices.filter { line[it].turn != null }
        idx.forEachIndexed { k, i ->
            val p = line[i]
            if (p.shape == null || p.turn !in PLAIN) return@forEachIndexed
            val c = cum[i]
            val freeIn = if (k > 0) (c - cum[idx[k - 1]]) * 0.9 else c
            val freeOut = if (k + 1 < idx.size) (cum[idx[k + 1]] - c) * 0.9 else cum.last() - c
            if (minOf(freeIn, freeOut) < OFFSET_MIN_M) return@forEachIndexed
            val side = if (angleOf(p) < 0) -1.0 else 1.0
            fun turned(arm: Double, out: Double) = side * Geo.angleDiff(Geo.bearing(at(line, cum, c - minOf(arm, freeIn)), p), out)
            fun net(arm: Double) = turned(arm, Geo.bearing(p, at(line, cum, c + minOf(arm, freeOut))))
            // the line itself kinks at the junction (else there is no offset, the angle is all there is)
            if (net(KINK_M) < STRAIGHT_DEG) return@forEachIndexed
            val net = net(ARM_M)
            val hardly = -TurnArrow.SIDE_DEG..STRAIGHT_DEG
            if (net !in hardly || net(2 * ARM_M) !in hardly) return@forEachIndexed
            // it must go on that way: not turn off again at the end of the arm
            val arm = minOf(ARM_M, freeOut)
            if (abs(turned(ARM_M, Geo.bearing(at(line, cum, c + arm * 2 / 3), at(line, cum, c + arm)))) > TURN_DEG) return@forEachIndexed
            line[i] = p.copy(turn = if (side < 0) JunctionCue.SLIGHT_LEFT else JunctionCue.SLIGHT_RIGHT, turnAngle = (side * maxOf(net, 1.0)).toFloat())
        }
        return line
    }

    private val PLAIN = setOf(JunctionCue.LEFT, JunctionCue.RIGHT, JunctionCue.SHARP_LEFT, JunctionCue.SHARP_RIGHT)

    /** Two hints this close can be a hook ([unhook]); nobody rides or sees 6 m as a way of its own. */
    const val HOOK_M = 6.0

    /**
     * A hook is the turn it ends in (Meran, the station's forecourt, 2026-12-27): the route leaves the path by 91° left,
     * goes 2.6 m over to the path beside it and doubles back there. BRouter gives "left" and "U-turn left" (−179°); the
     * rider just turns right, but the card and the voice said "left, then turn around". The step rule ([needed]) joins
     * only turns to opposite sides, and it keeps one of the two hints as it is.
     *
     * Two hints within [HOOK_M], no roundabout: turning the same side while the way on ends up on the other side (more
     * than 180° in all), or one of them a U-turn although the way on does not go back. The first becomes the plain turn
     * from the heading before to the heading after, the second goes. Net turns within [STRAIGHT_DEG] of straight on or of
     * going back are left alone (a real U-turn, a hairpin of two lefts).
     */
    private fun unhook(line: List<GeoPoint>): List<GeoPoint> {
        val idx = line.indices.filter { line[it].turn != null }
        if (idx.size < 2) return line
        val cum = Geo.cumulative(line)
        var out: MutableList<GeoPoint>? = null
        var k = 0
        while (k + 1 < idx.size) {
            val i = idx[k]; val j = idx[k + 1]
            val a = line[i]; val b = line[j]
            k++
            if (cum[j] - cum[i] > HOOK_M || a.turn == JunctionCue.ROUNDABOUT || b.turn == JunctionCue.ROUNDABOUT) continue
            val armIn = if (k > 1) minOf(ARM_M, (cum[i] - cum[idx[k - 2]]) * 0.9) else ARM_M
            val armOut = if (k + 1 < idx.size) minOf(ARM_M, (cum[idx[k + 1]] - cum[j]) * 0.9) else ARM_M
            if (cum[i] < 1.0 || armIn < 5.0 || armOut < 5.0 || cum.last() - cum[j] < 5.0) continue // no heading to measure
            val net = Geo.angleDiff(Geo.bearing(at(line, cum, cum[i] - armIn), a), Geo.bearing(b, at(line, cum, cum[j] + armOut)))
            if (abs(net) <= STRAIGHT_DEG || abs(net) >= 180.0 - STRAIGHT_DEG) continue
            val sameSide = angleOf(a) * angleOf(b) > 0
            val wrapped = sameSide && Math.signum(net) != Math.signum(angleOf(a).toDouble())
            if (!wrapped && !isUTurn(a) && !isUTurn(b)) continue
            val g = net.toFloat()
            val cue = when {
                abs(g) > SHARP_DEG -> if (g < 0) JunctionCue.SHARP_LEFT else JunctionCue.SHARP_RIGHT
                abs(g) >= TURN_DEG -> if (g < 0) JunctionCue.LEFT else JunctionCue.RIGHT
                else -> if (g < 0) JunctionCue.SLIGHT_LEFT else JunctionCue.SLIGHT_RIGHT
            }
            // the other ways of the first junction, without the one that runs the way the route ends up going
            val shape = a.shape?.let { s -> s.copy(angle = g, outPrio = b.shape?.outPrio ?: s.outPrio,
                others = s.others.filter { abs(wrap(it.angle - g)) > STRAIGHT_DEG }) }
            val o = out ?: line.toMutableList().also { out = it }
            o[i] = a.copy(turn = cue, turnAngle = g, shape = shape)
            o[j] = b.copy(turn = null, turnAngle = 0f, shape = null)
            k++ // the second is used up
        }
        return out ?: line
    }

    private fun isUTurn(p: GeoPoint) = p.turn == JunctionCue.U_TURN_LEFT || p.turn == JunctionCue.U_TURN_RIGHT

    private fun wrap(a: Float): Float = (((a + 540f) % 360f) - 180f)

    /** [idx] = the line indices of the hints, [cum] = the line's cumulative metres. */
    fun needed(line: List<GeoPoint>, cum: DoubleArray, idx: List<Int>, hike: Boolean): BooleanArray {
        val out = BooleanArray(idx.size) { CueRule.needed(line[idx[it]].turn!!, line[idx[it]].shape, hike) }
        var k = 0
        while (k + 1 < idx.size) {
            val a = line[idx[k]]; val b = line[idx[k + 1]]
            val gap = cum[idx[k + 1]] - cum[idx[k]]
            val opposite = angleOf(a) * angleOf(b) < 0
            if (gap >= reachOf(a, hike) || !opposite || a.turn == JunctionCue.ROUNDABOUT || b.turn == JunctionCue.ROUNDABOUT) { k++; continue }
            // headings before / after the step, not reaching over the neighbouring hints
            val first = cum[idx[k]]; val last = cum[idx[k + 1]]
            val armIn = if (k > 0) minOf(ARM_M, (first - cum[idx[k - 1]]) * 0.9) else ARM_M
            val armOut = if (k + 2 < idx.size) minOf(ARM_M, (cum[idx[k + 2]] - last) * 0.9) else ARM_M
            val net = Geo.angleDiff(Geo.bearing(at(line, cum, first - armIn), at(line, cum, first)),
                Geo.bearing(at(line, cum, last), at(line, cum, last + armOut)))
            val any = out[k] || out[k + 1]
            out[k] = false; out[k + 1] = false
            if (abs(net) > STRAIGHT_DEG && any) out[if (Math.signum(angleOf(a).toDouble()) == Math.signum(net)) k else k + 1] = true
            k += 2
        }
        return out
    }

    /**
     * How close the next opposite turn after hint [a] must be to make one step with it. On foot [HIKE_M]. On the bike
     * [BIKE_M] across a crossing or a footway piece (the router's class ≤ 4 between the turns, or no shape known), but
     * [HIKE_M] when the piece is a street ridden along (class ≥ [STREET_PRIO]) – field bug owner, Hilden: right
     * onto a road, 19 m along it, left onto a footway was set quiet ("warum keine Ansage, ich bin auf einer anderen Straße").
     */
    private fun reachOf(a: GeoPoint, hike: Boolean): Double = when {
        hike -> HIKE_M
        (a.shape?.outPrio ?: 0) >= STREET_PRIO -> HIKE_M
        else -> BIKE_M
    }

    /**
     * The junction's angle (> 0 right): [GeoPoint.turnAngle], else the shape's angle, else a typical one for the cue.
     * A line read back from the navigation session file has turnAngle 0 except at roundabouts (NavSession stores the
     * angle in the shape) – field: the jog rule never fired on the phone and the turn card said "Leicht links"
     * for every turn.
     */
    fun angleOf(p: GeoPoint): Float {
        if (p.turnAngle != 0f) return p.turnAngle
        p.shape?.angle?.takeIf { it != 0f }?.let { return it }
        return when (p.turn) {
            JunctionCue.LEFT -> -90f; JunctionCue.RIGHT -> 90f
            JunctionCue.SLIGHT_LEFT -> -35f; JunctionCue.SLIGHT_RIGHT -> 35f
            JunctionCue.SHARP_LEFT -> -135f; JunctionCue.SHARP_RIGHT -> 135f
            JunctionCue.KEEP_LEFT -> -15f; JunctionCue.KEEP_RIGHT -> 15f
            JunctionCue.U_TURN_LEFT -> -180f; JunctionCue.U_TURN_RIGHT -> 180f
            JunctionCue.ROUNDABOUT, null -> 0f
        }
    }

    /** The point [d] metres along the line (clamped to its ends). */
    internal fun at(line: List<GeoPoint>, cum: DoubleArray, d: Double): GeoPoint {
        if (d <= 0) return line.first()
        if (d >= cum.last()) return line.last()
        var i = java.util.Arrays.binarySearch(cum, d).let { if (it >= 0) it else -it - 2 }.coerceIn(0, line.size - 2)
        while (i < line.size - 2 && cum[i + 1] <= d) i++
        val seg = cum[i + 1] - cum[i]
        val f = if (seg <= 0) 0.0 else (d - cum[i]) / seg
        val a = line[i]; val b = line[i + 1]
        return GeoPoint(a.lat + (b.lat - a.lat) * f, a.lon + (b.lon - a.lon) * f)
    }

}
