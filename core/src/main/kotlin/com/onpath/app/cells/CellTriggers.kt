package com.onpath.app.cells

import com.onpath.app.routing.Activity
import com.onpath.app.routing.GeoPoint
import com.onpath.app.routing.OfflineCorridor

/** What the trigger rules need from [MapCells] (an interface so the rules are unit-tested with a fake). */
interface CellSource {
    fun cellsAround(p: GeoPoint, radiusM: Double = 5000.0): List<CellId>
    fun cellsAlong(line: List<GeoPoint>, corridorM: Double): List<CellId>
    /** Of [cells]: neither installed nor queued. */
    fun missing(cells: List<CellId>): List<CellId>
    /** An installed cell or the region package covers [p]. */
    fun hasDetailedMap(p: GeoPoint): Boolean
    fun request(cells: List<CellId>, reason: CellReason, ownPoint: Boolean = reason == CellReason.POINT): List<CellId>
    /** Of [cells]: those installed on the phone – default none (test fakes). */
    fun installedAmong(cells: List<CellId>): List<CellId> = emptyList()
    /** The server's size of an area, null = not known (test fakes). */
    fun knownSize(c: CellId): Long? = null
    /** No detailed map area on the phone yet (first start) – default false (test fakes). */
    fun noMapYet(): Boolean = false
    /** Installed cells built for an older style (content schema) – default none (test fakes). */
    fun outdated(): List<CellId> = emptyList()
    fun markUsed(cells: Collection<CellId>)
    /** Corridor requests belong to the current plan: drop those outside [keep]; returns the dropped ones. */
    fun keepCorridor(keep: Collection<CellId>): List<CellId> = emptyList()
    /**
     * Browser tours' background queue ([BrowserToursLoad]): [keep] = the corridor areas it asked for – kept beside the plan's
     * corridor ([keepCorridor] never drops them); [wifiOnly] = of those, the ones that load only on Wi-Fi (a large tour the
     * user did not tap). Default nothing (test fakes).
     */
    fun browserTours(keep: Set<CellId>, wifiOnly: Set<CellId>) = Unit
    /** False when the build has no map server key. */
    val downloadsAvailable: Boolean
}

/** Why the map is fetched – the card says it (map-cells.md). */
enum class CellWhy {
    /** T1 / T4: a point was set or a route computed there. */
    PLANNED,
    /** T3 / T5: the own position. */
    HERE,
    /** Installed areas built for an older map style are loaded again (content schema). */
    UPDATE,
    /** A search result where there is no detailed map (owner: a search is a trigger). */
    SEARCHED,
    /** A short tap on the world map, after the user said "Load" to the question. */
    TAPPED,
}

/**
 * Cells one trigger asked for: [own] (the point's / position's cell, null for a corridor) first in [cells]. [cells] are
 * what the card / loading window is about; [margin] = route-corridor cells asked for quietly beside a route that has the
 * detailed map, or the areas beyond [CellTriggers.NEAR_M] the phone's first map brings along ([CellTriggers.close]) – they show only in the
 * background-download chip, never as "No detailed map", and nobody waits for them.
 */
data class CellJob(val cells: List<CellId>, val own: CellId?, val why: CellWhy, val margin: List<CellId> = emptyList())

/** The answer as one line: "load|10-543-361,10-544-361" or "later|…". */
internal object RouteAnswer {
    fun encode(a: Pair<Set<CellId>, Boolean>?): String? = a?.let { (c, load) -> (if (load) "load|" else "later|") + c.joinToString(",") { it.id } }

    /** Anything unreadable is no answer (the question comes again). */
    fun decode(s: String?): Pair<Set<CellId>, Boolean>? {
        val p = s?.split('|')?.takeIf { it.size == 2 } ?: return null
        val load = when (p[0]) { "load" -> true; "later" -> false; else -> return null }
        val cells = p[1].split(',').map { CellId.parse(it) ?: return null }
        return cells.toSet() to load
    }
}

/** Where the last answer to a large route's question is kept over a restart of the app; null = none. */
interface RouteAnswers {
    var stored: String?
}

/**
 * When the map is fetched (docs/design/map-cells.md): **the map comes where you plan or where you are**. A search
 * result loads at once (T2), a tap on the world map asks first (T2b); scrolling and zooming never download. Pure rules
 * on a [CellSource]; the ViewModel calls them and shows the card for the returned [CellJob]; T5 and T6 are quiet.
 *
 * A cell counts as "without detailed map" when no installed cell and no region package covers its centre (cells fully
 * inside the region package are not fetched – they would only duplicate it).
 */
class CellTriggers(
    private val cells: CellSource,
    private val answers: RouteAnswers? = null,
    private val now: () -> Long = System::currentTimeMillis,
) {
    /** T5: last request per cell, so a cell the server failed to build is not asked for on every fix. */
    private val lastAhead = HashMap<CellId, Long>()
    /** Last after-routing check per installed cell ([freshenAlong]). */
    private val lastFresh = HashMap<CellId, Long>()

    /** Stopped with „Abbrechen“: a route computed again does not bring them back by itself ([stopped]). */
    private val held = HashSet<CellId>()

    /**
     * [areas] were stopped by the user at a new map (Chriss 2026-12-27): they come again only when asked for – a point set there, a
     * search or tap, „Laden“ at the route, the start of a tour –, never with the next small change of the plan.
     */
    fun stopped(areas: Collection<CellId>) { held += areas }

    /** Close neighbours (Q1). */
    private fun needed(candidates: List<CellId>): List<CellId> =
        cells.missing(candidates).filter { !cells.hasDetailedMap(it.center) }

    /**
     * The cells asked for at [p]: its own and the close neighbours; for the phone's first map ([why] = HERE, nothing there yet)
     * those of [CellId.nearBox] – the request then tells no more than a box of about 5 × 5 km (owner, the first start's promise).
     */
    private fun around(p: GeoPoint, why: CellWhy): List<CellId> =
        if (why == CellWhy.HERE && cells.noMapYet()) CellId.nearBox(p, NEAR_M) else cells.cellsAround(p, NEAR_M)

    /**
     * T1: a point was set (hold → Start here / Go here, a stop added, a point moved) – or T3 ([why] = HERE): the app
     * opened in Plan at a position. Nothing when the point already has the detailed map. Own cell with the own-point
     * rule (mobile data without asking), the neighbours ([around]) as NEAR – one request in their fixed order. The job is
     * about those within [NEAR_M] ([close]); the others only blur the first place for the server: [CellJob.margin], nobody waits.
     */
    fun pointSet(p: GeoPoint, why: CellWhy = CellWhy.PLANNED): CellJob? {
        if (cells.hasDetailedMap(p)) return null
        val around = around(p, why)
        val own = around.firstOrNull() ?: return null
        if (why != CellWhy.HERE) held -= around.toSet()
        val want = needed(around)
        if (want.isEmpty()) return null
        if (!cells.downloadsAvailable) return CellJob(close(p, want), own, why)
        val added = ArrayList<CellId>()
        if (own in want) added += cells.request(listOf(own), CellReason.POINT)
        val near = want.filter { it != own }
        if (near.isNotEmpty()) added += cells.request(near, CellReason.NEAR, ownPoint = false)
        if (added.isEmpty()) return null
        val waited = close(p, added)
        return CellJob(waited, own.takeIf { it in added }, why, margin = added - waited.toSet())
    }

    /**
     * What a tap at [p] would load (the question "Load the map for this area?" first – never a silent download from a
     * tap): nothing where the detailed map is or everything is asked for already; else the point's cell and its
     * neighbours without detailed map, as [pointSet] requests them for the same [why]. Asks the server nothing.
     */
    fun preview(p: GeoPoint, why: CellWhy = CellWhy.TAPPED): List<CellId> {
        if (cells.hasDetailedMap(p)) return emptyList()
        return needed(around(p, why))
    }

    /**
     * How inaccurate a position may be for T3. The FIRST map of the phone may come on Android's approximate position (±2 km,
     * owner: indoors no GPS needed): the own area and its neighbours within [NEAR_M] cover the place up to
     * [FIRST_MAP_MAX_ACCURACY_M] = half of [NEAR_M] (an accuracy is the 68 % radius, twice it about 95 %).
     */
    fun hereLimitM(): Float = if (cells.noMapYet()) FIRST_MAP_MAX_ACCURACY_M else T3_MAX_ACCURACY_M

    /**
     * The map for here ([want]) comes without the question: the server has it ready ([built], null = unknown) – or it is the
     * phone's very first (owner): nothing works without it, so it is always built and loaded.
     */
    fun hereUnasked(want: List<CellId>, built: Set<CellId>?): Boolean = cells.noMapYet() || built != null && built.containsAll(want)

    /**
     * T3: the app opened (or came back) in Plan with a fix of [accuracyM]. A network fix is enough to pick the cell;
     * worse than [hereLimitM] → nothing (the overview stays).
     */
    fun appOpened(p: GeoPoint, accuracyM: Float?): CellJob? {
        if (accuracyM != null && accuracyM > hereLimitM()) return null
        return pointSet(p, CellWhy.HERE)
    }

    /**
     * The corridor cells of [line] for the plan's [activity] ([OfflineCorridor]: hike 10 km, bike 20 km, unknown the
     * largest) – pure geometry (~8 ms for 250 km), so compute it off the main thread once and pass it to [routeComputed]
     * and [freshenAlong].
     */
    fun corridorOf(line: List<GeoPoint>, activity: Activity?): List<CellId> =
        if (line.size < 2) emptyList() else cells.cellsAlong(line, OfflineCorridor.marginM(activity))

    /**
     * T4: a route was computed – every missing cell of the corridor ([corridorOf]: 10 km either side on foot, 20 km by
     * bike, start and destination included, F-OFF-02), so a hut or a detour beside the route routes offline later. A
     * changed activity changes the corridor on the next computed route, like a plan change. Marks its cells used (T6). The returned job's
     * [CellJob.cells] are the asked-for cells the route itself crosses (within [ROUTE_M]) – the card / loading window;
     * the rest of the corridor is [CellJob.margin]: quiet, never "No detailed map" for a route that has it (field 0.13.3).
     */
    fun routeComputed(line: List<GeoPoint>, corridorCells: List<CellId>? = null, activity: Activity? = null, ask: Boolean = true): CellJob? {
        if (line.size < 2) { planRoute(null); return null }
        routeAsk = null
        val corridor = corridorCells ?: corridorOf(line, activity)
        cells.keepCorridor(corridor) // the corridor of an older route goes
        cells.markUsed(corridor)
        val want = needed(corridor).filter { it !in held }
        if (want.isEmpty()) return null
        if (!cells.downloadsAvailable) return CellJob(want, null, CellWhy.PLANNED)
        if (!mayLoad(line, corridor, want, activity, ask)) return null
        val added = cells.request(want, CellReason.CORRIDOR, ownPoint = false)
        if (added.isEmpty()) return null
        val under = cells.cellsAlong(line, ROUTE_M).toSet()
        return CellJob(added.filter { it in under }, null, CellWhy.PLANNED, margin = added.filter { it !in under })
    }

    /**
     * A tour starts on the planned route [line] (F-OFF-02 "started route", owner: "new route – even without signal"):
     * what of its corridor is still missing – the loading was cancelled, the server failed, a part waited – is asked for
     * again (quiet; the background-download chip shows it, the mobile-data rule applies as for T4). A large
     * corridor ([ASK_BYTES]) only as answered – never silently a part; T5 loads ahead on the way. Asks nothing itself, but its open
     * question stays open. Returns the
     * cells asked for.
     */
    fun tourStarted(line: List<GeoPoint>, corridorCells: List<CellId>? = null, activity: Activity? = null): List<CellId> {
        if (!cells.downloadsAvailable || line.size < 2) return emptyList()
        val corridor = corridorCells ?: corridorOf(line, activity)
        cells.markUsed(corridor)
        held -= corridor.toSet()
        cells.keepCorridor(corridor) // a followed track's requests are the ones kept now, not an older plan's
        val all = needed(corridor)
        val want = if (bytesOf(all) < ASK_BYTES || answerFor(corridor) == true) all else emptyList()
        routeAsk = routeAsk?.takeIf { want.isEmpty() && all.isNotEmpty() && answerFor(corridor) == null && same(it.corridor.toSet(), corridor) }
        return if (want.isEmpty()) emptyList() else cells.request(want, CellReason.CORRIDOR, ownPoint = false)
    }

    /** A large route's question (owner, a1): "Karten für die Tour laden?" with about [bytes] – asked once, then all of it loads: [want], what of the corridor is not there. */
    data class RouteAsk(val line: List<GeoPoint>, val corridor: List<CellId>, val activity: Activity?, val bytes: Long, val want: List<CellId>)

    /** The open question; null = none. */
    var routeAsk: RouteAsk? = null
        private set
    /** The corridor last answered for and the answer: the same route, changed a little, is not asked about again. */
    private var answered: Pair<Set<CellId>, Boolean>? = RouteAnswer.decode(answers?.stored)
        set(v) { field = v; answers?.stored = RouteAnswer.encode(v) }

    private fun bytesOf(want: List<CellId>): Long = want.sumOf { c -> cells.knownSize(c)?.takeIf { it > 0 } ?: TourCorridor.CELL_BYTES }

    private fun answerFor(corridor: List<CellId>): Boolean? =
        answered?.takeIf { (old, _) -> same(old, corridor) }?.second

    private fun same(old: Set<CellId>, corridor: List<CellId>) = corridor.count { it in old } * 2 >= corridor.size

    /** „Laden“ under the plan's offline line: the answer for this route is yes from now on, also after a „Später“. */
    fun sayYes(line: List<GeoPoint>, activity: Activity?) { corridorOf(line, activity).takeIf { it.isNotEmpty() }?.let { answered = it.toSet() to true; held -= it.toSet() } }

    /** Whether [want] of the [corridor] loads now: below [ASK_BYTES] always, above it as answered; not answered yet = the question opens. */
    private fun mayLoad(line: List<GeoPoint>, corridor: List<CellId>, want: List<CellId>, activity: Activity?, ask: Boolean): Boolean {
        val bytes = bytesOf(want)
        if (!ask || bytes < ASK_BYTES) return true
        answerFor(corridor)?.let { load -> corridor.toSet().let { if (it != answered?.first) answered = it to load }; return load }
        routeAsk = RouteAsk(line, corridor, activity, bytes, want)
        return false
    }

    /** The question answered: Load → everything missing of the corridor is asked for; Later → nothing (a tour loads ahead, T5). */
    fun answerRouteAsk(load: Boolean): CellJob? {
        val a = routeAsk ?: return null
        routeAsk = null
        answered = a.corridor.toSet() to load
        if (load) held -= a.corridor.toSet()
        return if (load) routeComputed(a.line, a.corridor, a.activity) else null
    }

    /**
     * The plan's route settled without a corridor to load ([line] null: cleared, long-route question, Cancel, not
     * routed, routing failed) or with [line]: corridor requests outside it are dropped – nothing new is requested.
     * Returns the dropped cells.
     */
    fun planRoute(line: List<GeoPoint>?, activity: Activity? = null): List<CellId> { routeAsk = null
        return cells.keepCorridor(if (line == null || line.size < 2) emptyList() else corridorOf(line, activity))
    }

    /**
     * T5: on tour, the position [p] is within [AHEAD_M] of the edge of the detailed map → the next cells (NEAR, own-point
     * rule: they load on mobile data – the user is out there). Quiet: no card. Each cell at most every [AHEAD_RETRY_MS].
     * Returns the cells asked for.
     */
    fun onTour(p: GeoPoint): List<CellId> {
        if (!cells.downloadsAvailable) return emptyList()
        val around = cells.cellsAround(p, AHEAD_M)
        cells.markUsed(around)
        val t = now()
        val want = needed(around).filter { c -> lastAhead[c]?.let { t - it >= AHEAD_RETRY_MS } ?: true }
        if (want.isEmpty()) return emptyList()
        want.forEach { lastAhead[it] = t }
        return cells.request(want, CellReason.NEAR, ownPoint = true)
    }

    /**
     * After a route was computed (owner: "at the moment I plan, I want a recent map"): ask the server for a
     * newer version of every installed cell of the corridor – a newer map style (content schema) or newer OSM data
     * (the server rebuilds areas older than its refresh age). Already built → quick download, the map switches (blurred
     * while it loads); to be built → the old map stays until the new one is ready. Each cell at most every
     * [FRESH_CHECK_MS]. Quiet: no card. Returns the cells asked for.
     */
    fun freshenAlong(line: List<GeoPoint>, corridorCells: List<CellId>? = null, activity: Activity? = null): List<CellId> {
        if (!cells.downloadsAvailable || line.size < 2) return emptyList()
        val t = now()
        val inst = cells.installedAmong(corridorCells ?: corridorOf(line, activity))
            .filter { c -> lastFresh[c]?.let { t - it >= FRESH_CHECK_MS } ?: true }
        if (inst.isEmpty()) return emptyList()
        inst.forEach { lastFresh[it] = t }
        return cells.request(inst, CellReason.REFRESH, ownPoint = false)
    }

    companion object {
        /**
         * The card's job after a trigger: a new [next] joins the open card (its cells after the open ones, the first own
         * cell stays first); a finished card ([openDone]) or none is replaced.
         */
        fun merge(open: CellJob?, next: CellJob, openDone: Boolean): CellJob =
            if (open == null || openDone) next
            else CellJob((open.cells + next.cells).distinct(), open.own ?: next.own, open.why)

        /** Points in [after] that were not in [before] (by value): the points the user just set (T1). */
        fun newPoints(before: List<GeoPoint>, after: List<GeoPoint>): List<GeoPoint> {
            val old = before.toHashSet()
            return after.filter { it !in old }.distinct()
        }

        /**
         * A point / near request for [c] still belongs to one of [points] (planned points, the search mark, the
         * position): [c] is among the cells T1 / T3 would ask for there.
         */
        fun nearAny(c: CellId, points: List<GeoPoint>): Boolean = points.any { c in CellId.near(it, NEAR_M) || c in CellId.nearBox(it, NEAR_M) }

        /** Of [cells] (asked for at [p]): the point's own and those within [NEAR_M] – what the user waits for there. */
        fun close(p: GeoPoint, cells: List<CellId>): List<CellId> = cells.filter { CellId.distanceToCell(p, it) <= NEAR_M }

        const val NEAR_M = 5_000.0
        /** Corridor cells this close to the route line are "under the route" (card / loading window), the rest margin. */
        const val ROUTE_M = 1_000.0
        /** A corridor is looked at up to this many regions ([CellId.alongLine]); longer = cut off, never "all there" ([com.onpath.app.domain.OfflineReady]). */
        const val CORRIDOR_LIMIT = 200
        /** A route asks before it loads this much or more (owner: 300 MB). */
        const val ASK_BYTES = 300L * 1_048_576
        const val AHEAD_M = 5_000.0
        const val T3_MAX_ACCURACY_M = 500f
        val FIRST_MAP_MAX_ACCURACY_M = (NEAR_M / 2).toFloat()
        const val AHEAD_RETRY_MS = 30 * 60_000L
        const val FRESH_CHECK_MS = 3600_000L
    }
}
