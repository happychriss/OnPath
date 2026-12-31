package com.onpath.app.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.onpath.app.data.Geo
import com.onpath.app.debug.Problems
import com.onpath.app.debug.launchSafe
import com.onpath.app.domain.AppMode
import com.onpath.app.domain.FarView
import com.onpath.app.domain.PlanCamera
import com.onpath.app.domain.map.MapOrientation
import com.onpath.app.domain.map.Orientation
import com.onpath.app.navigation.QuestionTurn
import com.onpath.app.routing.Activity
import com.onpath.app.routing.GeoPoint
import com.onpath.app.routing.RouteFit
import com.onpath.strings.*
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay

/** What [MapViewSlice] reads of the rest of the app and tells it (main thread). The view model implements it. */
interface MapViewHost {
    val mode: AppMode
    val activity: Activity
    /** The setting „Kartenausrichtung“ (Navigate's start orientation): walking direction up (true) or north up. */
    val headingUp: Boolean
    /** Zoom the map takes when Navigate starts / locate is tapped in Navigate; null once taken. */
    var navStartZoom: Double?
    /** The planned route's line (null = no route). */
    val routePoints: List<GeoPoint>?
    /** The plan's points. */
    val waypoints: List<GeoPoint>
    /** The track shown on the map, if any. */
    val shown: ShownTrack?
    /** The line followed in a tour (null = none). */
    val followLine: List<GeoPoint>?
    /** The followed line as it was started while a new route is followed (null = none / not touring). */
    val navOriginal: List<GeoPoint>?
    /** A tour is recording. */
    val touring: Boolean
    /** A shared place keeps the camera until this elapsed-real-time moment (ms). */
    val keepCameraUntilMs: Long
    /** The detailed map covers [p] (default for test fakes: it does). */
    fun hasDetailedMap(p: GeoPoint): Boolean = true
    /** The dot on the route where a finger is on the elevation profile (null = none). */
    fun highlight(at: GeoPoint?)
    /** The list of route spots closes. */
    fun closeSpots()
    /** The amber piece the map shows. */
    fun spotLine(piece: List<GeoPoint>)
    /** The app is on screen again: the map data is told (T3 in Plan: the next fix checks the own area), sync is asked. */
    fun appReturned(inPlan: Boolean)
    /** The app left the screen (map areas still loading keep going). */
    fun appLeft()
}

/**
 * The map's camera state and what moves it: following the position,
 * free look, compass, locate, the profile scrub in Navigate, the fits ("Show whole route", plan and me, the plan at a
 * moment, the first route, a piece) and the start camera's flags. Every camera effect leaves through [camera]; MapLibre and the `UiEvent` list stay in `:app` (CLAUDE.md "Map camera": while the map follows, the
 * camera is never moved from code – every fit stops following first).
 */
class MapViewSlice(
    private val notices: NoticeBoard,
    private val camera: Camera,
    private val position: Position,
    private val host: MapViewHost,
    private val scope: CoroutineScope,
    /** Milliseconds since boot without deep sleep (the touch stamps and the settle waits). */
    private val uptimeMs: () -> Long,
    /** Milliseconds of real time since boot (the time spent in the background). */
    private val elapsedMs: () -> Long,
) {
    private val mode get() = host.mode

    // --- Navigate orientation + next turn ---
    /** Bumped to turn the map north (MapScreen → MapController.northUp). */
    var northTick by mutableIntStateOf(0)
        private set
    private var northTaken = 0
    /** Each tap turns the map once, never again on a new style (a map loaded during a tour). */
    fun takeNorth(): Boolean = (northTaken != northTick).also { northTaken = northTick }
    /** Bumped when the camera must follow the position again although [followMe] did not change. */
    var recentreTick by mutableIntStateOf(0)
        private set

    /**
     * Locate button (GPS on, permission given): follow the position again. In Navigate also back to the standard
     * follow zoom of the activity (owner, [AppMode.locateZoom]) – also when the map still follows but was
     * pinched; the map takes it while tracking (MapController.ensureStartZoom, no camera move – CLAUDE.md camera rule).
     * Plan: following resumes at the user's zoom; without a detailed map here from farther away ([FarView]).
     */
    fun locate() {
        val zoom = AppMode.locateZoom(mode, host.activity)
        followMe = true
        farEnds()
        if (zoom != null) { host.navStartZoom = zoom; recentreTick++ } else followFar(position.here())
    }

    // --- a place without its detailed map: from farther away until it is there (FarView) ---
    private class Far(val at: GeoPoint, val near: Double, val askedMs: Long)
    /** The far view on the map now; null = none (the map is there, the user or another view took over). */
    private var far: Far? = null
    /** Locate was tapped in Plan without a position: the first one decides ([onFix]). */
    private var locateWaits = false
    /** The camera's zoom where it last came to rest ([cameraRests]). */
    private var restZoom = 0.0
    /** Zoom to take while following in Plan once the detailed map is there; cleared by [followZoomTaken]. */
    private var followNear: Double? = null

    /** The zoom to show [at] with: [normal], or farther away while its detailed map is missing. A new view: an older far one ends. */
    fun zoomFor(at: GeoPoint, normal: Double): Double {
        val detailed = host.hasDetailedMap(at)
        followNear = null
        far = if (detailed) null else Far(at, normal, uptimeMs())
        if (!detailed) Problems.trace("map", "No detailed map there: shown from farther away until it comes")
        return FarView.zoom(normal, detailed)
    }

    /** Following starts in Plan at [here] (null = no position yet: the first one decides, [onFix]). */
    private fun followFar(here: GeoPoint?) {
        locateWaits = here == null
        zoomFor(here ?: return, FarView.positionZoom(restZoom))
        if (far != null) recentreTick++ // also when the map follows already
    }

    /** Zoom following in Plan must take now; null = its own rule (MapController.setCamera). */
    fun planFollowZoom(): Double? = followNear ?: far?.let { FarView.ZOOM }
    fun followZoomTaken() { followNear = null }

    /** The detailed map of the far view's place is on the phone, its zoom ([mapLoaded]) still to come. */
    val nearerComes: Boolean get() = far?.let { host.hasDetailedMap(if (followMe) position.here() ?: it.at else it.at) } == true

    /**
     * The map loaded its style, with the areas on the phone now: when the place seen from farther away has its detailed map,
     * the map goes to the normal zoom, once. While it follows, [planFollowZoom] brings the zoom (never a camera move –
     * CLAUDE.md "Map camera"): call this before the camera mode is set on the new style.
     */
    fun mapLoaded() {
        val f = far ?: return
        val at = if (followMe) position.here() ?: f.at else f.at
        if (!host.hasDetailedMap(at)) return
        far = null
        Problems.trace("map", "The detailed map is there: from the far view to the normal zoom")
        if (followMe) followNear = f.near else camera.centerOn(at, f.near)
    }

    /** The camera came to rest at [zoom]. Zoomed by hand since the far view was asked (also a double tap, no gesture for MapLibre): it stays. */
    fun cameraRests(zoom: Double) {
        restZoom = zoom
        val f = far ?: return
        if (lastMapTouchMs > f.askedMs && kotlin.math.abs(zoom - FarView.ZOOM) > 0.05) farEnds()
    }

    /** The user or another view of the app took the map: no zoom by itself any more. */
    fun farEnds() { far = null; followNear = null; locateWaits = false }

    /** Every position: the first one after a locate tap without any ([followFar]), and free look ([checkFreeLook]). */
    fun onFix(lat: Double, lon: Double) {
        if (locateWaits) { locateWaits = false; if (followMe && mode == AppMode.PLAN) followFar(GeoPoint(lat, lon)) }
        checkFreeLook(lat, lon)
    }

    /** Plan's neutral GPS note after a tap of the user's ([PlanGps]); null = none. [planGpsNoteTick] restarts its time. */
    var planGpsNote by mutableStateOf<PlanGps.Note?>(null)
    var planGpsNoteTick by mutableStateOf(0)
        private set

    /**
     * An edit during a tour needs my position and there is none: in Plan the neutral note (Plan is quiet about GPS, owner
     * 23:35), elsewhere the error box as before.
     */
    fun noPositionForEdit(note: PlanGps.Note, text: org.jetbrains.compose.resources.StringResource) {
        if (mode == AppMode.PLAN) showPlanGpsNote(note) else notices.sayError(Txt.s(text), NoticePlace.MAP)
    }

    fun showPlanGpsNote(note: PlanGps.Note) {
        Problems.trace("gps", "Plan: neutral note ${note.name} after a tap (no GPS warning in Plan)")
        planGpsNote = note; planGpsNoteTick++
    }

    /**
     * The map's orientation (owner, [com.onpath.app.domain.map.MapOrientation]): Plan opens north up (the
     * map's bearing is not stored) and changes with its compass; Navigate starts in the setting each time it is entered. On
     * leaving Navigate Plan takes the orientation Navigate showed last: the map stays as it looked. The setting „Kartenausrichtung“ itself is changed only on the settings page.
     */
    private var planHeadingUp by mutableStateOf(false)
    private var navHeadingUp by mutableStateOf<Boolean?>(null)
    /** The orientation the map shows now: walking direction up (true) or north up. */
    val headingUp: Boolean get() = if (mode == AppMode.NAVIGATE) navShown else planHeadingUp
    private val navShown: Boolean get() = navHeadingUp ?: host.headingUp

    /** Navigate entered (Los geht's, back from Plan during a tour): the setting's orientation, following the position. */
    fun navigateEntered() {
        navHeadingUp = null
        farEnds()
        followMe = true
        Problems.trace("map", "Navigate entered: orientation from the setting (${com.onpath.app.domain.map.MapOrientation.of(host.headingUp)}), following")
    }

    /** Navigate left: Plan goes on in the orientation Navigate showed; its compass choice ends for the next entry. */
    fun navigateLeft() { planHeadingUp = navShown; navHeadingUp = null }

    fun onCompass(mapTurned: Boolean) {
        // Plan's and Navigate's own orientation (owner): this tap changes the shown one, never the setting
        val o = MapOrientation.of(headingUp)
        val hasFix = position.here() != null
        val tap = MapOrientation.tap(o, mapTurned, followMe, hasFix)
        Problems.trace("map", "Compass tap: $o → ${tap.orientation}" + (if (mapTurned) " (map was turned)" else ""))
        if (tap.noFix) {
            // a tap must not do nothing; Plan says it neutrally, no red box (owner – PlanGps)
            PlanGps.compassWithoutFix(mode == AppMode.PLAN)?.let { showPlanGpsNote(it) }
                ?: notices.sayError(Txt.s(Res.string.msg_no_position_turn), NoticePlace.MAP)
            return
        }
        val up = tap.orientation == Orientation.TRAVEL
        if (mode == AppMode.NAVIGATE) navHeadingUp = up else planHeadingUp = up
        // following north up turns the map to north itself; an extra camera move from the app would make MapLibre drop
        // the tracking (it ends tracking on every app camera move) – so either follow again or turn north, never both
        if (tap.follow == true) {
            val starts = !followMe && mode == AppMode.PLAN
            followMe = true; recentreTick++
            if (starts) followFar(position.here())
        }
        if (tap.turnNorth) northTick++
    }

    private var scrubWasFollowing = false
    private var scrubEndJob: Job? = null

    /**
     * Navigate: a finger on the elevation profile (owner): a dot marks that spot on the route and the map shows it
     * (following pauses). After the finger leaves, the dot stays [SCRUB_HOLD_MS], then the map returns to the position.
     */
    fun navScrub(p: GeoPoint) {
        scrubEndJob?.cancel(); scrubEndJob = null
        if (followMe) { scrubWasFollowing = true; followMe = false; Problems.trace("map", "Following paused: finger on the elevation profile") }
        host.highlight(p)
        camera.panTo(p)
    }

    fun navScrubEnd() {
        scrubEndJob?.cancel()
        scrubEndJob = scope.launchSafe("app", "navScrubEnd") {
            delay(SCRUB_HOLD_MS)
            host.highlight(null)
            if (scrubWasFollowing && mode == AppMode.NAVIGATE) { followMe = true; recentreTick++ }
            scrubWasFollowing = false
        }
    }

    /** The app is on screen again (e.g. taken out of the pocket): in Navigate jump back to the own position (owner). */
    fun onReturnToApp() {
        val q = question?.takeIf { mode == AppMode.NAVIGATE && !it.over }
        if (q != null) camera.fit(q.view) // the phone taken out for the open question: the stretch it asks about
        else if (mode == AppMode.NAVIGATE && position.here() != null) { followMe = true; recentreTick++ }
        appOnScreen = true
        host.appReturned(inPlan = mode == AppMode.PLAN) // T3 in Plan: the next usable fix checks the own area
    }

    // --- „Neue Route nehmen?“: the map shows where the two ways differ (Chriss 2026-12-27, [RouteDifference]) ---
    /** The question on screen: what the map shows, when and where it was shown first, the zoom to go back to; [over] = the map is not the question's any more. */
    private class Asked(var view: List<GeoPoint>, val sinceMs: Long, val at: GeoPoint?, val zoom: Double?, var over: Boolean = false)
    private var question: Asked? = null
    fun positionNow(): GeoPoint? = position.here()

    /** A question is open, or its way was computed again: the map shows [view]. Not over a finger, nor once the user or [questionTurn] took the map. */
    fun showQuestion(view: List<GeoPoint>) {
        if (view.isEmpty() || mode != AppMode.NAVIGATE) return
        val q = question
        if (q == null) {
            val touched = lastMapTouchMs > 0 && uptimeMs() - lastMapTouchMs < QUESTION_TOUCH_MS
            question = Asked(view, uptimeMs(), position.here(), restZoom.takeIf { followMe && it > 0 }, over = touched)
            if (touched) return
        } else {
            if (lastMapTouchMs > q.sinceMs || followMe) q.over = true // moved by hand / locate: theirs
            if (q.over) return
            q.view = view
        }
        Problems.trace("map", "Question open: the map shows where the two ways differ")
        followMe = false; freeLookAt = null
        camera.fit(view)
    }

    /** The next turn is [inM] away: riding on towards it brings the map back, the question stays. Standing at a junction does not. */
    fun questionTurn(inM: Double) {
        val q = question?.takeIf { !it.over && inM <= QuestionTurn.nearM(host.activity) } ?: return
        val from = q.at ?: return; val now = position.here() ?: return
        if (Geo.distance(from, now) < QuestionTurn.MOVED_M) return
        backFromQuestion(q, "the next turn is near")
    }

    /** Answered, or gone by itself: back to the position – not from where the user moved the map. */
    fun questionGone() { question?.let { backFromQuestion(it, "the question is gone") }; question = null }

    private fun backFromQuestion(q: Asked, why: String) {
        val moved = !followMe && lastMapTouchMs > q.sinceMs - QUESTION_TOUCH_MS
        val theirs = q.over || followMe || moved
        q.over = true
        // moved by hand: as any free look, it follows again after walking on
        if (moved && mode == AppMode.NAVIGATE) freeLookAt = position.here()
        if (theirs || mode != AppMode.NAVIGATE) return
        Problems.trace("map", "Following again: $why")
        host.navStartZoom = q.zoom ?: AppMode.locateZoom(mode, host.activity)
        followMe = true; recentreTick++
    }

    /**
     * The app left the screen. Map areas still on their way keep loading through MapLoadService (owner),
     * started when they began; otherwise nothing is polled in the background (map-cells.md).
     */
    fun onLeaveApp() { appOnScreen = false; host.appLeft() }

    /** The app is on screen (Compose state: MapHost catches up with newer map data on return). */
    var appOnScreen by mutableStateOf(true)
        private set

    // --- position / camera ---
    var followMe by mutableStateOf(false)

    /**
     * Navigate: where the user turned / moved the map by hand (free look, e.g. to match a mountain range; owner); after
     * walking on [FREE_LOOK_BACK_M] the map follows again by itself, compass / locate at once. null = not looking around.
     */
    var freeLookAt: GeoPoint? = null

    /** Last finger-down on the map (MapHost); a "gesture" without a recent touch is not one. */
    var lastMapTouchMs = 0L
    /** Last section the user asked to see ([showPiece]): like a touch, the first route's fit does not come after it. */
    private var lastPieceMs = 0L

    /**
     * Finger down on the map. Plan with walking direction up: stop turning / following at once, so a route point stays
     * exactly under the finger (a point cannot be held to delete it while the map keeps turning).
     */
    fun onMapTouch() {
        lastMapTouchMs = uptimeMs()
        if (mode == AppMode.PLAN && followMe && headingUp) followMe = false
    }

    /**
     * MapLibre stopped following. It does that for finger gestures and also for every camera move of the app itself
     * (fly to a search result, show a route, profile scrub) – both mean "not following any more". Only a stop right
     * after a real touch starts free look (back to following after walking on); a stop without a touch is not ignored –
     * that would undo the app's own camera moves.
     */
    fun onMapGesture() {
        followMe = false
        val touched = uptimeMs() - lastMapTouchMs <= 1_500
        val loc = position.here()
        freeLookAt = if (touched && mode == AppMode.NAVIGATE && loc != null) GeoPoint(loc.lat, loc.lon) else null
    }

    /** Every fix: back to following after free look once the walker moved on. */
    fun checkFreeLook(lat: Double, lon: Double) {
        val at = freeLookAt ?: return
        if (followMe || mode != AppMode.NAVIGATE) { freeLookAt = null; return }
        if (Geo.distance(at.lat, at.lon, lat, lon) < FREE_LOOK_BACK_M) return
        freeLookAt = null
        followMe = true
        recentreTick++
    }
    /** The start mode (Plan / Navigate) is decided (database checked for an unfinished tour). */
    var startModeKnown by mutableStateOf(false)
    /** The user moved or held the map since the app started (StartCamera never jumps after that). */
    var userMovedMap = false
        set(v) { field = v; if (v) farEnds() }
    /** StartCamera ran (centred or gave up) – reset each time the app comes to the front ([onAppStart]). */
    var startCameraDone = false
    /** Bumped by [onAppStart]: restarts the start-camera check in MapScreen. */
    var startCameraGen by mutableStateOf(0)
        private set

    private var backgroundSince = 0L

    /** App goes to the background (Activity.onStop). */
    fun onAppStop() { backgroundSince = elapsedMs() }

    /**
     * App comes to the front (Activity.onStart): centre on the position again unless something is running – on a
     * real start, or after more than 10 min away (a quick look at Google Maps must not move the map).
     */
    fun onAppStart() {
        val away = if (backgroundSince == 0L) Long.MAX_VALUE else elapsedMs() - backgroundSince
        if (away < 10 * 60_000L) return
        // back after a while with a plan: the plan in front, also during a tour (owner, PlanCamera)
        if (backgroundSince != 0L && mode == AppMode.PLAN && host.waypoints.isNotEmpty()) {
            showPlanWhole(PlanCamera.Moment.BACK_IN_APP); return
        }
        if (host.touring || mode != AppMode.PLAN) return
        // A place was just shared into the app: the map shows it, not the position.
        if (elapsedMs() < host.keepCameraUntilMs) return
        startCameraDone = false; userMovedMap = false; followMe = false; startCameraGen++
    }

    // --- fits ---
    fun hasPlanLine() = (host.routePoints?.size ?: 0) >= 2
    fun hasPlanPoints() = host.waypoints.isNotEmpty()
    fun hasShownLine() = (host.shown?.segments?.sumOf { it.size } ?: 0) >= 2
    fun hasFollowLine() = (host.followLine?.size ?: 0) >= 2

    /**
     * "Show whole route" (map button, owner): following stops first (also free look – it would follow
     * again by itself), then the map shows the whole line and its points north up; in Navigate also where you are – when
     * that is near the route ([RouteFit.nearRoute], owner), else the route alone. In Plan never where you are: locate shows
     * me, this button the plan (owner). A plan of one point: that point, centred like [showPlanWhole] does.
     * Following comes back with the locate button only.
     */
    fun showWholeRoute() {
        val src = WholeRoute.source(mode, hasPlanLine(), hasShownLine(), hasFollowLine(), hasPlanPoints()) ?: return
        val here = position.here()?.takeIf { mode == AppMode.NAVIGATE }?.let { GeoPoint(it.lat, it.lon) }
        val pts = when (src) {
            WholeRoute.Source.SHOWN -> host.shown?.let { t -> WholeRoute.bounds(t.segments, t.waypoints.map { GeoPoint(it.lat, it.lon) }, null) }
            WholeRoute.Source.PLANNED -> WholeRoute.bounds(listOfNotNull(host.routePoints), host.waypoints.toList(), null)
            // with the original while a new route is followed (drawn thin grey)
            WholeRoute.Source.FOLLOWED -> listOfNotNull(host.followLine, host.navOriginal).let { lines ->
                WholeRoute.bounds(lines, emptyList(), here?.takeIf { RouteFit.nearRoute(lines.flatten(), it) })
            }
        } ?: return
        followMe = false
        freeLookAt = null
        farEnds()
        if (src == WholeRoute.Source.PLANNED && pts.size == 1) camera.centerOn(pts[0], PlanCamera.ONE_POINT_ZOOM) else camera.fit(pts)
    }

    /**
     * The whole plan in front at a [PlanCamera.Moment] (owner): once the sheet has settled, the fit of "Show
     * whole route" over the route line and the points (one point: centred) – not when a finger touched the map meanwhile,
     * Plan was left or a track is shown. Following stops first (CLAUDE.md "Map camera").
     */
    fun showPlanWhole(moment: PlanCamera.Moment) {
        val asked = uptimeMs()
        scope.launchSafe("app", "showPlanWhole") {
            delay(WholeRoute.SETTLE_MS)
            val pts = host.waypoints.toList()
            val what = if (mode != AppMode.PLAN) PlanCamera.Show.NOTHING
                else PlanCamera.show(pts.size, touchedSince = lastMapTouchMs > asked, trackShown = host.shown != null)
            if (what == PlanCamera.Show.NOTHING) {
                Problems.trace("map", "Plan not shown whole (${moment.name.lowercase()}): the map was touched, Plan left or nothing to show")
                return@launchSafe
            }
            followMe = false
            freeLookAt = null
            farEnds()
            if (what == PlanCamera.Show.ONE_POINT) camera.centerOn(pts[0], PlanCamera.ONE_POINT_ZOOM)
                else camera.fit(WholeRoute.bounds(listOfNotNull(host.routePoints), pts, null))
            Problems.trace("map", "Plan shown whole (${moment.name.lowercase()}, ${pts.size} points)")
        }
    }

    /**
     * The plan's first route is there: the map shows it whole – the same fit as "Show whole route" (north up, the
     * [FitPaddingRule] padding), once the sheet has grown to its route size. Not when the user took the map meanwhile,
     * left Plan or the route changed again. Following stops first (CLAUDE.md "Map camera").
     */
    fun fitFirstRoute(line: List<GeoPoint>, pts: List<GeoPoint>, extraMs: Long = 0L) {
        val asked = uptimeMs()
        scope.launchSafe("app", "fitFirstRoute") {
            delay(WholeRoute.SETTLE_MS + extraMs)
            if (!WholeRoute.fitsFirstRoute(lastMapTouchMs > asked || lastPieceMs > asked, mode, host.shown != null, host.routePoints == line)) {
                Problems.trace("map", "First route not fitted: the map was touched or the plan moved on")
                return@launchSafe
            }
            followMe = false
            freeLookAt = null
            farEnds()
            camera.fit(WholeRoute.bounds(listOf(line), pts, null))
        }
    }

    /** One section on the map (a spot of the list, the way to a point not reached): drawn amber, the map goes there. */
    fun showPiece(piece: List<GeoPoint>, center: Pair<GeoPoint, Double>?) {
        host.closeSpots()
        followMe = false
        farEnds()
        lastPieceMs = uptimeMs()
        host.spotLine(piece)
        if (center != null) camera.centerOn(center.first, center.second) else camera.fit(piece)
    }

    private companion object {
        /** Navigate profile scrubbing: how long the dot and the map stay at the spot after the finger leaves (ms). */
        const val SCRUB_HOLD_MS = 4000L
        /** A question that comes while a finger moves the map (this recent) does not take it away. */
        const val QUESTION_TOUCH_MS = 3000L
        /** Free look in Navigate ends after walking this far from where the map was turned / moved by hand. */
        const val FREE_LOOK_BACK_M = 25.0
    }
}
