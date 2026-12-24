package com.onpath.app.ui.plan

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.SnapshotStateList
import com.onpath.app.data.AnchorsJson
import com.onpath.app.domain.PlanGuidance
import com.onpath.app.domain.PlanHistory
import com.onpath.app.domain.RouteRules
import com.onpath.app.domain.plan.PlanSession
import com.onpath.app.routing.Activity
import com.onpath.app.routing.AnchorProfile
import com.onpath.app.debug.Problems
import com.onpath.app.routing.AnchorSet
import com.onpath.app.routing.Anchors
import com.onpath.app.routing.ExpandedPlan
import com.onpath.app.routing.GeoPoint
import com.onpath.app.routing.PlanAnchors
import com.onpath.app.routing.VisibleLines

/**
 * Where the plan on the map is kept between two runs of the app (the preferences in the app, a map in tests): its
 * points, the pinned ones, and the saved route it was last saved or loaded as.
 */
interface PlanStore {
    var points: List<GeoPoint>
    /**
     * The plan was emptied (Neu planen, Leeren, its last point deleted) since it was saved / loaded: it is no longer that route,
     * whatever points it shares with it ([PlanDocument.linked]). A store that does not keep it relinks a plan that shares a point
     * after a restart.
     */
    var linkCut: Boolean
        get() = false
        set(_) {}
    var pinned: Set<GeoPoint>
    var savedName: String?
    var savedId: Long
    var savedPoints: List<GeoPoint>?
    /**
     * The plan's hidden via points with their profile as [AnchorsJson.writeSet] (null = none, docs/design/detour-stitch.md). A store that does not keep
     * them only loses speed and the exact line after a restart: the legs are routed in full.
     */
    var anchorsJson: String?
        get() = null
        set(_) {}
    /**
     * The detour points the saved route had ([AnchorsJson.writeSet] for [savedPoints]; "" = it had none; null = never written, an old
     * install: the plan's loaded ones count as saved). A store that does not keep them loses only the "unsaved" mark after a restart.
     */
    var savedAnchorsJson: String?
        get() = null
        set(_) {}
    /**
     * The profile the saved route had ([PlanDocument.profile]: activity, T level, marked-trails level); null = none written. A store
     * that does not keep it loses only the "unsaved" mark of another profile after a restart.
     */
    var savedProfile: String?
        get() = null
        set(_) {}
}

/**
 * The plan on the map as one object: its points as the screens observe them ([points]), Undo / Redo
 * and the pinned points ([PlanSession], with [canUndo] / [canRedo] as state), the saved route it belongs to
 * ([savedName], [savedId], [unsaved], [setSaved]) – and that all of it survives the process: every change of the
 * points, the pins and the saved link is written to [store] here, at once, and read back when the next run makes its
 * document. The route line is not here (domain/plan/RouteRun), nor what an edit means for a running tour, the map or
 * the routing – the view model does that around [edit] / [undo] / [redo]. Testable on the JVM (PlanDocumentTest).
 */
class PlanDocument(
    private val store: PlanStore,
    /**
     * The Undo / Redo steps: a fresh one in the app (a new run starts without history); the planner hands in the
     * history it keeps outside (it must survive a fresh routing worker) – its steps show at once ([canUndo]).
     */
    history: PlanHistory = PlanHistory(),
) {

    /** The plan's points, in order – Compose state: the map, the sheet and My routes' live row follow it. */
    val points: SnapshotStateList<GeoPoint> = mutableStateListOf<GeoPoint>().apply { addAll(store.points) }
    private var anchorsStored: String? = store.anchorsJson
    private val session = PlanSession(points, store.pinned, history, AnchorsJson.readSet(anchorsStored, points))

    // ---------------- the points and their history ----------------

    /** The lines a new point's stitch is decided from ([PlanSession.stitchLines]); the route's owner sets it, default none. */
    var stitchLines: ((before: List<GeoPoint>) -> VisibleLines?)?
        get() = session.stitchLines
        set(v) { session.stitchLines = v }

    var canUndo by mutableStateOf(session.canUndo)
        private set
    var canRedo by mutableStateOf(session.canRedo)
        private set
    private fun history() { canUndo = session.canUndo; canRedo = session.canRedo }
    private fun stored() {
        store.points = points.toList()
        val json = AnchorsJson.writeSet(points, session.anchorSet)
        if (json != anchorsStored) { anchorsStored = json; store.anchorsJson = json; anchorRev++ }
    }

    /** Counts every change of the detour points (also those that keep the points): what a state observer reads to hear them. */
    var anchorRev by mutableStateOf(0)
        private set

    /**
     * Counts the plan's own changes – an edit, Undo / Redo, a replace, emptied, „Ganz neu berechnen“; never the router's snap
     * ([moveSnapped]) or the support points it adds ([addSupports]). A round trip's way back to its cards compares it
     * (SuggestSlice.canGoBack: Back after „Übernehmen“ only while the plan is the one taken).
     */
    var edits by mutableStateOf(0)
        private set

    /** One undoable change: records the step, applies [block], stores the points; returns the points before it. */
    fun edit(block: MutableList<GeoPoint>.() -> Unit): List<GeoPoint> = edit(false, block)

    /** [edit]; [newPlan]: a new plan takes the place of the one before in this step – no longer that saved route, as after an emptied plan ([linked]). */
    fun edit(newPlan: Boolean, block: MutableList<GeoPoint>.() -> Unit): List<GeoPoint> = session.edit(block).also { before ->
        edits++
        history(); stored()
        if ((newPlan || points.isEmpty()) && before.isNotEmpty()) cutLink(before)
    }

    /** The plan Undo brings back (taken off the undo stack, not applied yet – [replace]); null = nothing to undo. */
    fun undo(): List<GeoPoint>? = session.undo().also { if (it != null) edits++; stepped(it); history() }

    /** The plan Redo brings back (like [undo]); null = nothing to redo. */
    fun redo(): List<GeoPoint>? = session.redo().also { if (it != null) edits++; stepped(it); history() }

    /**
     * An Undo / Redo to [next]: one that empties the plan cuts the link as an edit does (long run seed 399: Undo back to no point,
     * a new plan with the same start overwrote the saved one); one that brings back exactly the plan the cut took restores it, and
     * the Redo of a cut cuts again.
     */
    private fun stepped(next: List<GeoPoint>?) {
        if (next == null) return
        val now = points.toList()
        if (cut && now == cutAfter && next == cutBefore) markCut(false)
        else if (now.isNotEmpty() && (next.isEmpty() || now == cutBefore && next == cutAfter)) cutLink(now, next)
    }

    /** Puts [list] in place of the points without an Undo step (Undo / Redo, rules that rewrite the same step). */
    fun replace(list: List<GeoPoint>) { edits++; session.replace(list); stored() }

    /** The plan empties (the one-point rule found nothing to plan): no step of its own. */
    fun empty() { edits++; val before = points.toList(); session.empty(); stored(); if (before.isNotEmpty()) cutLink(before) } // a new plan after it is a new route

    /** The plan becomes position → the one point left (like "Hierhin"), in the same Undo step. */
    fun fromHere(position: GeoPoint, goal: GeoPoint) { edits++; session.fromHere(position, goal); stored() }

    /**
     * The router put the points [routed] onto their ways ([snapped], same size): the plan's points move there – no Undo
     * step, the marker, the stored plan and the route line agree. Undo / Redo follow with [snappedHistory].
     */
    fun moveSnapped(routed: List<GeoPoint>, snapped: List<GeoPoint>, runProfile: AnchorProfile? = null) {
        val clean = savedAnchors?.let { it == session.anchorSet } ?: false
        for (i in snapped.indices) if (snapped[i] != routed[i]) points[i] = snapped[i]
        if (runProfile != null) session.snapDropsAnchors(routed, snapped, runProfile)
        stored()
        // the saved detour points follow a snap only while they matched: a plan that differs from its save keeps differing
        if (clean && savedAnchors != session.anchorSet) { savedAnchors = session.anchorSet; storeSavedAnchors() }
    }

    /**
     * Undo / Redo show the snapped points too ([moves] old → new). [runProfile] = the profile of the run that snapped: detour points
     * of another profile (in a step, in the multi-day tour) lose the moved points, here as in [moveSnapped]; null = untouched.
     */
    fun snappedHistory(moves: Map<GeoPoint, GeoPoint>, runProfile: AnchorProfile? = null) {
        session.snapped(moves, runProfile)
        cutBefore = cutBefore?.map { moves[it] ?: it }; cutAfter = cutAfter.map { moves[it] ?: it } // the cut's step is found by its points
        onSnapped?.invoke(moves, runProfile)
    }

    /** Multi-day tours (ui/plan/MultiDaySlice): the night marks are kept by value and follow a snap ([snappedHistory]). */
    var onSnapped: ((Map<GeoPoint, GeoPoint>, AnchorProfile?) -> Unit)? = null
    /** Multi-day tours: the plan belongs to another saved route now ([setSaved]; -1 = none). */
    var onLinked: ((Long) -> Unit)? = null

    /** Opening a route is no edit: Undo / Redo start afresh ([PlanSession.forgetHistory]). */
    fun forgetHistory(keep: Boolean = false) { session.forgetHistory(keep); history(); if (!keep) cutBefore = null }

    /** "Rückgängig" on the "Neuer Plan" line: the replaced plan is the next Undo step again ([PlanSession.recallHistory]). */
    fun recallHistory(): Boolean = session.recallHistory().also { history() }

    /** No [recallHistory] any more. */
    fun dropKeptHistory() = session.dropKeptHistory()

    /** Redo starts empty ([PlanSession.forgetRedo]). */
    fun forgetRedo() { session.forgetRedo(); history() }

    /** Every point reachable by Undo or Redo. */
    fun historyPoints(): Set<GeoPoint> = session.historyPoints()

    private var approxRev by mutableStateOf(0)

    /**
     * „Als Ziel“ from my position started the plan at [p] from an approximate position of ±[m] (null = an exact one):
     * the sheet says „Start ungefähr (±… m)“ while [p] is the start ([approxStartM], [PlanSession.approxStart]).
     */
    fun approxStart(p: GeoPoint, m: Int?) { session.approxStart = m?.let { p to it }; approxRev++ }

    /** ±m of the plan's approximate start, null = none (the user set / moved the start, another plan) – Compose state. */
    val approxStartM: Int? get() { approxRev; return session.approxStartM() }

    /** The start the one-point rule put in during a tour ([PlanSession.oneLeftStart]); null = none. */
    val oneLeftStart: GeoPoint? get() = session.oneLeftStart

    /** The one point left is where I stand, or only the start the one-point rule put in ([PlanSession.leftIsHere]). */
    fun leftIsHere(position: GeoPoint?): Boolean = session.leftIsHere(position)

    /** What an edit during a tour that left one point does ([PlanSession.oneLeft]). */
    fun oneLeft(pointsBefore: Int, recording: Boolean, following: Boolean, followIsTrack: Boolean, routeBackAsk: Boolean,
                position: GeoPoint?): PlanGuidance.OneLeft =
        session.oneLeft(pointsBefore, recording, following, followIsTrack, routeBackAsk, position)

    // ---------------- pinned points ----------------

    /** Points added by tapping a POI or a place, kept by value ([PlanSession.pinned]); routed exactly. */
    val pinned: Set<GeoPoint> get() = session.pinned

    fun pinnedIndices(): Set<Int> = session.pinnedIndices()

    /** [p] is passed exactly from now on (stored). */
    fun pin(p: GeoPoint) = pin(listOf(p))

    fun pin(all: Collection<GeoPoint>) { session.pinned += all; store.pinned = session.pinned }

    /** Forget pinned marks of points neither planned nor reachable by Undo / Redo (stored when some went). */
    fun prunePinned() { if (session.prunePinned()) store.pinned = session.pinned }

    // ---------------- hidden via points (docs/design/detour-stitch.md) ----------------

    /** The hidden via points with their profile: they follow every edit, Undo brings them back; this stage never makes new ones. */
    val anchorSet: AnchorSet get() = session.anchorSet

    /**
     * Support points on the long legs of the route just taken (owner, [com.onpath.app.routing.PlanStitch.withSupports]):
     * no Undo step, stored and saved with the plan like detour points; a saved plan that matched its save keeps matching.
     */
    fun addSupports(lines: VisibleLines): Boolean {
        val clean = savedAnchors?.let { it == session.anchorSet } ?: false
        if (!session.addSupports(lines)) return false
        stored()
        if (clean) { savedAnchors = session.anchorSet; storeSavedAnchors() }
        return true
    }

    /** The anchors that count for [activity] / [sac]: what is routed, saved and shared (none under another profile). */
    fun anchorsFor(activity: Activity, sac: Int): Map<Int, Anchors> = session.anchorsFor(activity, sac)

    /** The list the router takes for [activity] / [sac]: the points with the anchors that count and the pins. */
    fun expanded(activity: Activity, sac: Int): ExpandedPlan =
        PlanAnchors.expand(points.toList(), anchorsFor(activity, sac), session.pinnedIndices())

    /** Anchors that count for [activity] / [sac] exist: what the "Ganz neu berechnen" row reads (detours and cut points alike). */
    fun hasDetours(activity: Activity, sac: Int): Boolean = anchorsFor(activity, sac).isNotEmpty()

    /**
     * Drops every anchor in one undoable step ([PlanSession.clearAnchors]), stored at once; false = none, no step. Whoever calls
     * it routes the plan again ([PlanEditState.recalcFromScratch]).
     */
    fun clearDetours(): Boolean = session.clearAnchors().also { if (it) { edits++; history(); stored() } }

    /** The next change that makes the plan exactly [list] (a plan being loaded) brings [set] with it. */
    fun arriving(list: List<GeoPoint>, set: AnchorSet) = session.arriving(list, set)

    // ---------------- the saved route the plan belongs to ----------------

    /** Name, tour id and points the plan was last saved or loaded as; the plan is unsaved when its points differ. */
    var linkName by mutableStateOf(store.savedName)
        private set
    var linkId = store.savedId
        private set
    var savedPoints by mutableStateOf(store.savedPoints)
        private set

    /**
     * The plan still belongs to that saved route (RouteRules.linkedToSaved): with every point replaced it is a new plan – no
     * saved name, Save asks for a new name; Undo back to the old points restores the link. A plan emptied (Neu planen, Leeren,
     * its last point deleted) has no link at all ([cutLink]): a new plan that shares a point with the saved one – the same start
     * – is a new plan, never that route (donald's smoke on fb13da244: Save overwrote the saved plan; captain,
     * option 1). The same for a new plan begun far away in one step ([edit] newPlan). Only Undo of that step brings the link back.
     */
    val linked: Boolean get() = !cut && RouteRules.linkedToSaved(points, savedPoints)

    /** The step that cut the link: the plan before it – Undo of that step brings the link back – and after it (empty, or a new plan's start). */
    private var cutBefore: List<GeoPoint>? = null
    private var cutAfter: List<GeoPoint> = emptyList()
    /** The link is cut ([cutLink]): the link itself (name, id, points) is kept for that Undo. */
    private var cut by mutableStateOf(store.linkCut)

    private fun cutLink(before: List<GeoPoint>, after: List<GeoPoint> = points.toList()) {
        if (savedPoints == null || cut) return
        cutBefore = before; cutAfter = after; markCut(true)
        Problems.trace("plan", "${if (after.isEmpty()) "Plan emptied" else "New plan"}: no longer the saved route \"${linkName ?: "?"}\" (Undo brings the link back)")
    }
    private fun markCut(v: Boolean) { cut = v; store.linkCut = v; onLinked?.invoke(savedId) }

    /** Name the plan was saved / loaded as, while it still belongs to that route. */
    val savedName: String? get() = linkName.takeIf { linked }
    /** The saved route's tour id, while the plan still belongs to it; -1 = none. */
    val savedId: Long get() = if (linked) linkId else -1L
    /**
     * The detour points the plan had when it was saved / loaded ([setSaved]; after a restart: those loaded with it): a plan whose
     * points are the saved ones but whose detour points differ ("Ganz neu berechnen") is not saved – no detour points on either
     * side changes nothing.
     */
    private var savedAnchors: AnchorSet? = when {
        store.savedPoints == null -> null
        else -> store.savedAnchorsJson?.let { j -> if (j.isEmpty()) AnchorSet.NONE else AnchorsJson.readSet(j, store.savedPoints!!) } ?: session.anchorSet
    }
    private fun storeSavedAnchors() {
        val pts = savedPoints; val set = savedAnchors
        store.savedAnchorsJson = if (pts == null || set == null) null else AnchorsJson.writeSet(pts, set) ?: ""
    }
    /**
     * The plan has a route worth keeping that differs from the last save / load (RouteRules.isUnsaved), its points or its detour
     * points (they are saved with the route).
     */
    val unsaved: Boolean get() {
        val own = RouteRules.isUnsaved(points, savedPoints)
        if (own) return true
        val saved = savedAnchors
        if (anchorRev >= 0 && saved != null && linked && session.anchorSet != saved) return true
        // another activity, T level or marked-trails level is another route
        val was = savedProfile
        return was != null && linked && profile()?.let { it != was } == true
    }

    /**
     * The plan's profile now as one text – activity, T level, marked-trails level, what decides the line; null = not known. The
     * view model sets it ([com.onpath.app.ui.plan.PlanRouteSlice]); none set: the profile never makes the plan unsaved.
     */
    var profile: () -> String? = { null }

    /** [profile] when the plan was last saved / loaded ([setSaved]; the snap's [relinking] keeps it). */
    private var savedProfile: String? by mutableStateOf(store.savedProfile)

    private var relink = false
    /** Runs [block] (the snap's / a rename's [setSaved]): that is no save – the saved detour points stay what they were. */
    fun relinking(block: () -> Unit) { relink = true; try { block() } finally { relink = false } }

    /** The plan was saved / loaded as the route [id] called [name] with [points] – or belongs to none (null, -1, null). */
    fun setSaved(name: String?, id: Long, points: List<GeoPoint>?) {
        if (!relink) { cutBefore = null; cut = false; store.linkCut = false } // saved or loaded: a link of its own
        linkName = name; linkId = id; savedPoints = points
        if (!relink || points == null) savedAnchors = if (points != null) session.anchorSet else null
        if (!relink || points == null) savedProfile = if (points != null) profile() else null
        store.savedName = name; store.savedId = id; store.savedPoints = points
        store.savedProfile = savedProfile
        storeSavedAnchors()
        onLinked?.invoke(id)
    }
}
