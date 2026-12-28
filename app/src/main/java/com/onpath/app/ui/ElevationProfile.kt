package com.onpath.app.ui

import com.onpath.app.domain.RecomposeProbe
import com.onpath.app.domain.tour.NavProfile
import com.onpath.strings.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.onpath.app.data.Format
import com.onpath.app.routing.GeoPoint
import com.onpath.app.routing.ProfileData
import com.onpath.app.routing.RouteSummary

/**
 * Simple elevation profile. Touching / sliding a finger sideways shows a cursor and reports the point so the map can
 * show a marker there; releasing clears it. A vertical drag is left to the sheet around it (the profile step is pulled
 * up and down over the profile too).
 *
 * Drawn from a cache (else the sheet stutters): the line, area and steepness paths are built once per route and size,
 * the canvas has its own layer – moving the sheet or the cursor does not rebuild them.
 */
@Composable
fun ElevationProfile(
    points: List<GeoPoint>,
    modifier: Modifier = Modifier,
    height: Dp = 96.dp,
    color: Color = OnPathColors.Route,
    /** Fill the area by steepness, one green in four steps ([ProfileFill]) under a dark green line. */
    gradient: Boolean = false,
    onHighlight: (GeoPoint?) -> Unit = {},
    /** The finger left the profile (drag end / tap release). */
    onRelease: () -> Unit = {},
    /** Small signs on the line, as on the map: the start green, numbered dark stops, the goal dark red with its flag. */
    marks: List<ProfileMark> = emptyList(),
    /**
     * Navigate's whole way (owner, [com.onpath.app.domain.tour.NavProfile]): metres done along [points] – the
     * part behind is pale, a line and the position dot stand there; null = no position (Plan's profile).
     */
    doneM: Double? = null,
    /** The size of what lies over the top right corner (Plan: „Schwer“), read while drawing: the line keeps clear of it. */
    corner: () -> androidx.compose.ui.unit.IntSize = { androidx.compose.ui.unit.IntSize.Zero },
) {
    RecomposeProbe.hit("profile")
    val data = remember(points) { ProfileData.of(points) }
    if (data == null) {
        Box(modifier.fillMaxWidth().height(40.dp), contentAlignment = Alignment.CenterStart) {
            Text(str(Res.string.plan_no_elevation), style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        return
    }
    val steep = remember(data, gradient) { if (gradient) data.fillSteps() else null }
    @Suppress("NAME_SHADOWING") val color = if (gradient) OnPathColors.ProfileLine else color
    val cache = remember(data, steep, color) { ProfileCache(data, steep, color) }
    var cursor by remember { mutableStateOf<Int?>(null) }
    // the gesture survives new data (a GPS fix shortens the remaining profile mid-drag)
    val cur by androidx.compose.runtime.rememberUpdatedState(data)
    val pts by androidx.compose.runtime.rememberUpdatedState(points)
    val highlight by androidx.compose.runtime.rememberUpdatedState(onHighlight)
    val release by androidx.compose.runtime.rememberUpdatedState(onRelease)
    val measurer = rememberTextMeasurer()
    val leftWord = str(com.onpath.strings.Res.string.profile_scrub_left, "%1\$s")
    val labelStyle = remember { TextStyle(fontSize = 12.sp, color = Color(0xFF555A55)) }
    // the sign's number is sized with the sign (map furniture), not with the font setting
    val fs = androidx.compose.ui.platform.LocalDensity.current.fontScale
    val paper = MaterialTheme.colorScheme.surface
    val markStyle = remember(fs) { TextStyle(fontSize = (9f / fs).sp, color = Color.White, fontWeight = androidx.compose.ui.text.font.FontWeight.Bold) }

    // the axis' room follows the labels (captain, largest font: „341 m“ lay on the line, „6.0 km“ was cut)
    val density = androidx.compose.ui.platform.LocalDensity.current
    val (left, under) = remember(data, gradient, density, labelStyle, measurer) {
        val sizes = listOf(data.max, data.min).map { measurer.measure(Format.meters(it), labelStyle).size }
        with(density) {
            ProfileAxis.left(sizes.maxOf { it.width }.toFloat(), (if (gradient) 10.dp else 4.dp).toPx(), 40.dp.toPx()) /* room for the start's sign */ to
                ProfileAxis.bottom(sizes.maxOf { it.height }.toFloat(), 1.dp.toPx(), 16.dp.toPx())
        }
    }
    // the gestures outlive a new route: they read the room of the labels shown now
    val leftNow by androidx.compose.runtime.rememberUpdatedState(left)

    fun indexAt(x: Float, width: Float, left: Float): Int {
        val d = cur
        val target = ((x - left) / (width - left)).coerceIn(0f, 1f) * d.total
        var lo = 0; var hi = d.dist.size - 1
        while (lo < hi) { val mid = (lo + hi) / 2; if (d.dist[mid] < target) lo = mid + 1 else hi = mid }
        return lo
    }
    fun show(i: Int) { cursor = i; pts.getOrNull(cur.idx.getOrElse(i) { 0 })?.let { highlight(it) } }

    Canvas(
        modifier
            .fillMaxWidth()
            .height(height)
            .graphicsLayer()
            .pointerInput(Unit) {
                detectHorizontalDragGestures(
                    onDragStart = { o -> show(indexAt(o.x, size.width.toFloat(), leftNow)) },
                    onDragEnd = { cursor = null; release() },
                    onDragCancel = { cursor = null; release() },
                    onHorizontalDrag = { change, _ -> change.consume(); show(indexAt(change.position.x, size.width.toFloat(), leftNow)) },
                )
            }
            .pointerInput(Unit) {
                detectTapGestures(onPress = { o ->
                    show(indexAt(o.x, size.width.toFloat(), leftNow))
                    tryAwaitRelease()
                    cursor = null
                    release()
                })
            }
    ) {
        RecomposeProbe.hit("profile-draw")
        val bottom = size.height - under
        val edge = 6.dp.toPx()
        val sign = corner()
        val top = if (sign.width == 0 || size.width - left - sign.width < 1f) edge else ProfileAxis.top(
            cache.shareFrom(1.0 - (sign.width + 2.dp.toPx()) / (size.width - left)), bottom, sign.height + (if (marks.isEmpty()) 2.dp else 9.dp).toPx(), edge) // the goal's sign stands above the line
        // While the sheet opens / closes the profile is briefly only a few pixels high or narrow: draw nothing then
        // (a label range "0 .. negative" throws in coerceIn).
        if (bottom - top < 12.dp.toPx() || size.width - left < 24.dp.toPx()) return@Canvas
        val g = cache.geometry(size.width, left, top, bottom, 2.dp.toPx(), 2.5.dp.toPx())

        // grid + labels; on a flat profile the two heights lie on top of each other ("47 m" over "46 m", owner's Pixel):
        // then only the top one is written
        val maxT = measurer.measure(Format.meters(data.max), labelStyle)
        val labelled = ProfileAxis.labels(data.min, data.max, g.y(data.min), g.y(data.max), maxT.size.height.toFloat())
        for (e in listOf(data.min, data.max)) {
            drawLine(GRID, Offset(left, g.y(e)), Offset(size.width, g.y(e)), 1f)
            if (e !in labelled) continue
            val t = if (e == data.max) maxT else measurer.measure(Format.meters(e), labelStyle)
            drawText(t, topLeft = Offset(0f, (g.y(e) - t.size.height / 2).coerceIn(0f, (bottom - t.size.height).coerceAtLeast(0f))))
        }
        val endLabel = measurer.measure(instrument(Format.distance(data.total), labelStyle), labelStyle)
        drawText(endLabel, topLeft = Offset(size.width - endLabel.size.width, bottom + 1.dp.toPx()))
        drawText(measurer.measure("0", labelStyle), topLeft = Offset(left, bottom + 1.dp.toPx()))

        // area + line (cached paths): by steepness in full colour ([ProfileFill]), else the line's colour fading to nothing
        if (g.steepFill == null) drawPath(g.area, g.areaBrush)
        else g.steepFill.forEachIndexed { k, p -> if (!p.isEmpty) drawPath(p, STEEP_COLORS[k]) }
        drawPath(g.line, color, style = g.lineStroke)

        // the way done (Navigate): pale over the part behind, a thin line and the position dot where the walker is – the
        // cached paths stay, only this moves
        doneM?.let { d ->
            val share = NavProfile.doneShare(d, data.total)
            val cx = left + share * (size.width - left)
            if (share > 0f) drawRect(paper.copy(alpha = 0.62f), Offset(left, top), androidx.compose.ui.geometry.Size(cx - left, bottom - top))
            drawLine(OnPathColors.Position.copy(alpha = 0.7f), Offset(cx, top), Offset(cx, bottom), 1.5.dp.toPx())
            val cy = g.y(eleAt(data, share * data.total))
            drawCircle(Color.White, 7.dp.toPx(), Offset(cx, cy))
            drawCircle(OnPathColors.Position, 5.dp.toPx(), Offset(cx, cy))
        }

        // stop signs on the line: where each stop lies (distance from the profile's start), small, white ring
        for (m in marks) {
            val at = if (m.goal) m.distanceM.coerceAtMost(data.total) else m.distanceM
            if (at < 0 || at > data.total) continue
            val cx = g.x(at); val cy = g.y(eleAt(data, at))
            drawCircle(Color.White, 8.dp.toPx(), Offset(cx, cy))
            drawCircle(if (m.goal) OnPathColors.PointGoal else if (m.start) OnPathColors.PointStart else OnPathColors.PointStop, 6.5.dp.toPx(), Offset(cx, cy))
            // the goal: a small flag like on the map and in Navigate (owner, polish 7)
            if (m.goal) drawPath(GoalFlag.path(cx, cy, 9.dp.toPx()), Color.White)
            else {
                val t = measurer.measure(m.number.toString(), markStyle)
                drawText(t, topLeft = Offset(cx - t.size.width / 2f, cy - t.size.height / 2f))
            }
        }

        cursor?.let { i ->
            val cx = g.x(data.dist[i]); val cy = g.y(data.ele[i])
            drawLine(Color(0xFF333333), Offset(cx, top), Offset(cx, bottom), 1.5f)
            drawCircle(Color.White, 6.dp.toPx(), Offset(cx, cy))
            drawCircle(color, 4.dp.toPx(), Offset(cx, cy))
            // "1,2 km · noch 3,4 km · ↑ 200 m · 8 %" (owner, [ProfileScrub])
            val said = "${Format.distance(data.dist[i])} · ${leftWord.replace("%1\$s", Format.distance(data.total - data.dist[i]))} · " +
                "↑ ${Format.meters(ProfileScrub.ascentTo(data, i))} · ${ProfileScrub.gradeAt(data, i)} %"
            val t = measurer.measure(instrument(said, labelStyle), labelStyle)
            val tx = (cx - t.size.width / 2).coerceIn(left, (size.width - t.size.width).coerceAtLeast(left))
            drawRect(Color(0xEEFFFFFF), Offset(tx - 4, edge), androidx.compose.ui.geometry.Size(t.size.width + 8f, t.size.height.toFloat()))
            drawText(t, topLeft = Offset(tx, edge))
        }
    }
}

private val GRID = Color(0x22000000)
/** The four steps of green, in the order of [RouteSummary.Steepness]: light = flat, strong = steep. */
private val STEEP_COLORS = listOf(OnPathColors.ProfileFlat, OnPathColors.ProfileModerate, OnPathColors.ProfileSteep, OnPathColors.ProfileVerySteep)

/**
 * The profile's paths for one route, built once per drawing size. Unit tested (ProfileCacheTest): asking again for the
 * same size returns the same geometry.
 */
internal class ProfileCache(private val data: ProfileData, private val steep: List<RouteSummary.Steepness>?, private val color: Color) {
    class Geometry(
        val x: (Double) -> Float, val y: (Double) -> Float,
        val line: Path, val area: Path, val areaBrush: Brush,
        val lineStroke: Stroke,
        /** The fill under the line, one path per steepness step (4 draws, not one per segment); null without steepness. */
        val steepFill: List<Path>? = null,
    )
    private var key: List<Float>? = null
    private var geometry: Geometry? = null
    /** How often the paths were really built (tests). */
    var builds = 0
        private set

    private val range = (data.max - data.min).coerceAtLeast(20.0)
    private val minE = data.min - range * 0.08
    private val maxE = data.max + range * 0.08
    private var shareKey = Double.NaN
    private var share = 0f

    /** How high the line gets (0 = bottom, 1 = top of the drawing) from [part] of the way (0..1) to its end. */
    fun shareFrom(part: Double): Float {
        if (part != shareKey) {
            share = ((ProfileAxis.highestFrom(data, part.coerceIn(0.0, 1.0) * data.total) - minE) / (maxE - minE)).toFloat()
            shareKey = part
        }
        return share
    }

    fun geometry(width: Float, left: Float, top: Float, bottom: Float, lineW: Float, steepW: Float): Geometry {
        val k = listOf(width, left, top, bottom, lineW, steepW)
        geometry?.let { if (k == key) return it }
        builds++
        val w = width - left
        val x = { d: Double -> left + (d / data.total * w).toFloat() }
        val y = { e: Double -> (bottom - (e - minE) / (maxE - minE) * (bottom - top)).toFloat() }
        // about the pixel width: first / lowest / highest / last point per pixel column (a 250 km route would draw 10k+
        // vertices per frame); peaks and valleys stay exact
        val keep = columnIndices(data.dist, data.ele, data.total, w.toInt().coerceAtLeast(1))
        val line = Path()
        for (k in keep.indices) {
            val i = keep[k]
            val px = x(data.dist[i]); val py = y(data.ele[i])
            if (k == 0) line.moveTo(px, py) else line.lineTo(px, py)
        }
        val area = Path().apply {
            addPath(line)
            // under the line only: the way may begin or end without heights ([ProfileData.total])
            lineTo(x(data.dist.last()), bottom); lineTo(x(data.dist.first()), bottom); close()
        }
        val steepFill = steep?.let { s ->
            val paths = List(STEEP_COLORS.size) { Path() }
            for (r in ProfileFill.runs(keep, s.map { it.ordinal })) paths[r.cls].apply {
                // the step edges on whole pixels: two steps meet without a light seam or a dark double line
                val x0 = kotlin.math.round(x(data.dist[keep[r.from]])); val x1 = kotlin.math.round(x(data.dist[keep[r.to]]))
                moveTo(x0, bottom); lineTo(x0, y(data.ele[keep[r.from]]))
                for (q in r.from + 1 until r.to) lineTo(x(data.dist[keep[q]]), y(data.ele[keep[q]]))
                lineTo(x1, y(data.ele[keep[r.to]])); lineTo(x1, bottom); close()
            }
            paths
        }
        val g = Geometry(x, y, line, area,
            Brush.verticalGradient(listOf(color.copy(alpha = 0.30f), color.copy(alpha = 0f)), top, bottom),
            if (steep == null) Stroke(width = lineW) else Stroke(width = steepW, cap = StrokeCap.Round, join = StrokeJoin.Round),
            steepFill)
        key = k
        geometry = g
        return g
    }
}

/** One-line legend for the gradient colours. */
@Composable
fun GradientLegend() {
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
        listOf("< 5 %", "5–10 %", "10–15 %", "> 15 %").forEachIndexed { k, t ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.width(12.dp).height(10.dp).background(STEEP_COLORS[k]))
                Spacer(Modifier.width(4.dp))
                Text(t, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

/** A point on the profile: metres from the profile's start (the goal: at most its end), its number, the goal, the start. */
data class ProfileMark(val distanceM: Double, val number: Int, val goal: Boolean, val start: Boolean = false)

/**
 * The plan's points on its profile (Chriss 2026-12-27): start, stops and goal at their places along the route, with the
 * map's numbers; a round trip ends at the goal's flag. Stops first – start and goal lie on top. None without a route line.
 */
internal fun profileMarks(rows: List<com.onpath.app.routing.PlanPointRow>): List<ProfileMark> {
    val at = rows.filter { it.atM != null }
    if (at.size < 2 && at.none { it.loop }) return emptyList()
    val loop = at.any { it.loop }
    val marks = at.map { ProfileMark(it.atM!!, it.planIndex + 1, goal = !loop && it === at.last(), start = it.planIndex == 0) }
    val end = if (loop) listOf(ProfileMark(Double.MAX_VALUE, rows.size + 1, goal = true)) else emptyList()
    return (marks + end).sortedBy { it.start || it.goal }
}

/** The profile's elevation at [d] metres from its start (linear between the kept points). */
internal fun eleAt(data: ProfileData, d: Double): Double {
    val dist = data.dist
    if (d <= dist.first()) return data.ele.first()
    if (d >= dist.last()) return data.ele.last()
    var lo = 0; var hi = dist.size - 1
    while (hi - lo > 1) { val mid = (lo + hi) / 2; if (dist[mid] <= d) lo = mid else hi = mid }
    val t = (d - dist[lo]) / (dist[hi] - dist[lo]).coerceAtLeast(1e-9)
    return data.ele[lo] + t * (data.ele[hi] - data.ele[lo])
}

/** The goal's flag (Material "flag", 24-unit grid) centred on (cx, cy), [size] px high – profile and map draw the same. */
internal object GoalFlag {
    /** The outline as (x, y) pairs on the 24 grid. */
    val OUTLINE = floatArrayOf(14.4f, 6f, 14f, 4f, 5f, 4f, 5f, 21f, 7f, 21f, 7f, 14f, 12.6f, 14f, 13f, 16f, 20f, 16f, 20f, 6f)

    fun path(cx: Float, cy: Float, size: Float): Path {
        val k = size / 17f // the flag spans 4..21 on the grid
        val ox = cx - 12.5f * k; val oy = cy - 12.5f * k
        return Path().apply {
            for (i in OUTLINE.indices step 2) {
                val px = ox + OUTLINE[i] * k; val py = oy + OUTLINE[i + 1] * k
                if (i == 0) moveTo(px, py) else lineTo(px, py)
            }
            close()
        }
    }
}
