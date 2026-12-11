package com.onpath.app.ui.sync

import com.onpath.app.data.Tour
import com.onpath.app.data.TourKind
import com.onpath.app.debug.Problems
import com.onpath.app.debug.launchSafe
import com.onpath.app.gpx.TrackPoint
import com.onpath.app.plansync.SyncRouting
import com.onpath.app.plansync.SyncedRouting
import com.onpath.app.routing.Activity
import com.onpath.app.routing.GeoPoint
import com.onpath.app.routing.Planner
import com.onpath.app.routing.RouteCancel
import com.onpath.app.routing.RouterGate
import com.onpath.app.routing.inBackground
import com.onpath.app.ui.plan.PlanDocument
import com.onpath.app.ui.plan.PlanRouteSlice
import com.onpath.app.ui.routes.PlannedRow
import com.onpath.app.ui.routes.SaveStore
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/** What [SyncedRoutingSlice] asks of the app: the sync's files, the lists, the backup (everything else is a store or a slice). */
interface SyncedRoutingHost {
    /** `PlanSync.opened`: reads the sync files, background only; null = not a synced plan. */
    fun opened(uuid: String, points: List<GeoPoint>): SyncRouting.Opened?
    /** Newer routing data for these tiles now (quiet, throttled, never during a tour – the view model's rules). */
    fun refreshRoutingTiles(tiles: List<String>, why: String)
    /** My routes read again. */
    fun refreshTours()
    /** The open plan is (not) a saved route: "Saved as …" (the plan's link, the followed copy). */
    fun setSaved(name: String?, id: Long, points: List<GeoPoint>?)
    /** The route changed in the database: the backup of it. */
    fun tourChanged(id: Long)
    /** Routing data along [points] is wanted (a plan from the browser could not be routed yet). */
    fun loadRoutingData(points: List<GeoPoint>) = Unit
}

/**
 * Routes that come from the browser, on the phone (cut out of `AppViewModel`, rebuild phase 2 piece 15; the rule about what
 * may be stored is [SyncedRouting.storable], when a pass runs is [SyncDriver]): the routing of the plans that came
 * ([routeSyncedPlans], on the background routing dispatcher; the ones without routing data wait for the data and are routed
 * by [routeWaiting]), what opening a synced plan says ([syncRoutingCheck]: the log, tiles to check) and the open plan
 * following its saved route when the browser renamed or deleted it ([followSyncedSavedPlan]).
 */
class SyncedRoutingSlice(
    private val plan: PlanDocument,
    private val planRoute: PlanRouteSlice,
    private val store: SaveStore,
    private val host: SyncedRoutingHost,
    private val scope: CoroutineScope,
    private val io: CoroutineDispatcher,
    /** The router's gate (rule 1: the user first): this routing is background work and gives way. */
    private val gate: RouterGate = RouterGate.shared,
    /** Returns when the router is free for background work again ([RouterGate.free]); the routes that gave way go on then. */
    private val routerFree: suspend () -> Unit = { do delay(RESUME_POLL_MS) while (!gate.free) },
) {
    /**
     * A saved route opened as the plan: when it is a synced plan, a log line if the browser routed it with another
     * fingerprint (no line on screen, Chriss 2026-11-29), and its tiles checked for newer routing data (field 8 newer than the phone's, or without field 8
     * older than 7 days – plansync/SyncRouting.opened).
     */
    fun syncRoutingCheck(t: Tour, pts: List<GeoPoint>) {
        if (t.uuid.isEmpty()) return
        scope.launchSafe("app", "syncRoutingCheck") {
            val o = withContext(io) {
                try { host.opened(t.uuid, pts) } catch (e: Exception) {
                    Problems.warn("sync", "Routing of the opened synced plan not compared", e); null
                }
            } ?: return@launchSafe
            if (plan.linkId != t.id || plan.points.toList() != pts) return@launchSafe // another plan or edited meanwhile
            if (o.otherRouting) Problems.info("sync", "Opened plan was routed in the browser with another routing fingerprint")
            if (o.refresh.isNotEmpty()) host.refreshRoutingTiles(o.refresh, "opened a synced plan")
        }
    }

    /** The open plan's saved route was renamed or deleted from the browser: "Saved as …" follows (like Rename / Delete). */
    fun followSyncedSavedPlan() {
        val id = plan.linkId.takeIf { it >= 0 } ?: return
        scope.launchSafe("app", "followSyncedSavedPlan") {
            // a database error is not "deleted": the plan stays linked (review Arch 9)
            val read = withContext(io) { runCatching { store.getTour(id) } }
            val t = read.getOrElse { Problems.warn("db", "Saved route not read after a browser change; the plan stays linked", it); return@launchSafe }
            if (plan.linkId != id) return@launchSafe
            if (t == null || t.deletedMs != null) host.setSaved(null, -1, null) else if (t.name != plan.linkName) plan.relinking { host.setSaved(t.name, id, plan.savedPoints) } // a rename is no save
        }
    }

    /** Routes from the browser that waited for routing data (review routing M5): routed again when data arrives. */
    private val syncRoutingLater = LinkedHashSet<Long>()

    /** Routes that gave way to a user route (rule 1), with who hears their stored line: routed on when the router is free. */
    private val gaveWay = LinkedHashMap<Long, (Long) -> Unit>()
    /** How often each route gave way so far (main thread; gone when its line is stored). */
    private val gaveWayTimes = HashMap<Long, Int>()
    private var resumeJob: Job? = null

    /** [ids] gave way: they wait for a free router ([routerFree]), then they are routed again (finished legs come from the leg cache). */
    private fun giveWay(ids: List<Long>, routed: (Long) -> Unit) {
        ids.forEach { gaveWay.putIfAbsent(it, routed) }
        if (resumeJob?.isActive == true) return
        resumeJob = scope.launchSafe("app", "routeSyncedPlansLater") {
            routerFree()
            val later = gaveWay.toList(); gaveWay.clear()
            Problems.trace("sync", "Router free again: ${later.size} route(s) from the browser routed on")
            later.groupBy({ it.second }, { it.first }).forEach { (hear, ids) -> routeSyncedPlans(ids, hear) }
        }
    }

    /** Routing data arrived (after the batch): the routes that waited for it are routed now. */
    fun routeWaiting() {
        if (syncRoutingLater.isNotEmpty()) { val later = syncRoutingLater.toList(); syncRoutingLater.clear(); routeSyncedPlans(later) }
    }

    /**
     * Routes from the browser are saved with their points as the line; here they get the real route (the router, the
     * pace) like a route saved on the phone. No routing data there yet: the points stay, the data is asked for
     * ([SyncedRoutingHost.loadRoutingData]) and the route is routed when it arrives ([routeWaiting]) or when it is opened.
     * [routed] hears each route whose line was stored (a trip from a plan link: its open day sheet follows).
     * Background work (rule 1, [RouterGate]; S10 field case 0.18.19: an 877-km trip held the router ~8 min, the user's
     * route waited ~23 s): it gives way as soon as the user asks for a route – its cancel fires, finished legs stay in the
     * leg cache, nothing is stored or taken for missing data – and goes on when the router is free ([giveWay]).
     */
    fun routeSyncedPlans(ids: List<Long>, routed: (Long) -> Unit = {}) {
        if (ids.isEmpty()) return
        scope.launchSafe("app", "routeSyncedPlans") {
            val all = ids.distinct()
            for ((k, id) in all.withIndex()) {
                // the user has the router (a plan, a day, a re-route on a tour): these wait, nothing is started to be cancelled
                if (!gate.free) { giveWay(all.drop(k), routed); break }
                val t = withContext(io) {
                    runCatching { store.getTour(id) }.onFailure { Problems.warn("db", "A route from the browser not read; routed when opened", it) }.getOrNull()
                } ?: continue
                if (t.kind != TourKind.PLANNED || t.waypoints.size < 2 || t.deletedMs != null) continue
                // a trip the browser worked out (its day numbers + overview line still belong to it): never routed whole here –
                // only the day that is opened (night decision 2026-12-04, route-not-ready)
                if (com.onpath.app.plansync.RouteItems.browserTrip(t)) {
                    Problems.trace("sync", "Trip \"${t.name}\" from the browser has its day numbers and overview line – not routed whole, only the opened day")
                    continue
                }
                // a route without days beyond the phone's 300 km: routed only when it is opened, after the question over the whole
                // route – never minutes in the background unasked (field 2026-12-09, Pixel 7: 2 936 km routed twice; captain variant A)
                if (com.onpath.app.plansync.SyncedRouting.routedWhenOpened(t)) {
                    Problems.trace("sync", "Route \"${t.name}\" from the browser is longer than the phone routes in the background – points kept, routed when opened")
                    continue
                }
                val act = planRoute.activityOrNull(t.activity) ?: Activity.HIKE
                val pts = t.waypoints.map { GeoPoint(it.lat, it.lon) }
                // an unknown activity is routed as a hike: detour points that lie on another profile do not count and are not stored
                val anchors = com.onpath.app.routing.AnchorSet.of(t.anchors, planRoute.activityOrNull(t.activity), t.sac).forProfile(act, t.sac)
                val f = planRoute.planFactors(act)
                // background work (rule 1): its own cancel, fired by the router's gate as soon as the user asks for a route
                val cancel = RouteCancel()
                val r = withContext(planRoute.threads.background) {
                    try {
                        val eng = planRoute.routingEngine(t.trails)
                        if (eng is com.onpath.app.routing.StraightLineEngine) null
                        else planRoute.withModelTime(Planner(eng.inBackground(), cancel, legs = planRoute.legCacheOf(t.trails)).plan(com.onpath.app.routing.PlanAnchors.expand(pts, anchors, t.pinned), act, t.sac), act, f)
                    } catch (e: Exception) {
                        // expected when cancelled: it gave way to the user (said below, with its count) – finished legs are in the leg cache
                        if (!cancel.isCancelled) Problems.warn("sync", "A route from the browser could not be routed; it keeps its points until opened", e)
                        null
                    }
                }
                if (r == null && cancel.isCancelled) {
                    // never a silent endless restart: each time is said with its count (a leg that gave way starts again from zero)
                    val n = (gaveWayTimes[id] ?: 0) + 1; gaveWayTimes[id] = n
                    Problems.info("sync", "Route \"${t.name}\" from the browser gave way to a user route ($n×) – routed on when the router is free")
                    giveWay(all.drop(k), routed); break
                }
                if (r == null) continue
                // no routing data there yet (straight legs): keep the points, route it when the data arrives (review M5)
                if (!SyncedRouting.storable(r)) {
                    Problems.trace("sync", "Route \"${t.name}\" from the browser: no routing data there yet – points kept, routed later")
                    syncRoutingLater += id
                    host.loadRoutingData(com.onpath.app.routing.PlanAnchors.expand(pts, anchors, t.pinned).points)
                    continue
                }
                val ok = withContext(io) {
                    try {
                        // changed again meanwhile (a newer sync, or the user's own save of another activity / T level / pins
                        // with the same stops): leave it as it is – the write would put the old values back
                        val now = store.getTour(id)
                        // a browser entry with numbers for this trip came meanwhile: it wins quietly (captain 2026-12-05)
                        now != null && !com.onpath.app.plansync.RouteItems.browserTrip(now) && now.waypoints == t.waypoints && now.activity == t.activity && now.sac == t.sac && now.pinned == t.pinned && now.anchors == t.anchors && now.trails == t.trails &&
                            store.replacePlanned(id, PlannedRow(act.name, t.sac, r.distanceM, r.ascentM, r.descentM,
                            r.durationS, listOf(r.points.map { TrackPoint.of(it) }), t.waypoints, t.pinned,
                            planRoute.difficultyOf(r, act), anchors = anchors,
                            // a routed line replaces an overview line: its mark and the planner's numbers go with it
                            days = now.days?.takeIf { it.overviewLine || it.dayKeys != null || it.routePending }?.withoutDerived()))
                            .also { if (it) { planRoute.plannedTimes.remove(id); planRoute.storePlanTimes(id, r, act) } }
                    } catch (e: Exception) { Problems.error("db", "A routed route from the browser could not be saved", e); false }
                }
                if (ok) Problems.trace("sync", "Route \"${t.name}\" from the browser routed and stored (${"%.1f".format(java.util.Locale.ROOT, r.distanceM / 1000)} km)")
                if (ok) { gaveWayTimes.remove(id)?.let { Problems.info("sync", "Route \"${t.name}\" from the browser routed after giving way $it×") }; host.tourChanged(id); routed(id) }
            }
            host.refreshTours()
        }
    }

    private companion object {
        /** How often routes that gave way look whether the router is free again (ms); the first look is after one period. */
        const val RESUME_POLL_MS = 1_000L
    }
}
