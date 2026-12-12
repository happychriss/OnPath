package com.onpath.app.ui

import android.graphics.PointF
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.unit.dp
import com.onpath.app.debug.Problems
import com.onpath.app.domain.PointDrag
import com.onpath.app.domain.PointDrag.Press.Event
import com.onpath.app.domain.PointMarks
import com.onpath.app.map.MapController
import com.onpath.app.routing.GeoPoint

/** The plan point the finger moves on this host's map ([PointDrag]): where the finger is, and what its lift does to the plan. */
internal class PointInAir(private val vm: AppViewModel) {
    /** The point as it was when it lifted. */
    class Lifted(val index: Int, val was: GeoPoint)

    var lifted by mutableStateOf<Lifted?>(null); private set
    var finger by mutableStateOf(Offset.Zero); private set

    /** Whether the plan point [index] under the finger may move now (only looked up for a press on a point). */
    fun mayLift(index: Int): Boolean = index >= 0 && vm.prefs.movePlanPoints && editable() &&
        PointDrag.liftable(vm.plan.points.toList(), index, vm.tourEdits.tourPassed())

    /** The map takes edits, as for any hold (MapHost.handlePress). */
    private fun editable() = vm.canEditMap && !vm.routePeek && !vm.suggest.searching

    fun on(event: Event, index: Int, at: Offset, c: MapController?) {
        when (event) {
            Event.LIFT -> {
                val p = vm.plan.points.getOrNull(index) ?: return
                vm.map.userMovedMap = true // the start camera must not jump under the finger
                vm.placeMenus.closeMapOverlays("a point is moved on the map")
                finger = at; lifted = Lifted(index, p); vm.planEdit.pointInAir = index
            }
            Event.MOVE -> finger = at
            Event.DROP -> { finger = at; drop(c) }
            Event.BACK -> end()
            Event.MENU, Event.NONE -> {}
        }
    }

    private fun drop(c: MapController?) {
        val l = lifted ?: return
        val to = c?.let { spot(it) }
        end()
        if (to != null && editable()) vm.planEdit.movePointOnMap(l.index, l.was, to)
        else Problems.trace("plan", "Point ${l.index + 1} put back: the map takes no edit now")
    }

    /** The place on the map the point stands on: [PointDrag.LIFT_DP] above the finger. */
    private fun spot(c: MapController): GeoPoint? = try {
        c.map.projection.fromScreenLocation(PointF(finger.x, finger.y - c.dpToPx(PointDrag.LIFT_DP))).let { GeoPoint(it.latitude, it.longitude) }
    } catch (e: Exception) {
        Problems.warn("map", "Moved point not placed on the map, it stays where it was", e); null
    }

    fun end() { lifted = null; vm.planEdit.pointInAir = null }

    /** The points the moved one is joined to, on the screen. */
    fun neighbours(c: MapController): List<Offset> {
        val l = lifted ?: return emptyList()
        val pts = vm.plan.points.toList()
        return PointDrag.neighbours(pts, l.index).mapNotNull { i -> c.toScreen(pts[i])?.let { Offset(it.x, it.y) } }
    }

    fun points(): List<GeoPoint> = vm.plan.points.toList()
}

/** The moved point: its mark, bigger and with a shadow, on a stem whose foot is the spot; dashed lines to its neighbours. */
@Composable
internal fun PointDragLayer(air: PointInAir, c: MapController?) {
    val l = air.lifted ?: return
    c ?: return
    val kind = remember(l) { PointMarks.kinds(air.points()).getOrNull(l.index) }
    val hex = when (kind) { "s" -> MapController.POINT_START_COLOR; "e" -> MapController.POINT_GOAL_COLOR; else -> MapController.POINT_STOP_COLOR }
    val mark = remember(l, c) { c.marker(l.index + 1, hex, flag = kind == "e", density = c.dpToPx(MARK_SCALE)).asImageBitmap() }
    val color = Color(android.graphics.Color.parseColor(hex))
    Canvas(Modifier.fillMaxSize()) {
        val foot = air.finger - Offset(0f, PointDrag.LIFT_DP.dp.toPx())
        val dash = PathEffect.dashPathEffect(floatArrayOf(8.dp.toPx(), 7.dp.toPx()))
        for (n in air.neighbours(c)) {
            drawLine(Color.White, n, foot, 6.dp.toPx(), StrokeCap.Round)
            drawLine(OnPathColors.Route, n, foot, 3.dp.toPx(), StrokeCap.Round, dash)
        }
        val r = mark.width / 2f
        val head = foot - Offset(0f, r + 16.dp.toPx())
        drawOval(Color.Black.copy(alpha = 0.22f), foot - Offset(9.dp.toPx(), 3.dp.toPx()), Size(18.dp.toPx(), 7.dp.toPx()))
        drawLine(Color.White, head, foot, 6.dp.toPx(), StrokeCap.Round)
        drawLine(color, head, foot, 3.dp.toPx(), StrokeCap.Round)
        drawCircle(Color.White, 5.dp.toPx(), foot); drawCircle(color, 3.dp.toPx(), foot)
        drawCircle(Color.Black.copy(alpha = 0.10f), r * 1.3f, head + Offset(0f, 4.dp.toPx()))
        drawCircle(Color.Black.copy(alpha = 0.16f), r * 1.15f, head + Offset(0f, 2.dp.toPx()))
        drawCircle(Color.White, r + 3.dp.toPx(), head)
        drawImage(mark, head - Offset(r, r))
    }
}

/** The mark in the air, against the one on the map (30 dp). */
private const val MARK_SCALE = 1.3f
