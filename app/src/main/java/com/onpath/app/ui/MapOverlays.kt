package com.onpath.app.ui

import com.onpath.app.debug.Problems
import com.onpath.app.domain.MapGestures
import com.onpath.app.domain.PinMenuItems
import com.onpath.app.domain.PinMenuPlace
import com.onpath.app.domain.PlaceAddMenu
import com.onpath.app.map.CandidateMarker
import com.onpath.app.poi.PoiIntents
import com.onpath.app.recording.GpsStatus
import com.onpath.strings.*
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.AddLocationAlt
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.Flag
import androidx.compose.material.icons.outlined.Loop
import androidx.compose.material.icons.outlined.Map
import androidx.compose.material.icons.outlined.StarOutline
import androidx.compose.material.icons.outlined.MyLocation
import androidx.compose.material.icons.outlined.TripOrigin
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.ui.layout.Placeable
import androidx.compose.ui.layout.SubcomposeLayout
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.foundation.layout.offset
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.offset
import androidx.compose.ui.unit.sp
import com.onpath.app.map.MapController
import com.onpath.app.poi.Poi
import com.onpath.app.poi.PoiLinks
import com.onpath.app.routing.GeoPoint
import com.onpath.app.search.Place
import com.onpath.app.search.SearchKinds
import com.onpath.app.domain.MapGestures.PointAction

/** "Meraner Hütte", else "Start" / "Stop 2" / "Destination". */
fun stopLabel(i: Int, count: Int, name: String?): String = name?.takeIf { it.isNotBlank() } ?: when {
    i == 0 -> Txt.s(Res.string.plan_point_start)
    i == count - 1 && count > 1 -> Txt.s(Res.string.plan_point_destination)
    else -> Txt.s(Res.string.plan_point_stop, i + 1)
}

/**
 * The found place's name chip "Name ›" under its pin (owner; the name only – the menu itself opens with the pick).
 * It belongs to the map like the pin: MapScreen draws it right over the map, **under** every menu, sheet, box and button
 * ([MapOverlayHost] draws the menus over them) – so it never lies on one (Chriss 2026-12-25). Only where the plan can be
 * edited – nothing in Navigate or while a track is shown (the pin itself stays there, MapScreen hides it in Navigate).
 * Not while the pin's own menu is open or about to open (the name is its title; on the flight the pin alone), nor under
 * the search page (no hidden button for TalkBack).
 */
@Composable
fun PinChipHost(vm: AppViewModel, controller: MapController?, cameraTick: () -> Int, topPx: Int, bottomPx: Int) {
    val c = controller ?: return
    if (!vm.canEditMap || vm.searchFlow.searchOpen) return
    val m = vm.searchFlow.searchMark ?: return
    if (vm.placeMenus.poiMenu?.let(vm.searchFlow::isCandidate) == true) return
    val at = GeoPoint(m.lat, m.lon)
    if (vm.searchFlow.pinNameHeld || vm.placeAdd.holdMeasuring == at) return
    cameraTick() // re-read the projection on every camera move
    val s = c.toScreen(at) ?: return
    PinChipAt(Offset(s.x, s.y), topPx, bottomPx) { PinChip(m.title(), onClick = vm.placeMenus::openPinMenu) }
}

/**
 * The hold menus of Plan mode (MapGestures): the POI menu of a held POI and the point menu of a held route point.
 * They follow the map while it pans / zooms ([cameraTick] changes on every camera move; read only where a menu or
 * ring is anchored – nothing recomposes per camera frame while none shows) and close when their anchor
 * leaves the map, on a tap anywhere else or on Back – never by a timer. Nothing is drawn while the map isn't ready
 * or in Navigate.
 */
@Composable
fun MapOverlayHost(
    vm: AppViewModel, controller: MapController?, cameraTick: () -> Int, topPx: Int, bottomPx: Int,
    gps: GpsStatus,
) {
    val c = controller ?: return
    if (!vm.canEditMap) return
    val ctx = LocalContext.current
    // during a tour a held spot is never a new start ("Hier starten"), only where to go
    val startHere = MapGestures.offersStartHere(touring = vm.recState.collectAsState().value != null)
    vm.placeAdd.firstPointMenu?.let { p ->
        Anchored(c, p, cameraTick, topPx, bottomPx, onGone = { Problems.trace("plan", "First-point menu closed: held spot left the visible map (onGone)"); vm.placeAdd.firstPointMenu = null }) {
            FirstPointMenu(MapGestures.fromMeBlockedAt(gps, vm.tracker.fromMeStart()),
                onStartHere = { vm.placeAdd.startHere(p) }, onFromMe = { vm.placeAdd.routeFromMyLocation(p) }, startHere = startHere,
                onRoundTrip = if (vm.suggest.on) { { vm.placeMenus.closeMapOverlays("round trip from here"); vm.suggest.open(p, vm.planRoute.activity, vm.planRoute.sac) } } else null)
        }
    }
    vm.placeAdd.holdAddMenu?.let { a ->
        cameraTick() // re-read the projection on every camera move
        val s = c.toScreen(a.p)
        if (s == null) LaunchedEffect(a) { vm.placeAdd.holdAddMenu = null }
        else HoldAddOverlay(Offset(s.x, s.y), topPx, bottomPx,
            onGone = { Problems.trace("plan", "Hold menu closed: held spot left the visible map (onGone)"); vm.placeAdd.holdAddMenu = null }) {
            HoldAddMenu(a.menu, onAddStop = vm.placeAdd::holdAsStop, onNewDestination = vm.placeAdd::holdAsNewDestination)
        }
    }
    vm.placeMenus.poiMenu?.let { poi ->
        val pin = vm.searchFlow.isCandidate(poi)
        val gone = { Problems.trace("plan", "POI menu closed: POI left the visible map (onGone)"); vm.placeMenus.poiMenu = null }
        // the same rows and actions as the place info's list (PlaceMenuFor, owner)
        @Composable fun menu(card: Boolean) = PlaceMenuFor(vm, poi, gps, startHere, card = card,
            onRemovePin = if (pin) { { vm.cancelFoundPlace() } } else null)
        if (pin) {
            // the found place (owner, "A mit Ausweich B"): above the pin, the map moved down when needed – else
            // the same rows as a card at the bottom
            cameraTick() // re-read the projection on every camera move
            val s = c.toScreen(GeoPoint(poi.lat, poi.lon))
            if (s == null) LaunchedEffect(poi) { gone() }
            else PinMenuOverlay(poi, Offset(s.x, s.y), c.dpToPx(CandidateMarker.PIN_HEIGHT_DP), topPx, bottomPx,
                onGone = gone, onPan = { px -> vm.placeMenus.pinMenuMoved(poi, px.toInt()); c.panBy(px) }, mayPan = !vm.map.followMe,
                opensSoftly = android.animation.ValueAnimator.areAnimatorsEnabled()) { menu(it) }
        } else {
            Anchored(c, GeoPoint(poi.lat, poi.lon), cameraTick, topPx, bottomPx, onGone = gone) { menu(false) }
        }
    }
    vm.placeMenus.pointMenuTarget?.let { t ->
        // the point the menu was opened for, wherever it is in the plan now (PointMenuTarget)
        val i = vm.placeMenus.pointMenu
        val p = i?.let { vm.plan.points.getOrNull(it) }
        if (i == null || p == null) { LaunchedEffect(t) { vm.placeMenus.closePointMenu("its point is no longer in the plan") }; return@let }
        val name = vm.searchFlow.stopName(p)
        Anchored(c, p, cameraTick, topPx, bottomPx, onGone = { vm.placeMenus.closePointMenu("point left the visible map (onGone)") }) {
            // „Merken“ on a named route point (owner): the same kept places as a held POI's „☆ Merken“
            val kept = name?.takeIf { it.isNotBlank() }?.let { Place.ofRoutePoint(it, p.lat, p.lon) }
            PointMenu(i, vm.plan.points.size, name, roundTrip = vm.isRoundTrip(), loopStart = vm.loopStart() ?: 0,
                favourite = kept?.let(vm.keptPlaces::isFavourite)) { a ->
                when (a) {
                    PointAction.MAKE_START, PointAction.LOOP_START -> vm.placeMenus.makeStartFromMenu()
                    PointAction.KEEP -> kept?.let { vm.keptPlaces.setFavourite(it, !vm.keptPlaces.isFavourite(it)) }
                    PointAction.GOOGLE -> vm.googleFromMenu()?.let { g ->
                        PoiIntents.openGoogleMaps(ctx, PoiLinks.googleMaps(name, g.lat, g.lon))
                    }
                    PointAction.DELETE -> vm.planEdit.deletePointFromMenu()
                }
            }
        }
    }
}

@Composable
private fun Anchored(
    c: MapController, at: GeoPoint, cameraTick: () -> Int, topPx: Int, bottomPx: Int, onGone: () -> Unit,
    content: @Composable () -> Unit,
) {
    cameraTick() // re-read the projection on every camera move (only this menu recomposes)
    val s = c.toScreen(at) ?: return
    AnchoredOverlay(Offset(s.x, s.y), topPx, bottomPx, onGone, content = content)
}

/** The found place's name chip (owner), pure rules. */
object PinChipRules {
    /** Longer names end in "…" after this many characters (the chip stays small on the map). */
    const val MAX_CHARS = 20
    /** Gap between the place (the pin's tip) and the chip's visible top, dp. */
    const val GAP_DP = 6

    fun label(name: String): String {
        val n = name.trim()
        return if (n.length <= MAX_CHARS) n else n.take(MAX_CHARS - 1).trimEnd() + "…"
    }

    /**
     * Where the chip box ([w] × [h], its visible pill centred in it, [touchPad] above and below) goes for a place at
     * ([ax], [ay]): centred under the tip, kept inside [left]..[right] and above [bottom]; below [top] or off the map it
     * is not shown (null) – the pin stays.
     */
    fun place(ax: Float, ay: Float, w: Int, h: Int, touchPad: Int, gap: Int, left: Int, right: Int, top: Int, bottom: Int): Pair<Int, Int>? {
        if (ax < left - w || ax > right + w) return null
        val y = (ay + gap - touchPad).toInt()
        if (y + h > bottom || y < top) return null
        val x = (ax - w / 2f).toInt().coerceIn(left, maxOf(left, right - w))
        return x to y
    }
}

/** Places the chip under the pin's tip at [anchor] (pixels in this box), following [PinChipRules.place]. */
@Composable
internal fun PinChipAt(anchor: Offset, topPx: Int, bottomPx: Int, content: @Composable () -> Unit) {
    val d = LocalDensity.current
    val margin = with(d) { 12.dp.roundToPx() }
    val gap = with(d) { PinChipRules.GAP_DP.dp.roundToPx() }
    val pad = with(d) { PIN_CHIP_TOUCH_PAD.roundToPx() }
    Layout(content = { Box { content() } }, modifier = Modifier.fillMaxSize()) { ms, cs ->
        val w = cs.maxWidth; val h = cs.maxHeight
        val pl = ms.first().measure(cs.copy(minWidth = 0, minHeight = 0, maxWidth = w - 2 * margin))
        val at = PinChipRules.place(anchor.x, anchor.y, pl.width, pl.height, pad, gap, margin, w - margin, topPx, h - bottomPx)
        layout(w, h) { at?.let { (x, y) -> pl.place(x, y) } }
    }
}

/** Room above and below the visible pill so the touch target is ≥ 48 dp high (the card has no outer pad). */
private val PIN_CHIP_TOUCH_PAD = 0.dp

/**
 * The found place's name under its pin, "Name ›" (owner; the name only: the pick opens the
 * pin's menu itself, owner "A mit Ausweich B"): a small paper card, one ≥ 48 dp button that opens the pin's menu again
 * after Back / a tap elsewhere. Long names end in "…" ([PinChipRules.label]).
 */
@Composable
fun PinChip(name: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val desc = str(Res.string.plan_pin_chip_desc, name)
    Surface(modifier.warmShadow(OnPathShadow.LOW, OnPathShapes.Card), shape = OnPathShapes.Card, color = OnPathColors.Paper,
        contentColor = OnPathColors.Ink) {
        Row(Modifier.heightIn(min = 48.dp).clickable(role = Role.Button, onClick = onClick)
            .clearAndSetSemantics { contentDescription = desc; role = Role.Button; onClick { onClick(); true } }
            .padding(start = 14.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(PinChipRules.label(name), style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold,
                color = OnPathColors.Ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = OnPathColors.Ink, modifier = Modifier.size(20.dp))
        }
    }
}

/**
 * The found place's menu ([PinMenuPlace], owner): measured, then above the pin's head – the map moves down
 * first when that makes it fit ([onPan], once) – or under its tip, or, when it fits neither, the same rows as a card at
 * the bottom ([content] with `card = true`; the map moves up so the pin stays visible above it). Decided once per
 * opened menu ([key]): it never jumps between the two while the map moves. [tip] = the place (pixels in this box),
 * [pinPx] = the pin's height. [onGone] when the place leaves the box.
 * [opensSoftly]: it grows out of the pin (the card comes up from the bottom), usable from the first frame; false = there at once.
 */
@Composable
internal fun PinMenuOverlay(key: Any, tip: Offset, pinPx: Float, topPx: Int, bottomPx: Int, onGone: () -> Unit,
                            onPan: (Float) -> Unit, mayPan: Boolean = true, opensSoftly: Boolean = false, content: @Composable (card: Boolean) -> Unit) {
    val d = LocalDensity.current
    val margin = with(d) { 12.dp.roundToPx() }
    val gap = with(d) { PinMenuPlace.GAP_DP.dp.roundToPx() }
    val tipRoom = with(d) { PinMenuPlace.TIP_ROOM_DP.dp.roundToPx() }
    val maxW = with(d) { 320.dp.roundToPx() }
    // 0 → 1 while it opens; read only in the layer, so nothing is measured or composed again per frame
    val opened = remember(key) { Animatable(if (opensSoftly) 0f else 1f) }
    val rise = with(d) { PIN_MENU_CARD_RISE.toPx() }
    // decided once per opened menu (a plain holder: written while measuring, never recomposes)
    val decided = remember(key) { arrayOfNulls<PinMenuPlace.Decision>(1) }
    // the map moves once per opened menu (PanOnce): an effect launched before the move was wished and relaunched for
    // it must not move it twice (release flow 10: 2 × 428 px, the pin at the sheet's edge, no name chip)
    val panOnce = remember(key) { PinMenuPlace.PanOnce() }
    var pan by remember(key) { mutableIntStateOf(0) }
    LaunchedEffect(key, pan) { panOnce.take().takeIf { it != 0 }?.let { onPan(it.toFloat()) } }
    LaunchedEffect(key) { opened.animateTo(1f, tween(PIN_MENU_OPEN_MS, easing = LinearOutSlowInEasing)) }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val w = constraints.maxWidth; val h = constraints.maxHeight
        if (!MapGestures.anchorVisible(tip.x, tip.y, w, h)) {
            LaunchedEffect(Unit) { onGone() }
            return@BoxWithConstraints
        }
        SubcomposeLayout(Modifier.fillMaxSize()) { cs ->
            val loose = cs.copy(minWidth = 0, minHeight = 0)
            val head = tip.y - pinPx
            val bottom = h - bottomPx
            fun measureMenu() = subcompose("menu") { Box(Modifier.fadesIn { opened.value }) { content(false) } }.first()
                .measure(loose.copy(maxWidth = minOf(maxW, w - 2 * margin)))
            // the menu's measured height decides – once per opened menu
            var menu: Placeable? = null
            val decision = decided[0] ?: measureMenu().let { m ->
                menu = m
                PinMenuPlace.decide(head, tip.y, m.height, topPx, bottom, gap, tipRoom, mayPan).also {
                    decided[0] = it
                    Problems.trace("plan", "Found place menu: ${it.kind}" +
                        (if (it.panPx != 0) ", map moved ${it.panPx} px" else "") + " (menu ${m.height} px, map $topPx..$bottom px)")
                    if (it.panPx != 0) { panOnce.want(it.panPx); pan = it.panPx }
                }
            }
            if (decision.kind == PinMenuPlace.Kind.CARD) {
                val card = subcompose("card") {
                    Box(Modifier.fadesIn { opened.value }.navigationBarsPadding().padding(start = 12.dp, end = 12.dp, bottom = 12.dp)) { content(true) }
                }.first().measure(loose)
                // the pin stays visible above the card (once)
                if (mayPan && !panOnce.asked) PinMenuPlace.cardPan(head, tip.y, h - card.height, topPx, tipRoom).takeIf { it != 0 }?.let { panOnce.want(it); pan = it }
                return@SubcomposeLayout layout(w, h) {
                    card.placeWithLayer((w - card.width) / 2, h - card.height) { translationY = (1f - opened.value) * rise }
                }
            }
            val m = menu ?: measureMenu()
            val x = (tip.x - m.width / 2f).toInt().coerceIn(margin, maxOf(margin, w - margin - m.width))
            val y = if (decision.kind == PinMenuPlace.Kind.BELOW) (tip.y + gap).toInt()
                // above the head; while the map still moves it may reach over the top bar, never over the pin
                else (head - gap - m.height).toInt().coerceAtLeast(margin)
            // out of the pin: its head under the menu, its tip above it
            val from = if (decision.kind == PinMenuPlace.Kind.BELOW) tip.y else head
            layout(w, h) {
                m.placeWithLayer(x, y) {
                    transformOrigin = TransformOrigin((tip.x - x) / m.width.coerceAtLeast(1), (from - y) / m.height.coerceAtLeast(1))
                    val s = PIN_MENU_FROM_SCALE + (1f - PIN_MENU_FROM_SCALE) * opened.value
                    scaleX = s; scaleY = s
                }
            }
        }
    }
}

/** The found place's menu opens in this time (the planner's: style.css .pinmenu.opens). */
private const val PIN_MENU_OPEN_MS = 220
private const val PIN_MENU_FROM_SCALE = 0.7f
private val PIN_MENU_CARD_RISE = 32.dp

/**
 * Fades in over the first half of [t], menu and shadow as one picture: the faded layer has room for the shadow around the
 * content (else it is cut at the edge, or shows through the half-transparent paper as a grey box); the size stays the content's.
 */
private fun Modifier.fadesIn(t: () -> Float): Modifier = layout { m, cs ->
    val room = SHADOW_ROOM.roundToPx()
    val p = m.measure(cs.offset(2 * room, 2 * room))
    layout(p.width - 2 * room, p.height - 2 * room) { p.place(-room, -room) }
}.graphicsLayer { alpha = (t() * 2f).coerceIn(0f, 1f) }.padding(SHADOW_ROOM)

private val SHADOW_ROOM = 24.dp

/**
 * Places [content] next to [anchor] (pixels in this box): centred above it, below when there is no room, always
 * inside the map area between [topPx] and the bottom minus [bottomPx]. [onGone] when the anchor leaves the box.
 */
@Composable
fun AnchoredOverlay(anchor: Offset, topPx: Int, bottomPx: Int, onGone: () -> Unit = {}, belowY: Float = anchor.y,
                    /** The pin's menu: may reach over the top bar / the sheet rather than cover the pin. */
                    loose: Boolean = false, content: @Composable () -> Unit) {
    val gap = with(LocalDensity.current) { 22.dp.roundToPx() }
    AnchorFrame(anchor, onGone, place = { w, h, menuW, menuH, margin ->
        MapGestures.placeOverlay(anchor.x, anchor.y, menuW, menuH, margin, topPx, w - margin, h - bottomPx, gap, belowY,
            looseTop = margin.takeIf { loose }, looseBottom = (h - margin).takeIf { loose })
    }, content = content)
}

/**
 * The hold menu at a held spot (owner): a small ring marks the spot and [content] sits beside it, never over it,
 * clear of the map's control column at the right when it fits ([MapGestures.placeBeside]). [onGone] when the spot leaves
 * the map.
 */
@Composable
fun HoldAddOverlay(anchor: Offset, topPx: Int, bottomPx: Int, onGone: () -> Unit = {}, content: @Composable () -> Unit) {
    val d = LocalDensity.current
    val gap = with(d) { HOLD_RING_DP.dp.roundToPx() + 10.dp.roundToPx() }
    val column = with(d) { (ControlsPlacement.END_DP.dp + MAP_FAB + 8.dp).roundToPx() }
    AnchorFrame(anchor, onGone, mark = {
        val ring = OnPathColors.ActionEdit
        androidx.compose.foundation.Canvas(Modifier.fillMaxSize()) {
            val r = HOLD_RING_DP.dp.toPx()
            drawCircle(Color.White, radius = r, center = anchor, style = androidx.compose.ui.graphics.drawscope.Stroke(5.dp.toPx()))
            drawCircle(ring, radius = r, center = anchor, style = androidx.compose.ui.graphics.drawscope.Stroke(2.5.dp.toPx()))
            drawCircle(ring, radius = 3.dp.toPx(), center = anchor)
        }
    }, place = { w, h, menuW, menuH, margin ->
        MapGestures.placeBeside(anchor.x, anchor.y, menuW, menuH, margin, topPx, w - margin, h - bottomPx, gap, column)
    }, content = content)
}

/**
 * What the menus at a spot of the map share: gone with [onGone] when [anchor] leaves the box, else [mark] (drawn under it)
 * and [content], at most 320 dp wide, where [place] (box width, box height, menu width, menu height, margin) puts it.
 */
@Composable
private fun AnchorFrame(anchor: Offset, onGone: () -> Unit, mark: @Composable () -> Unit = {},
                        place: (w: Int, h: Int, menuW: Int, menuH: Int, margin: Int) -> Pair<Int, Int>, content: @Composable () -> Unit) {
    val d = LocalDensity.current
    val margin = with(d) { 12.dp.roundToPx() }
    val maxW = with(d) { 320.dp.roundToPx() }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val w = constraints.maxWidth; val h = constraints.maxHeight
        if (!MapGestures.anchorVisible(anchor.x, anchor.y, w, h)) {
            LaunchedEffect(Unit) { onGone() }
            return@BoxWithConstraints
        }
        mark()
        Layout(content = { Box { content() } }, modifier = Modifier.fillMaxSize()) { measurables, cs ->
            val pl = measurables.first().measure(cs.copy(minWidth = 0, minHeight = 0, maxWidth = minOf(maxW, w - 2 * margin)))
            val (x, y) = place(w, h, pl.width, pl.height, margin)
            layout(w, h) { pl.place(x, y) }
        }
    }
}

/** The ring at a held spot while its hold menu is open, dp radius. */
private const val HOLD_RING_DP = 12

/**
 * First hold on an empty plan (owner: no title – the menu belongs to nothing yet): „Als Start“ · „Als Ziel“
 * (this spot = destination, from my position) · „Rundtouren vorschlagen“. „Als Ziel“ is disabled with a short reason
 * ([fromMeBlocked], e.g. "Searching GPS…") under it while there is no usable position.
 */
@Composable
fun FirstPointMenu(fromMeBlocked: String?, onStartHere: () -> Unit, onFromMe: () -> Unit, modifier: Modifier = Modifier,
                   /** false during a tour ([MapGestures.offersStartHere]): only „Als Ziel“. */
                   startHere: Boolean = true,
                   /** „Rundtouren vorschlagen“ last in the route rows (tour suggestions on); null = not offered. */
                   onRoundTrip: (() -> Unit)? = null) {
    MenuSurface(modifier) {
        Spacer(Modifier.height(4.dp))
        // the likeliest on top (owner): „Als Ziel“ from my position when it can, else „Als Start“
        if (fromMeBlocked == null) { GoHereRow(null, onFromMe); if (startHere) HoldMenuItem(Icons.Outlined.TripOrigin, str(Res.string.plan_start_here), onClick = onStartHere) }
        else { if (startHere) HoldMenuItem(Icons.Outlined.TripOrigin, str(Res.string.plan_start_here), onClick = onStartHere); GoHereRow(fromMeBlocked, onFromMe) }
        // „Rundtouren vorschlagen“ under its own thin line (owner, PinMenuItems' LOOP group)
        if (startHere && onRoundTrip != null) { GroupLine(); HoldMenuItem(Icons.Outlined.Loop, str(Res.string.suggest_ui_from_here), onClick = onRoundTrip) }
    }
}

/** „Als Ziel“ from my position: no line under it (owner), only why it is off ([fromMeBlocked]) – then disabled. */
@Composable
private fun GoHereRow(fromMeBlocked: String?, onFromMe: () -> Unit, strong: Boolean = false) =
    HoldMenuItem(Icons.Outlined.MyLocation, str(Res.string.plan_go_here), enabled = fromMeBlocked == null,
        supporting = fromMeBlocked, strong = strong && fromMeBlocked == null, onClick = onFromMe)

/** The thin line between two groups of a menu ([com.onpath.app.domain.MenuGroups]: Route → Ort → Entfernen). */
@Composable
private fun GroupLine() =
    HorizontalDivider(Modifier.padding(horizontal = 16.dp, vertical = 2.dp), color = MaterialTheme.colorScheme.outlineVariant)

/**
 * Menu of a held POI that is not a route point: its name as the title, then the groups Route → Ort → Entfernen with a thin
 * line between them ([PinMenuItems], owner). Route: on an empty plan like the first-point menu – „Als Start“ ·
 * „Als Ziel“ · „Rundtouren vorschlagen“; with one point [addLabel] („Als Ziel“); with 2+ the entries of
 * [menu] ([PlaceAddMenu]) in the fixed order „Als Stopp“ → „Als Ziel“, the likelier one tinted. Ort: Merken · In Google
 * Maps öffnen. Last „Abbrechen“ (the found place's pin only).
 */
@Composable
fun PoiMenu(poi: Poi, onAdd: () -> Unit, onGoogle: () -> Unit, modifier: Modifier = Modifier,
            emptyPlan: Boolean = false, fromMeBlocked: String? = null, onFromMe: () -> Unit = {},
            /** false during a tour ([MapGestures.offersStartHere]): an empty plan offers only "Hierhin". */
            startHere: Boolean = true,
            addLabel: String = str(Res.string.search_card_set_destination),
            /** [addLabel] adds a stop ([com.onpath.app.search.AddPreview.Add.stop]): the stop's icon, else the flag. */
            addIsStop: Boolean = false,
            /** „Als Start“: the first point, or a new plan at a place too far to route ([PlaceAddMenu.tooFar]). */
            onStart: () -> Unit = onAdd,
            /** The found place's pin: its menu ends with „Abbrechen“ (Chriss 2026-12-24); null = a map POI. */
            onRemovePin: (() -> Unit)? = null,
            menu: PlaceAddMenu.Menu? = null, onAddStop: () -> Unit = {}, onNewDestination: () -> Unit = {},
            /** The found place as a card at the bottom ([PinMenuOverlay], owner): its address under the name. */
            address: String? = null,
            /** A full-width card at the bottom instead of a menu at the place. */
            card: Boolean = false,
            /**
             * Kept places (owner, „Orte merken“): null = not offered; else whether the place is a favourite
             * („★ Gemerkt“) – „☆ Merken“ / „⌂ Als Zuhause festlegen“ ([home] = it is home: „⌂ Zuhause entfernen“).
             */
            favourite: Boolean? = null,
            onFavourite: () -> Unit = {},
            /** „Rundtouren vorschlagen“ last in the route rows (tour suggestions on, [PinMenuItems]); null = not offered. */
            onRoundTrip: (() -> Unit)? = null,
            /**
             * The place info's list (owner, picture ort-info-aktionen): the same rows without the menu's
             * surface and head (the info has its own), the first row always tinted ([tintFirst]).
             */
            rowsOnly: Boolean = false, tintFirst: Boolean = false) {
    val place = Place.fromPoi(poi)
    @Composable fun body(rows: @Composable () -> Unit) = if (rowsOnly) Column(modifier) { rows() } else MenuSurface(modifier, card) {
        Column(Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 8.dp)) {
            Text(place.title(), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold,
                maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(place.kindInfo.label + (place.ele?.let { " · ${com.onpath.app.data.Format.meters(it.toDouble())}" } ?: ""), style = MaterialTheme.typography.bodySmall,
                color = Color(SearchKinds.argb(place.kind)), maxLines = 1)
            address?.takeIf { it.isNotBlank() }?.let {
                Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        rows()
    }
    body {
        // the rows in their order (PinMenuItems): the same for a hold and for a picked search result (owner)
        // no „⌂ Als Zuhause festlegen“ in the app (shownMenuRows)
        val rows = com.onpath.app.ui.search.shownMenuRows(
            PinMenuItems.of(emptyPlan, startHere, menu, pin = onRemovePin != null, keep = favourite != null, roundTrip = onRoundTrip != null,
                fromMe = fromMeBlocked == null))
        rows.forEachIndexed { i, r ->
            // a thin line between the groups Route → Ort → Entfernen (owner)
            if (PinMenuItems.lineBefore(rows, i) && r != PinMenuItems.Row.REMOVE_PIN) GroupLine()
            val first = tintFirst && i == 0
            when (r) {
            PinMenuItems.Row.START_HERE -> HoldMenuItem(Icons.Outlined.TripOrigin, str(Res.string.plan_start_here), strong = first, onClick = onStart)
            PinMenuItems.Row.ROUND_TRIP -> HoldMenuItem(Icons.Outlined.Loop, str(Res.string.suggest_ui_from_here), onClick = { onRoundTrip?.invoke() })
            PinMenuItems.Row.GO_HERE -> GoHereRow(fromMeBlocked, onFromMe, strong = first)
            PinMenuItems.Row.ADD -> HoldMenuItem(if (addIsStop) Icons.Outlined.AddLocationAlt else Icons.Outlined.Flag,
                addLabel, strong = first, onClick = onAdd)
            PinMenuItems.Row.ADD_STOP -> AddRow(PlaceAddMenu.Item.ADD_STOP, menu, onAddStop, strong = first || menu?.emphasised == PlaceAddMenu.Item.ADD_STOP)
            PinMenuItems.Row.NEW_DESTINATION -> AddRow(PlaceAddMenu.Item.NEW_DESTINATION, menu, onNewDestination, strong = first || menu?.emphasised == PlaceAddMenu.Item.NEW_DESTINATION)
            PinMenuItems.Row.FAVOURITE -> KeepRow(favourite == true, onFavourite)
            PinMenuItems.Row.HOME -> {} // never shown in the app (shownMenuRows)
            PinMenuItems.Row.GOOGLE -> HoldMenuItem(Icons.Outlined.Map, str(Res.string.plan_open_google_maps), leaves = true, onClick = onGoogle)
            PinMenuItems.Row.REMOVE_PIN -> // the way out: a grey button, as in every window
                androidx.compose.material3.Button(onClick = { onRemovePin?.invoke() }, modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp).heightIn(min = 48.dp),
                    colors = androidx.compose.material3.ButtonDefaults.buttonColors(containerColor = OnPathColors.PaperDeep, contentColor = OnPathColors.Ink)) {
                    Text(str(Res.string.common_cancel), style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Medium)
                }
            PinMenuItems.Row.OVERNIGHT -> {} // multi-day editing is the planner's (the app passes overnight = false)
            }
        }
    }
}

/** „☆ Merken“ / „★ Gemerkt“ – a held place's and a named route point's row (owner). */
@Composable
private fun KeepRow(kept: Boolean, onClick: () -> Unit) =
    if (kept) HoldMenuItem(Icons.Filled.Star, str(Res.string.place_favourite_on), iconTint = OnPathColors.Favourite, onClick = onClick)
    else HoldMenuItem(Icons.Outlined.StarOutline, str(Res.string.place_favourite_add), onClick = onClick)

/**
 * „Als Stopp“ or „Als Ziel“ – one row of an add menu ([PlaceAddMenu], owner's words), tinted when it is the
 * likelier one ([PlaceAddMenu.Menu.emphasised]). The same row for a held place ([PoiMenu]) and a held spot ([HoldAddMenu]).
 */
@Composable
private fun AddRow(item: PlaceAddMenu.Item, menu: PlaceAddMenu.Menu?, onClick: () -> Unit, strong: Boolean = menu?.emphasised == item) =
    if (item == PlaceAddMenu.Item.ADD_STOP)
        HoldMenuItem(Icons.Outlined.AddLocationAlt, str(Res.string.plan_add_as_stop), strong = strong, onClick = onClick)
    else HoldMenuItem(Icons.Outlined.Flag, str(Res.string.plan_make_destination), strong = strong, onClick = onClick)

/**
 * A hold on the empty map in a doubtful spot (owner, [PlaceAddMenu.asksOnHold]): only the two rows of [menu]
 * ([PlaceAddMenu.Menu.main], owner): likeliest first, tinted – no
 * title (the spot is just a spot; where it goes shows on the map once chosen). Back / a tap elsewhere adds nothing.
 */
@Composable
fun HoldAddMenu(menu: PlaceAddMenu.Menu, onAddStop: () -> Unit, onNewDestination: () -> Unit, modifier: Modifier = Modifier) {
    MenuSurface(modifier) {
        Spacer(Modifier.height(4.dp))
        for (item in menu.main) AddRow(item, menu, if (item == PlaceAddMenu.Item.ADD_STOP) onAddStop else onNewDestination)
    }
}

/**
 * Menu of a held route point: its number + name as a small title, then only the options that make sense there
 * ([MapGestures.pointMenu]) in the groups Route → Ort → Entfernen (owner): „Als Start“ · Merken · In Google
 * Maps öffnen · Löschen. [favourite] = whether the named point is kept („★ Gemerkt“); null = no „Merken“ row.
 */
@Composable
fun PointMenu(index: Int, count: Int, name: String?, modifier: Modifier = Modifier, roundTrip: Boolean = false,
              loopStart: Int = 0, favourite: Boolean? = null, onAction: (PointAction) -> Unit) {
    MenuSurface(modifier) {
        Row(verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 10.dp)) {
            Box(Modifier.size(24.dp).clip(CircleShape).background(stopColor(index, count)), contentAlignment = Alignment.Center) {
                Text("${index + 1}", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold)
            }
            Spacer(Modifier.width(10.dp))
            Text(stopLabel(index, count, name), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        val rows = MapGestures.pointMenu(index, count, isPlace = !name.isNullOrBlank(), roundTrip = roundTrip, loopStart = loopStart,
            keep = favourite != null)
        rows.forEachIndexed { i, a ->
            if (MapGestures.pointLineBefore(rows, i)) GroupLine()
            when (a) {
            // Say what happens: the dropped points come back with Undo.
            PointAction.MAKE_START -> HoldMenuItem(Icons.Outlined.TripOrigin, str(Res.string.plan_start_here),
                supporting = plural(Res.plurals.plan_removes_points, index, index)) { onAction(a) }
            // one row, no line under it (owner: „Als Start der Rundtour“)
            PointAction.LOOP_START -> HoldMenuItem(Icons.Outlined.TripOrigin, str(Res.string.plan_start_finish_here)) { onAction(a) }
            PointAction.KEEP -> KeepRow(favourite == true) { onAction(a) }
            PointAction.GOOGLE -> HoldMenuItem(Icons.Outlined.Map, str(Res.string.plan_open_google_maps), leaves = true) { onAction(a) }
            PointAction.DELETE -> HoldMenuItem(Icons.Outlined.Delete, str(Res.string.common_delete), danger = true) { onAction(a) }
            }
        }
    }
}

/**
 * One menu row: icon + label, ≥ 48 dp high, the whole row is the touch target. [strong] = the likelier add row (owner):
 * tinted in the Plan blue, a bold label.
 */
@Composable
private fun HoldMenuItem(
    icon: ImageVector, label: String, danger: Boolean = false, enabled: Boolean = true, supporting: String? = null,
    strong: Boolean = false, iconTint: Color? = null,
    /** It leaves the app (Google Maps, owner): a ↗ after the label. */
    leaves: Boolean = false, onClick: () -> Unit,
) {
    val base = when {
        danger -> MaterialTheme.colorScheme.error
        strong -> OnPathColors.OnEditTonal
        else -> MaterialTheme.colorScheme.onSurface
    }
    val color = if (enabled) base else base.copy(alpha = 0.38f)
    Row(
        (if (strong) Modifier.padding(horizontal = 6.dp, vertical = 2.dp).clip(OnPathShapes.Small).background(OnPathColors.EditTonal)
         else Modifier).fillMaxWidth().heightIn(min = 52.dp).clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = if (strong) 10.dp else 16.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, tint = iconTint ?: if (strong) OnPathColors.ActionEdit else color, modifier = Modifier.size(22.dp))
        Spacer(Modifier.width(14.dp))
        Column {
            // two lines at most: a large font wraps a long label, never cuts it
            Text(label, color = color, style = MaterialTheme.typography.bodyLarge,
                fontWeight = if (strong) FontWeight.SemiBold else FontWeight.Medium, maxLines = 2, overflow = TextOverflow.Ellipsis)
            supporting?.let {
                Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
            }
        }
        if (leaves) {
            Spacer(Modifier.width(8.dp))
            Icon(Icons.AutoMirrored.Outlined.OpenInNew, null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(18.dp))
        }
    }
}

@Composable
private fun MenuSurface(modifier: Modifier, card: Boolean = false, content: @Composable () -> Unit) {
    Surface(
        modifier.widthIn(min = 220.dp).warmShadow(OnPathShadow.HIGH, MaterialTheme.shapes.large),
        shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)) {
        Column((if (card) Modifier.fillMaxWidth() else Modifier.width(IntrinsicSize.Max)).padding(bottom = 4.dp)) { content() }
    }
}

