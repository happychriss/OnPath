package com.onpath.app.domain.plan

import com.onpath.app.data.Geo
import com.onpath.app.routing.GeoPoint
import com.onpath.app.domain.PlanGuidance
import com.onpath.app.domain.PlanHistory
import com.onpath.app.routing.Activity
import com.onpath.app.routing.AnchorProfile
import com.onpath.app.routing.AnchorSet
import com.onpath.app.routing.Anchors
import com.onpath.app.routing.PlanAnchors
import com.onpath.app.routing.PlanStitch
import com.onpath.app.routing.VisibleLines

/**
 * The plan being edited – its points, Undo / Redo, the pinned (POI) points and the start the one-point rule put in –
 * and the plan-side decisions after an edit (audit package 4, 2026-11-07: AppViewModel stage 1 split). Pure Kotlin, no
 * Android: [points] is whatever list the caller observes (the view model passes its Compose state list, the tests a
 * plain list). The view model keeps the side effects – storing, routing, the tour's guidance, the map – and asks this
 * class what the plan is.
 */
class PlanSession(
    val points: MutableList<GeoPoint>,
    pinnedAtStart: Set<GeoPoint> = emptySet(),
    private val history: PlanHistory = PlanHistory(),
    anchorsAtStart: AnchorSet = AnchorSet.NONE,
) {
    /**
     * The hidden via points by point index (docs/design/detour-stitch.md): they follow every edit here
     * ([PlanAnchors.edited]), Undo / Redo bring them back. A plan gets them from where it was loaded ([arriving]) or from an
     * edit that puts a point on a long leg ([stitchLines], [PlanStitch.after]). They count only for the profile they lie on
     * ([anchorsFor]).
     */
    var anchorSet: AnchorSet = anchorsAtStart
        private set

    /** The anchors as kept, whatever the profile is now: to carry them along, never to route or save with. */
    val anchors: Map<Int, Anchors> get() = anchorSet.anchors

    /** The anchors that count for [activity] / [sac]: what is routed and saved. */
    fun anchorsFor(activity: Activity, sac: Int): Map<Int, Anchors> = anchorSet.forProfile(activity, sac)

    /** The anchors of the points the next change puts in ([arriving], Undo / Redo). */
    private var incoming: Pair<List<GeoPoint>, AnchorSet>? = null

    /** The next change that makes the plan exactly [list] (a loaded plan) brings [set] with it. */
    fun arriving(list: List<GeoPoint>, set: AnchorSet) { incoming = list.toList() to set }

    /**
     * The routed lines of the visible legs of exactly the points [before] an edit (null = none known): what the stitch of a
     * new point is decided from. Set by whoever holds the route; without it an edit only moves the anchors that exist.
     */
    var stitchLines: ((before: List<GeoPoint>) -> VisibleLines?)? = null

    /** The points changed from [before]: the anchors that arrive with them, else the old ones follow. */
    private fun anchorsAfter(before: List<GeoPoint>) {
        val now = points.toList()
        val got = incoming?.takeIf { it.first == now }
        incoming = null
        anchorSet = got?.second ?: PlanStitch.after(before, now, anchorSet, stitchLines?.invoke(before))
    }

    /**
     * Points added by tapping a POI (hut, viewpoint …), kept by value so reorder / reverse / Undo keep them; a dragged
     * point is a new value and so no longer pinned. Routed exactly (Planner).
     */
    val pinned: MutableSet<GeoPoint> = pinnedAtStart.toMutableSet()

    /**
     * The start the one-point rule put in during a tour (my position then): no point of the user's – deleting the goal
     * of that plan empties it instead of building "position → that start" again or asking "Route back to the start?".
     */
    var oneLeftStart: GeoPoint? = null

    /**
     * The start „Als Ziel“ put in from an approximate (Wi-Fi) position ([com.onpath.app.domain.FromMe], owner 2026-12-04)
     * with its accuracy (±m). It counts while it is still the plan's start ([approxStartM]) – a start the user moved,
     * reversed or replaced is his – and moves to the first GPS fix ([moveApproxStart]). Kept by value like [oneLeftStart];
     * a snap of the router takes it along ([snapped]). Not stored: after a restart the start is a plain point.
     */
    var approxStart: Pair<GeoPoint, Int>? = null

    /** ±m of the approximate start while it is the plan's start; null = the start is no approximate one. */
    fun approxStartM(): Int? = approxStart?.takeIf { points.firstOrNull() == it.first }?.second

    /**
     * The first GPS fix [to] arrived: the approximate start moves there – no Undo step of its own (Undo / Redo show the
     * moved start too, as after a snap). False = the start is no approximate one (nothing changes).
     */
    fun moveApproxStart(to: GeoPoint): Boolean {
        val from = approxStart?.first ?: return false
        if (approxStartM() == null) return false
        approxStart = null
        if (from == to) return true
        val before = points.toList()
        points[0] = to
        anchorSet = anchorSet.copy(anchors = PlanAnchors.edited(before, points.toList(), anchorSet.anchors))
        history.replacePoints(mapOf(from to to))
        return true
    }

    val canUndo: Boolean get() = history.canUndo
    val canRedo: Boolean get() = history.canRedo

    fun pinnedIndices(): Set<Int> = points.indices.filter { points[it] in pinned }.toSet()

    /** Every point reachable by Undo or Redo. */
    fun historyPoints(): Set<GeoPoint> = history.allPoints() + (kept?.steps?.first?.flatten() ?: emptyList())

    /** One undoable change: records the step, applies [block]; returns the points before it. */
    fun edit(block: MutableList<GeoPoint>.() -> Unit): List<GeoPoint> {
        history.record(points, anchorSet)
        val before = points.toList()
        points.block()
        anchorsAfter(before)
        return before
    }

    /**
     * "Ganz neu berechnen" (docs/design/detour-stitch.md §2): ONE undoable step that keeps the points and drops every anchor,
     * whatever profile they lie on. Undo brings them back with their profile, Redo drops them again. The step is the same
     * snapshot pair as any edit – only its anchors differ from the next one – so [replace] after Undo / Redo still finds its
     * anchors in [incoming] (it matches the points, which are equal). False = there were none: nothing is recorded.
     */
    fun clearAnchors(): Boolean {
        if (anchorSet.anchors.isEmpty()) return false
        history.record(points, anchorSet)
        anchorSet = AnchorSet.NONE
        incoming = null
        return true
    }

    /** The plan Undo brings back (taken off the undo stack, not applied yet – [replace]); null = nothing to undo. */
    fun undo(): List<GeoPoint>? = history.undo(points, anchorSet)?.also { incoming = it to history.takenAnchors }

    /** The plan Redo brings back (like [undo]); null = nothing to redo. */
    fun redo(): List<GeoPoint>? = history.redo(points, anchorSet)?.also { incoming = it to history.takenAnchors }

    /** Puts [list] in place of the points without an Undo step (Undo / Redo, rules that rewrite the same step). */
    fun replace(list: List<GeoPoint>) {
        val before = points.toList()
        points.clear(); points.addAll(list)
        anchorsAfter(before)
    }

    /**
     * Opening a route is no edit (Chriss 2026-11-29, as the planner): Undo / Redo start afresh, an Undo never puts the other
     * plan's points into this one – the replaced plan is under Zuletzt. [keep]: "Rückgängig" on Navigate's "Neuer Plan" line
     * may still bring it back ([recallHistory]).
     */
    fun forgetHistory(keep: Boolean = false) {
        kept = if (keep) Kept(history.snapshot(), history.anchorSnapshot()) else null
        history.restore(emptyList(), emptyList())
    }

    private class Kept(val steps: Pair<List<List<GeoPoint>>, List<List<GeoPoint>>>, val anchors: Pair<List<AnchorSet>, List<AnchorSet>>)
    private var kept: Kept? = null

    /** The plan replaced by the last [forgetHistory] with `keep` is the next Undo step again; false = none kept. */
    fun recallHistory(): Boolean {
        val k = kept ?: return false
        kept = null
        history.restore(k.steps.first, emptyList(), k.anchors.first)
        return true
    }

    /** No [recallHistory] any more (another track or plan took over). */
    fun dropKeptHistory() { kept = null }

    /** Redo has nothing to bring back (after [recallHistory]'s Undo it would cross to the other plan). */
    fun forgetRedo() = history.restore(history.snapshot().first, emptyList(), history.anchorSnapshot().first)

    /** The router snapped points onto the way ([moves] old → new): Undo / Redo show the snapped points too. */
    fun snapped(moves: Map<GeoPoint, GeoPoint>, runProfile: AnchorProfile? = null) {
        approxStart?.let { (p, m) -> moves[p]?.let { approxStart = it to m } }
        history.replacePoints(moves, runProfile)
    }

    /**
     * The points [routed] were moved to [snapped] in place by a run of [runProfile]. Detour points that lie on ANOTHER profile were not
     * routed by it: a moved point is a new one, so its anchors, and the facing sides of its neighbours, go ([PlanAnchors.edited],
     * docs/design/detour-stitch.md §2). A run of their own profile keeps them with the moved point.
     */
    /**
     * Support points on the long legs of the route just taken ([PlanStitch.withSupports], owner 2026-11-27): no Undo step
     * – they lie on the line the plan already has, nothing about the route changes. True when some were added.
     */
    fun addSupports(lines: com.onpath.app.routing.VisibleLines): Boolean {
        if (lines.points != points) return false
        val next = PlanStitch.withSupports(anchorSet, lines)
        if (next == anchorSet) return false
        anchorSet = next
        return true
    }

    fun snapDropsAnchors(routed: List<GeoPoint>, snapped: List<GeoPoint>, runProfile: AnchorProfile) {
        if (anchorSet.anchors.isEmpty() || routed == snapped || anchorSet.profile == runProfile) return
        anchorSet = anchorSet.copy(anchors = PlanAnchors.edited(routed, snapped, anchorSet.anchors))
    }

    /** Forget pinned marks of points neither planned nor reachable by Undo / Redo; true when some went (store them). */
    fun prunePinned(): Boolean {
        if (pinned.isEmpty()) return false
        val alive = HashSet(points).apply { addAll(historyPoints()) }
        return pinned.retainAll(alive)
    }

    /**
     * The one point left is where I stand, or only the start [oneLeftStart] put in ([PlanGuidance.leftIsHere]): nothing
     * to ask about after an edit – the plan empties.
     */
    fun leftIsHere(position: GeoPoint?): Boolean {
        val left = points.singleOrNull() ?: return false
        return PlanGuidance.leftIsHere(left == oneLeftStart, position?.let { Geo.distance(it, left) })
    }

    /** What an edit during a tour that left one point does ([PlanGuidance.oneLeft]) – with this plan's facts. */
    fun oneLeft(pointsBefore: Int, recording: Boolean, following: Boolean, followIsTrack: Boolean, routeBackAsk: Boolean,
                position: GeoPoint?): PlanGuidance.OneLeft {
        val left = points.singleOrNull()
        return PlanGuidance.oneLeft(pointsBefore, points.size, recording, following, followIsTrack, routeBackAsk,
            left != null && left == oneLeftStart, if (left != null && position != null) Geo.distance(position, left) else null)
    }

    /** The plan empties (the one-point rule found nothing to plan): no step of its own, the guidance ends. */
    fun empty() {
        oneLeftStart = null
        points.clear()
        anchorSet = AnchorSet.NONE; incoming = null
    }

    /** The plan becomes position → the one point left (like "Hierhin"), in the same Undo step. */
    fun fromHere(position: GeoPoint, goal: GeoPoint) {
        oneLeftStart = position
        replace(listOf(position, goal))
    }
}
