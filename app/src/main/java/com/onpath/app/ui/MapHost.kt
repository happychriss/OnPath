package com.onpath.app.ui

import com.onpath.app.debug.FrameJankMeter
import com.onpath.app.debug.FrameStats
import com.onpath.app.debug.Health
import com.onpath.app.debug.MapFpsTrial
import com.onpath.app.debug.MapFramePace
import com.onpath.app.debug.MapJank
import com.onpath.app.domain.HoldHint
import com.onpath.app.domain.MapGestures
import com.onpath.app.domain.MapHostView
import com.onpath.app.domain.OwnedRef
import com.onpath.app.domain.PlaceAddMenu
import com.onpath.app.domain.PointDrag
import kotlinx.coroutines.launch
import androidx.compose.ui.unit.dp
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import android.view.MotionEvent
import kotlin.math.hypot
import android.graphics.PointF
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.onpath.app.map.CandidateMarker
import com.onpath.app.map.MapController
import com.onpath.app.map.MapGlide
import com.onpath.app.map.MapMemory
import com.onpath.app.map.ReliefAuto
import com.onpath.app.map.StillPicture
import com.onpath.app.map.StyleLoader
import com.onpath.app.poi.Poi
import com.onpath.app.poi.PoiHit
import com.onpath.app.poi.ShownPois
import com.onpath.app.routing.GeoPoint
import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapView
import com.onpath.app.debug.Problems
import org.maplibre.android.maps.Style

/**
 * MapLibre MapView inside Compose with correct lifecycle forwarding.
 * Calls [onReady] once the style is loaded and the app layers exist.
 */
@Composable
fun MapHost(
    vm: AppViewModel,
    topInsetPx: Int,
    onReady: (MapController) -> Unit,
    onCamera: (MapLibreMap) -> Unit,
    modifier: Modifier = Modifier,
    /** The tap's pill – the screen draws it over everything on the map (owner). */
    holdPill: HoldPillState = remember { HoldPillState() },
) {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val mapView = remember {
        MapView(context).apply {
            onCreate(null)
            MapFpsTrial.limit(context)?.let { setMaximumFps(it) }
        }
    }
    /** This host's own map state: what it shows, its reload (another activity's host may live at the same time). */
    val host = remember { MapHostView() }
    /** This host's controller (touch handling never uses another host's). */
    val myCtrl = remember { arrayOfNulls<MapController>(1) }
    /** The style JSON is built off the main thread (assets, disk checks, JSON per reload). */
    val styleScope = androidx.compose.runtime.rememberCoroutineScope()
    /** Theme of this host's loaded style. */
    val myTheme = remember { arrayOfNulls<String>(1) }
    // the POIs the map shows, read once the map is idle after a camera stop / reload: a tap / hold never asks MapLibre
    // (it waits for the render thread – 1447 ms in central London, owner's Pixel)
    val shownPois = remember { ShownPois() }
    // No frame-rate cap (owner): the map runs at the display's full rate while you look at it.
    // Power is saved where nothing is seen – screen off, pocket, background (docs/design/battery-audit.md).
    // Plan mode: only a short hold (HOLD_MS) does something, so stray taps never change the plan.
    val hold = remember { HoldTracker() }
    // a hold that vibrated is never lost (MapGestures.ArmedHold, owner)
    val armedHold = remember { MapGestures.ArmedHold() }
    // a held plan point slides with the finger (PointDrag): the press, and the point in the air
    val pointPress = remember { PointDrag.Press() }
    val pointAir = remember { PointInAir(vm) }
    val touchSlopPx = remember(context) { android.view.ViewConfiguration.get(context).scaledTouchSlop.toFloat() }
    val holdAt = remember { mutableStateOf<Offset?>(null) }
    val holdBuzz = remember { mutableStateOf(MapGestures.Buzz.NONE) }
    // the hold is long enough: on a plan point that may move it vibrates and the press is the point's from here on – the map
    // lets go of it (no pan, no long click of its own). False: no such point, or it has the press already
    fun takePoint(): Boolean {
        if (!pointPress.armed()) return false
        val t = android.os.SystemClock.uptimeMillis()
        MotionEvent.obtain(t, t, MotionEvent.ACTION_CANCEL, 0f, 0f, 0).let { mapView.onTouchEvent(it); it.recycle() }
        Haptics.play(mapView.context, holdBuzz.value, vm.settingsSlice.settings.planVibrate)
        return true
    }

    DisposableEffect(lifecycle, mapView) {
        var started = false
        var resumed = false
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                // timed (0.5–0.8 s main-thread stalls at onStop / on return; MapLibre's GL thread is waited for
                // here) – a slow call says so in the log, with how long it took
                Lifecycle.Event.ON_START -> { MapLifecycleTiming.timed("onStart") { mapView.onStart() }; started = true; vm.map.onReturnToApp() }
                Lifecycle.Event.ON_RESUME -> { MapLifecycleTiming.timed("onResume") { mapView.onResume() }; resumed = true }
                Lifecycle.Event.ON_PAUSE -> { MapLifecycleTiming.timed("onPause") { mapView.onPause() }; resumed = false }
                Lifecycle.Event.ON_STOP -> { MapLifecycleTiming.timed("onStop") { mapView.onStop() }; started = false; vm.map.onLeaveApp() }
                else -> {}
            }
        }
        lifecycle.addObserver(observer)
        // Android says the app is hidden or memory runs low: free the map's tile caches (MapMemory)
        val trim = object : android.content.ComponentCallbacks2 {
            override fun onTrimMemory(level: Int) {
                if (!MapMemory.freesCaches(level)) return
                Problems.trace("map", "Map tile caches freed (trim level $level), native heap " +
                    "${android.os.Debug.getNativeHeapAllocatedSize() / 1_048_576} MB before")
                mapView.onLowMemory()
            }
            @Deprecated("Deprecated in Java")
            override fun onLowMemory() {
                Problems.trace("map", "Map tile caches freed (low memory)")
                mapView.onLowMemory()
            }
            override fun onConfigurationChanged(newConfig: android.content.res.Configuration) {}
        }
        context.applicationContext.registerComponentCallbacks(trim)
        onDispose {
            context.applicationContext.unregisterComponentCallbacks(trim)
            lifecycle.removeObserver(observer)
            if (resumed) mapView.onPause()
            if (started) mapView.onStop()
            mapView.onDestroy()
        }
    }

    DisposableEffect(mapView) {
        // frame times of each map gesture → events log, problem report, the relief rule (ReliefAuto, owner)
        val gestureFrames = context.findActivity()?.window?.let { w -> MapGestureFrames(w, vm.settingsSlice::mapGestureMeasured) }
        var idleListener: MapView.OnDidBecomeIdleListener? = null
        var frameListener: MapView.OnDidFinishRenderingFrameListener? = null
        var lostFrames: com.onpath.app.map.LostFrames? = null
        /** The path names above their paths, for the style on the map. */
        var nameLines: com.onpath.app.map.NameLineLayer? = null
        /** Lies over the map while a freshly loaded detailed map is drawn below it, then fades (F-MAP-15). */
        var overReload: StillPicture? = null
        mapView.getMapAsync { map ->
            val rest = com.onpath.app.map.MapRest(mapView, moves = { myCtrl[0]?.flights?.flying == true || vm.map.nearerComes }) { vm.mapData.onMapRests() }
            idleListener = MapView.OnDidBecomeIdleListener { rest.idle(); shownPois.onMapIdle(map, mapView); nameLines?.update(map) }.also { mapView.addOnDidBecomeIdleListener(it) }
            frameListener = MapView.OnDidFinishRenderingFrameListener { fully, encodeS, drawS ->
                gestureFrames?.frame(encodeS + drawS)
                rest.frame(fully)
                shownPois.onMapFrame(map, mapView, fully); if (fully) nameLines?.frame(map)
            }
                .also { mapView.addOnDidFinishRenderingFrameListener(it) }
            lostFrames = com.onpath.app.map.LostFrames(mapView, map)
            val (lat, lon, zoom) = vm.initialCamera()
            map.cameraPosition = CameraPosition.Builder().target(LatLng(lat, lon)).zoom(zoom).build()
            map.setMinZoomPreference(3.0)
            map.setMaxZoomPreference(18.0)
            map.uiSettings.apply {
                isCompassEnabled = false // our compass is in the map controls (MapFooter), always shown
                isLogoEnabled = false
                isAttributionEnabled = false
                isRotateGesturesEnabled = true
                isTiltGesturesEnabled = false
            }
            MapGlide.setUp(map)
            var fallbackUsed = false
            val picture = StillPicture(map, mapView).also { overReload = it }
            fun setStyle(json: String) {
                val loadedFrom = StyleLoader.lastMapDir
                host.loading(loadedFrom ?: vm.dataFiles.dir)
                val t0 = android.os.SystemClock.elapsedRealtime()
                val n = ++styleLoads
                // asked and done are both in the event log (a load that never finishes is visible there)
                Problems.trace("map", "Style load #$n asked (${loadedFrom?.name ?: "data folder"})")
                shownPois.styleChanged()
                myCtrl[0]?.flights?.detail?.now() // no listener and no picture of the old style stays
                map.setStyle(Style.Builder().fromJson(json)) { style ->
                    // each load in the event log with the native heap (it can grow per reload)
                    Problems.trace("map", "Style load #$n (${loadedFrom?.name ?: "data folder"}): " +
                        "${android.os.SystemClock.elapsedRealtime() - t0} ms, native heap " +
                        "${android.os.Debug.getNativeHeapAllocatedSize() / 1_048_576} MB")
                    Health.noteStyleLoad(n, loadedFrom?.name, MapMemory.geoJsonBytes(style))
                    vm.mapData.onMapStyleLoaded(loadedFrom)
                    shownPois.styleLoaded(map)
                    nameLines = com.onpath.app.map.NameLineLayer(style)
                    try {
                        val c = MapController(context, map, style, myCtrl[0]?.takeIf { it.map === map }).also { it.flights.detail.view = mapView }
                        myCtrl[0] = c
                        ctrlRef.set(host, c)
                        onReady(c)
                        picture.fadeWhenDrawn()
                    } catch (e: Exception) {
                        Problems.error("map", "Map setup failed after the style loaded (app layers missing)", e)
                    }
                }
            }
            // A reload: the old style's file GeoJSON (the POIs' native index) is emptied and freed with a frame or two
            // before the new style is set – else MapLibre holds it beside the new one (MapMemory). A newer load during
            // that wait wins: the older one is then dropped (it would replace the newer style).
            var loadSeq = 0
            fun load(json: String) {
                val seq = ++loadSeq
                val old = myCtrl[0]?.style
                val freed = old?.let { MapMemory.releaseFileGeoJson(it) } ?: 0
                if (freed == 0) setStyle(json)
                else MapMemory.afterFrames(mapView, map) { if (!host.isGone && seq == loadSeq) setStyle(json) }
            }
            // what the style needs is read here (main thread); the JSON is built on IO and set back on main – a newer
            // reload wins (an older build that finishes later is dropped)
            var buildSeq = 0
            fun reloadStyle() {
                val dataDir = vm.dataFiles.dir; val theme = vm.settingsSlice.settings.mapTheme; val mapDir = vm.dataFiles.mapDir()
                val cover = vm.mapData.detailedAreas(); val dev = vm.settingsSlice.devToolsShown; val packages = vm.mapData.packageAreas()
                val seq = ++buildSeq
                styleScope.launch {
                    val json = try {
                        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                            StyleLoader.load(context, dataDir, theme, mapDir, cover, dev, packages)
                        }
                    } catch (e: Exception) {
                        Problems.error("map", "Map style could not be built; the minimal style is used", e)
                        StyleLoader.fallback(mapDir)
                    }
                    if (seq != buildSeq || host.isGone) return@launch
                    // new areas on the map on screen: they come in softly; a theme or the first map is there at once
                    val soft = host.behind(mapDir) && lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED) &&
                        android.animation.ValueAnimator.areAnimatorsEnabled() && !ReliefAuto.stutters(MapJank.tally.recent())
                    if (soft) picture.lay { if (seq == buildSeq && !host.isGone) load(json) } else { picture.end(); load(json) }
                }
            }
            map.addOnCameraIdleListener {
                nameLines?.cameraRests()
                shownPois.cameraIdle(map)
                val c = map.cameraPosition
                c.target?.let { vm.saveCamera(it.latitude, it.longitude, c.zoom) }
                vm.map.cameraRests(c.zoom)
                vm.mapGesture(false)
                vm.mapData.mapRests(c.target?.let { com.onpath.app.cells.CellId.at(com.onpath.app.routing.GeoPoint(it.latitude, it.longitude)) })
                gestureFrames?.idle()
                vm.searchFlow.cameraIdle()
                onCamera(map)
            }
            map.addOnCameraMoveListener { onCamera(map) }
            // The user moved the map: the start camera (StartCamera) must not jump to the position any more.
            map.addOnCameraMoveStartedListener { reason ->
                shownPois.cameraMoveStarted(byFinger = reason == MapLibreMap.OnCameraMoveStartedListener.REASON_API_GESTURE)
                if (reason == MapLibreMap.OnCameraMoveStartedListener.REASON_API_GESTURE) {
                    vm.map.userMovedMap = true; vm.mapGesture(true); gestureFrames?.started(); nameLines?.fingerMoves()
                }
            }
            // a pinch makes the gesture a zoom (else a pan – moving / turning the map)
            val pinch = MapGlide.Pinch(map)
            map.addOnScaleListener(object : MapLibreMap.OnScaleListener {
                override fun onScaleBegin(detector: org.maplibre.android.gestures.StandardScaleGestureDetector) { gestureFrames?.zoomed(); pinch.begin(detector) }
                override fun onScale(detector: org.maplibre.android.gestures.StandardScaleGestureDetector) = pinch.moved(detector)
                override fun onScaleEnd(detector: org.maplibre.android.gestures.StandardScaleGestureDetector) = pinch.end(detector)
            })
            // One rule table for every press (MapGestures, hold only): marker > my position > POI > route line / empty map.
            // The route point under the finger, decided at finger-down (what the user aimed at, before anything can
            // move the map – else holding a point can add a new one instead of opening its menu).
            var downMarker = -1
            // A press on my position dot (MapGestures.onPosition, owner): false while the dot is not on the map.
            fun onPositionDot(at: PointF): Boolean {
                val c = myCtrl[0] ?: return false
                val loc = try {
                    map.locationComponent.takeIf { it.isLocationComponentActivated && it.isLocationComponentEnabled }?.lastKnownLocation
                } catch (e: Exception) { Problems.warn("map", "Position dot unknown for a hold – decided without it", e); null } ?: return false
                val dot = c.toScreen(GeoPoint(loc.latitude, loc.longitude)) ?: return false
                return MapGestures.onPosition(dot.x, dot.y, at.x, at.y, c.dpToPx(MapGestures.POSITION_RADIUS_DP))
            }
            fun handlePress(ll: LatLng, press: MapGestures.Press, note: PoiHit.PressNote, down: Int): Boolean {
                val c = myCtrl[0]
                val screen = try { map.projection.toScreenLocation(ll) } catch (e: Exception) {
                    Problems.warn("map", "Map press ignored: screen position unknown", e)
                    shownPois.pressEnded(note, "noScreen"); return false
                }
                if (vm.routePeek) { shownPois.pressEnded(note, "routePeek"); return true } // peeking at the map: no edits
                // the round-trip search waits in its window (owner): a press neither ends it nor sets a point
                if (vm.suggest.searching) {
                    Problems.trace("map", "Press ignored: round-trip search runs")
                    shownPois.pressEnded(note, "searchRuns"); return true
                }
                // A hold works on this spot: the start camera must not jump to a late first GPS fix any more – that
                // would close the menu just opened ("held spot left the visible map").
                if (press == MapGestures.Press.HOLD) { vm.map.userMovedMap = true; vm.tapHoldHint = false }
                val edit = vm.canEditMap
                val pts = vm.plan.points.toList()
                val toScreen: (GeoPoint) -> Pair<Float, Float>? = { p -> c?.toScreen(p)?.let { it.x to it.y } }
                val marker = if (!edit || c == null) -1 else MapGestures.markerUnderFinger(pts, toScreen, screen.x, screen.y,
                    press, down, c.dpToPx(MapGestures.MARKER_RADIUS_DP))
                val dpOf: (Int) -> Int? = { i -> pts.getOrNull(i)?.let { p -> c?.toScreen(p)?.let { (kotlin.math.hypot(it.x - screen.x, it.y - screen.y) / c.dpToPx(1f)).toInt() } } }
                if (press == MapGestures.Press.HOLD && edit && c != null) {
                    // every hold in Plan goes into Diagnostics, each as its own line (core feature C1)
                    val near = pts.indices.minByOrNull { i -> c.toScreen(pts[i])?.let { kotlin.math.hypot(it.x - screen.x, it.y - screen.y) } ?: Float.MAX_VALUE }
                    Problems.trace("map", "Hold: marker ${marker + 1}, finger-down ${down + 1}, nearest point " +
                        "${near?.plus(1)} at ${near?.let(dpOf)} dp, ${pts.size} points (${c.drawnWaypointCount()} drawn), " +
                        "follow ${vm.map.followMe}, bearing ${map.cameraPosition.bearing.toInt()}°, menu open ${vm.placeMenus.mapOverlayOpen}")
                }
                // A marked search result (pin) counts as a POI: holding it – the place or the pin's head – opens the POI menu.
                val mark = vm.searchFlow.searchMark?.takeIf { m ->
                    c?.toScreen(GeoPoint(m.lat, m.lon))?.let { s ->
                        val dp = c.dpToPx(1f)
                        CandidateMarker.hit((screen.x - s.x) / dp, (screen.y - s.y) / dp)
                    } == true
                }
                // ~24 dp around the planned line counts as "on the line" (smart insertion into that leg).
                val snap = c?.let { it.dpToPx(PlaceAddMenu.LINE_SNAP_DP.toFloat()) * it.metersPerPixel() } ?: 30.0
                val p = GeoPoint(ll.latitude, ll.longitude)
                fun count(a: MapGestures.Action) { if (HoldHint.counts(press, a)) vm.prefs.holdsDone = HoldHint.next(vm.prefs.holdsDone) }
                fun run(a: MapGestures.Action, poi: Poi?): Boolean = when (a) {
                    is MapGestures.Action.PointMenu -> { vm.placeMenus.openPointMenu(a.index, dpOf(a.index)); true }
                    MapGestures.Action.PoiMenu -> { poi?.let { vm.placeMenus.openPoiMenu(it, snap) }; true }
                    MapGestures.Action.FirstPointMenu -> { vm.placeAdd.openFirstPointMenu(p); true }
                    // set at once in a clear case, the small „Als Stopp“ / „Als Ziel“ menu in doubt (owner)
                    MapGestures.Action.AddPoint -> { vm.placeAdd.holdOnMap(p, snap); true }
                    MapGestures.Action.CloseMenu -> { vm.placeMenus.closeMapOverlays(if (press == MapGestures.Press.TAP) "tap outside" else "hold outside"); true }
                    MapGestures.Action.PoiDetails -> {
                        if (vm.placeMenus.mapOverlayOpen) vm.placeMenus.closeMapOverlays("tap on a POI (its details instead)")
                        vm.selectedPoi = poi; true
                    }
                    MapGestures.Action.None -> {
                        // a tap on the open map in Plan: "hold to set a point here" in the sheet (owner)
                        if (MapGestures.tapShowsHoldHint(edit, press, MapGestures.Action.None, poi != null, marker, pts.isEmpty())) vm.showTapHoldHint()
                        // a short tap on the world map where there is no detailed map: ask to load it
                        if (press == MapGestures.Press.TAP && poi == null) vm.mapData.mapTapped(p)
                        // an empty plan, where a tap did nothing: the pill at the spot until it is learned (HoldHint)
                        if (HoldHint.pillOnTap(edit, press, a, poi != null, marker, pts.isEmpty(),
                                vm.mapData.loadAsk != null || vm.mapData.sizeAsk.tapWaits, vm.prefs.holdsDone)) holdPill.show(Offset(screen.x, screen.y))
                        edit
                    }
                }
                val menuAtPress = vm.placeMenus.mapOverlayOpen
                // the finger on my position dot: a hold there is my position's, never a POI's beside it (owner)
                val atDot = press == MapGestures.Press.HOLD && onPositionDot(screen)
                fun decideOn(hit: Boolean, planEmpty: Boolean) = MapGestures.decide(edit, press, menuAtPress, marker, hit, planEmpty, atDot)
                fun decide(hit: Boolean) = decideOn(hit, vm.plan.points.isEmpty())
                fun word(a: MapGestures.Action) = a.toString().substringBefore('(')
                fun runNoted(a: MapGestures.Action, poi: Poi?, end: String): Boolean =
                    run(a, poi).also { count(a); shownPois.pressEnded(note, end, word(a)) }
                // a hold on a route point is the point's (its menu); a tap on a POI that is a route point shows the POI
                if (marker >= 0 && press == MapGestures.Press.HOLD) return runNoted(decide(false), null, "routePoint")
                if (atDot) return runNoted(decide(false), null, "ownPosition")
                (mark?.toPoi() ?: shownPois.at(map, screen.x, screen.y))?.let { return runNoted(decide(true), it, "listAtPress") }
                // The list has no POI here. Where a POI would change what the press does, it waits for the map's next drawn
                // frame and asks the map right after it (never inside the press), bounded: a stale list must not lose a drawn
                // symbol, also on a map that never goes idle. What the finger pressed on is fixed now, the plan is read at the answer.
                val plain = decide(false)
                if (plain == decide(true)) return runNoted(plain, null, "poiChangesNothing")
                val plan = PoiHit.PressPlan(edit, ::decideOn)
                val wait = shownPois.askMapAtNextFrame(map, ll, press == MapGestures.Press.HOLD, note) { found ->
                    vm.placeAdd.holdWaitsForMap = false
                    val a = plan.action(found != null, vm.canEditMap, vm.plan.points.isEmpty())
                    if (a == null || vm.routePeek || vm.suggest.searching) {
                        note.action = "dropped"
                        Problems.trace("map", "Press dropped: the map's mode changed while it waited")
                    } else { note.action = word(a); count(a); run(a, found) }
                } ?: return runNoted(plain, null, "noStyleYet")
                // the user waits for the route from the hold on, not from the map's answer (up to 2.5 s on a map that draws nothing)
                vm.placeAdd.holdWaitsForMap = plain == MapGestures.Action.AddPoint && vm.plan.points.isNotEmpty()
                fun timedOut(waited: Long) {
                    shownPois.pressTimedOut(wait, waited)?.let { more -> mapView.postDelayed({ timedOut(waited + more) }, more) }
                }
                mapView.postDelayed({ timedOut(0) }, PoiHit.PRESS_WAIT_MS)
                return edit || plain != MapGestures.Action.None
            }
            fun handle(ll: LatLng, press: MapGestures.Press): Boolean {
                // the field log's line of this press (Diagnostics)
                val pressNow = android.os.SystemClock.uptimeMillis()
                val fingerMs = hold.fingerMs(pressNow)
                val note = shownPois.pressNote(map, press.name, fingerMs, hold.upToAppMs(pressNow),
                    PoiHit.ringWord(holdBuzz.value != MapGestures.Buzz.NONE, fingerMs))
                val down = downMarker
                // an earlier press without an answer goes first: it answers now, then this one is played on what it did
                if (shownPois.pressWhileOneWaits(map, mapView, ll, press == MapGestures.Press.HOLD, note,
                        menuShown = { vm.placeMenus.mapOverlayOpen || vm.selectedPoi != null },
                        closeMenu = { vm.placeMenus.closeMapOverlays("a hold made before this menu showed"); vm.selectedPoi = null },
                        run = { handlePress(ll, press, note, down) })) return true
                return handlePress(ll, press, note, down)
            }
            map.addOnMapClickListener { ll ->
                // the app already played this press: it vibrated and the finger slid on (armedHold.leftHold)
                if (!armedHold.mapEvent()) return@addOnMapClickListener true
                // A hold of HOLD_MS (ring under the finger, vibration) ends as a click with lastHoldMs ≥ HOLD_MS.
                handle(ll, if (hold.lastHoldMs >= HOLD_MS) MapGestures.Press.HOLD else MapGestures.Press.TAP)
            }
            map.addOnMapLongClickListener { ll ->
                if (!armedHold.mapEvent()) return@addOnMapLongClickListener true
                // a longer press is a hold; on a plan point that may move it comes here only when slow frames kept the ring
                // from filling in time: the press is the point's all the same
                holdAt.value = null
                if (takePoint()) return@addOnMapLongClickListener true
                handle(ll, MapGestures.Press.HOLD)
            }
            // where the finger went down, on the camera of that moment: a hold the app plays itself acts there
            var downLatLng: LatLng? = null
            @Suppress("ClickableViewAccessibility")
            mapView.setOnTouchListener { _, ev ->
                when (ev.actionMasked) {
                    MotionEvent.ACTION_DOWN -> gestureFrames?.finger(true)
                    MotionEvent.ACTION_UP -> {
                        gestureFrames?.finger(false); MapGlide.fingerLifts(map)
                        val upAt = ev.eventTime // MapLibre handles the lift first
                        mapView.post { if (!host.isGone && pinch.lifted(upAt)) nameLines?.fingerMoves() }
                    }
                }
                if (ev.actionMasked == MotionEvent.ACTION_DOWN) {
                    vm.map.onMapTouch(); holdPill.hide(); picture.end()
                    if (myCtrl[0]?.flights?.stop() == true) vm.searchFlow.mapMovedByHand() // the place's menu does not open on the way
                }
                // a held plan point has the press: it moves with the finger, the map gets nothing of it (PointDrag)
                if (ev.actionMasked != MotionEvent.ACTION_DOWN && pointPress.owns) {
                    hold.track(ev, slopPx = touchSlopPx)
                    if (!hold.pressing) holdAt.value = null
                    val event = when (ev.actionMasked) {
                        MotionEvent.ACTION_MOVE -> pointPress.move(hypot(ev.x - hold.downX, ev.y - hold.downY) / context.resources.displayMetrics.density)
                        MotionEvent.ACTION_UP -> pointPress.up()
                        MotionEvent.ACTION_POINTER_DOWN, MotionEvent.ACTION_CANCEL -> pointPress.cancel()
                        else -> PointDrag.Press.Event.NONE
                    }
                    pointAir.on(event, pointPress.point, Offset(ev.x, ev.y), myCtrl[0])
                    if (event == PointDrag.Press.Event.MENU) downLatLng?.let { ll ->
                        mapView.post { if (!host.isGone) handle(ll, MapGestures.Press.HOLD) }
                    }
                    return@setOnTouchListener true
                }
                val wasPressing = hold.pressing
                // the same slop as MapLibre's tap / long-press detector: a press that stays a hold here is one there too
                hold.track(ev, slopPx = touchSlopPx)
                if (ev.actionMasked == MotionEvent.ACTION_DOWN) {
                    armedHold.down()
                    downLatLng = try { map.projection.fromScreenLocation(PointF(ev.x, ev.y)) } catch (e: Exception) {
                        Problems.warn("map", "Finger-down not placed on the map: a hold that slides after its vibration is lost", e); null
                    }
                }
                // it vibrated, then the finger slid past the slop: MapLibre pans and reports nothing – the hold acts here
                if (wasPressing && !hold.pressing && ev.actionMasked == MotionEvent.ACTION_MOVE && armedHold.leftHold()) {
                    downLatLng?.let { ll ->
                        Problems.trace("map", "Hold played by the app: the finger slid after the vibration (no click from the map)")
                        mapView.post { if (!host.isGone) handle(ll, MapGestures.Press.HOLD) }
                    }
                }
                if (!hold.pressing) holdAt.value = null
                else if (ev.actionMasked == MotionEvent.ACTION_DOWN) {
                    // Decide once per press what an armed hold feels like: 2× on a route point, 1× elsewhere.
                    val at = PointF(hold.downX, hold.downY)
                    val edit = vm.canEditMap && !vm.routePeek
                    val marker = if (edit) myCtrl[0]?.waypointAt(at, vm.plan.points.toList()) ?: -1 else -1
                    downMarker = marker
                    pointPress.down(if (pointAir.mayLift(marker)) marker else -1)
                    // only where the buzz depends on a POI (MapGestures.buzzNeedsPoi); from the shown POIs, never waits
                    val poi = MapGestures.buzzNeedsPoi(edit, vm.placeMenus.mapOverlayOpen, marker) && shownPois.at(map, at.x, at.y) != null
                    val dot = edit && marker < 0 && onPositionDot(at)
                    holdBuzz.value = MapGestures.buzz(edit, vm.placeMenus.mapOverlayOpen, marker, poi, dot)
                    holdAt.value = if (holdBuzz.value != MapGestures.Buzz.NONE) Offset(hold.downX, hold.downY) else null
                }
                false
            }
            mapView.addOnDidFailLoadingMapListener { msg ->
                // StyleLoader.noteFailure reports it as an ERROR (the map falls back to the minimal style); a rejected
                // developer test style (dev/style.json) is a WARN and the normal style loads again
                if (StyleLoader.noteFailure(msg ?: "?")) {
                    reloadStyle()
                // a new generation of downloaded map cells that does not load: back to the previous one (R-16)
                } else if (vm.mapData.rollbackMapCells(StyleLoader.lastMapDir)) {
                    reloadStyle()
                } else if (!fallbackUsed) { fallbackUsed = true; load(StyleLoader.fallback(vm.dataFiles.mapDir())) }
            }
            myTheme[0] = vm.settingsSlice.settings.mapTheme
            // this host's own reload (MapReload: two activities' hosts may live at once)
            host.ready { reloadStyle() }
            reloadStyle()
        }
        // only clear what is ours: another (short-lived) map host must never switch off this one
        onDispose {
            myCtrl[0]?.flights?.detail?.now()
            idleListener?.let { mapView.removeOnDidBecomeIdleListener(it) }
            frameListener?.let { mapView.removeOnDidFinishRenderingFrameListener(it) }
            lostFrames?.end()
            shownPois.dispose()
            vm.placeAdd.holdWaitsForMap = false // a waiting press is dropped with the map
            host.disposed()
            overReload?.end()
            ctrlRef.clear(host)
            gestureFrames?.cancel()
            pointAir.end()
        }
    }

    // This host's map shows an older map store than the one on the phone (new areas joined while the reload could not
    // run): load it now – on every return to the app and on every new generation. Per host: another
    // activity's map having loaded the new data says nothing about this one.
    val generation = vm.cells.generation.collectAsState().value
    LaunchedEffect(generation, vm.map.appOnScreen) {
        if (!vm.map.appOnScreen || !host.behind(vm.dataFiles.mapDir())) return@LaunchedEffect
        kotlinx.coroutines.delay(MAP_CATCH_UP_MS) // the normal path (styleVersion, quiet gate) usually comes first
        val shown = host.shown
        if (!host.behind(vm.dataFiles.mapDir())) return@LaunchedEffect
        Problems.info("map", "Map was behind the data on the phone (${shown?.name} → ${vm.dataFiles.mapDir().name}); loading it now")
        host.reload()
    }

    // Switching the map theme in Settings reloads the style; the app layers are re-added in onReady.
    // An imported style file (Settings → Map data) or a new map store generation bumps styleVersion and reloads too.
    LaunchedEffect(vm.settingsSlice.settings.mapTheme, vm.styleVersion) {
        // null: this host's map is not ready yet – its first load takes the current theme and data
        if (myTheme[0] != null && (myTheme[0] != vm.settingsSlice.settings.mapTheme || vm.styleVersion > 0)) {
            myTheme[0] = vm.settingsSlice.settings.mapTheme
            if (!host.reload()) Problems.warn("map", "Map style reload skipped: the map was not ready (version ${vm.styleVersion})")
        }
    }
    // other POI kinds shown (Settings → POIs): the shown POIs are read again at the next map idle
    LaunchedEffect(vm.settingsSlice.settings.hiddenPoiKinds) { shownPois.changed() }

    Box(modifier) {
        AndroidView(factory = { mapView }, modifier = Modifier.fillMaxSize())
        HoldRing(holdAt.value, onArmed = {
            if (pointPress.owns) return@HoldRing // the map's long press was faster (slow frames): it vibrated already
            armedHold.armed()
            if (!takePoint()) Haptics.play(mapView.context, holdBuzz.value, vm.settingsSlice.settings.planVibrate)
        })
        PointDragLayer(pointAir, myCtrl[0])
    }
}

/** The catch-up reload waits this long for the normal reload path first. */
private const val MAP_CATCH_UP_MS = 20_000L

/** How long a press must last in plan mode before it does anything. */
const val HOLD_MS = 300L

/** Follows one finger on the map: how long it was held without moving (for the plan-mode hold). */
private class HoldTracker {
    var downX = 0f; var downY = 0f
    private var downTime = 0L
    private var upTime = -1L
    var pressing = false; private set
    var lastHoldMs = 0L; private set

    /** How long the finger was down (still down: so far), for the press's line in the field log. */
    fun fingerMs(nowMs: Long): Long = (if (upTime >= 0) upTime else nowMs) - downTime

    /** From the finger's lift to the map's click reaching the app; -1 while it is still down (a long press). */
    fun upToAppMs(nowMs: Long): Long = if (upTime >= 0) nowMs - upTime else -1L

    fun track(ev: MotionEvent, slopPx: Float) {
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> { downX = ev.x; downY = ev.y; downTime = ev.eventTime; upTime = -1L; pressing = true; lastHoldMs = 0 }
            MotionEvent.ACTION_POINTER_DOWN -> pressing = false
            MotionEvent.ACTION_MOVE -> if (pressing && hypot(ev.x - downX, ev.y - downY) > slopPx) pressing = false
            MotionEvent.ACTION_UP -> { lastHoldMs = if (pressing) ev.eventTime - downTime else 0; upTime = ev.eventTime; pressing = false }
            MotionEvent.ACTION_CANCEL -> { lastHoldMs = 0; pressing = false }
        }
    }
}

/** Ring that fills under the finger during the hold; [onArmed] fires (the hold's vibration, PlanHaptics) when it is full. */
@Composable
private fun HoldRing(at: Offset?, onArmed: () -> Unit) {
    val progress = remember { Animatable(0f) }
    LaunchedEffect(at) {
        progress.snapTo(0f)
        if (at != null) {
            // by the frame clock, not a tween: with animations off a tween ends on its first frame and every pan buzzed
            HoldRule.fill(0f, HOLD_MS.toInt()) { progress.snapTo(it) }
            onArmed()
        }
    }
    if (at == null) return
    // a pan or quick tap ends within the first third: show nothing then, fade in after it
    val a = ((progress.value - 0.33f) / 0.27f).coerceIn(0f, 1f)
    if (a <= 0f) return
    val color = OnPathColors.Route.copy(alpha = a)
    Canvas(Modifier.fillMaxSize()) {
        val r = 26.dp.toPx()
        drawCircle(color.copy(alpha = 0.15f * a), r, at)
        drawArc(color, -90f, 360f * progress.value, useCenter = false,
            topLeft = Offset(at.x - r, at.y - r), size = Size(2 * r, 2 * r), style = Stroke(4.dp.toPx(), cap = StrokeCap.Round))
    }
}

/**
 * Frame times of one map gesture – from the first move of the finger until the map is at rest again (a fling included) –
 * with the window's FrameMetrics ([FrameJankMeter]); [done] gets the gesture kind and the numbers (the relief rule,
 * [com.onpath.app.map.ReliefAuto]). Main thread only; never throws.
 */
private class MapGestureFrames(window: android.view.Window,
                               private val done: (ReliefAuto.Kind, FrameStats) -> Unit) {
    private val meter = FrameJankMeter(window)
    /** The map's own frames, for the diagnosis: never in a release. */
    private val pace = if (com.onpath.app.BuildConfig.DEBUG) MapFramePace { window.decorView.display?.refreshRate ?: 60f } else null
    private var running = false
    private var kind = ReliefAuto.Kind.PAN

    fun started() {
        if (running) return
        running = true; kind = ReliefAuto.Kind.PAN
        meter.start()
    }

    fun finger(down: Boolean) { pace?.finger(down) }

    fun frame(workS: Double) { if (running) pace?.frame(System.nanoTime(), workS * 1000) }

    fun zoomed() { if (running) kind = ReliefAuto.Kind.ZOOM }

    fun idle() {
        if (!running) return
        running = false
        meter.stop()?.let { done(kind, it) }
        pace?.end("Map ${kind.label}")?.let { Problems.trace("map", it) }
    }

    /** The map goes away mid-gesture: stop listening, report nothing. */
    fun cancel() { running = false; meter.stop(); pace?.end("") }
}

private tailrec fun android.content.Context.findActivity(): android.app.Activity? = when (this) {
    is android.app.Activity -> this
    is android.content.ContextWrapper -> baseContext.findActivity()
    else -> null
}

/** Style loads in this process (for the event log). */
private var styleLoads = 0

/** Latest host's controller (Diagnostics export); cleared only by the host that set it ([OwnedRef]). */
internal val ctrlRef = OwnedRef<MapController>()

/** The map's lifecycle calls on the main thread, timed: one over [SLOW_MS] is traced (which call, how long). */
internal object MapLifecycleTiming {
    const val SLOW_MS = 100L

    /** Pure: is a call of [ms] worth a trace line. */
    fun slow(ms: Long): Boolean = ms >= SLOW_MS

    inline fun timed(what: String, block: () -> Unit) {
        val t0 = android.os.SystemClock.uptimeMillis()
        block()
        val ms = android.os.SystemClock.uptimeMillis() - t0
        if (slow(ms)) Problems.trace("perf", "MapView.$what took $ms ms on the main thread")
    }
}
