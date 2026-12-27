package com.onpath.app.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.onpath.app.debug.Problems
import com.onpath.app.domain.AppMode
import com.onpath.app.map.MapController
import com.onpath.app.navigation.NavPrompt
import com.onpath.app.navigation.NavState
import com.onpath.app.navigation.RouteDifference
import com.onpath.app.routing.GeoPoint
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/** DRAFT: today's map or the new one – one build draws both pictures. */
object QuestionViewDraft { var on by mutableStateOf(false); var room by mutableStateOf(RouteDifference.ROOM) }

/**
 * DRAFT (Chriss 2026-12-27): while „Neue Route nehmen?“ is open the map shows the stretch where the old and the new way differ, one
 * step further out, and only that stretch is dashed. After the answer the map goes back to the position – unless a finger moved it.
 */
@Composable
internal fun QuestionView(vm: AppViewModel, c: MapController, nav: NavState?) {
    val q = nav?.prompt as? NavPrompt.Question
    var shownAt by remember { mutableStateOf(0L) }
    var zoomBefore by remember { mutableStateOf<Double?>(null) }
    LaunchedEffect(c, q?.id, QuestionViewDraft.on, QuestionViewDraft.room) {
        if (q == null) {
            c.setNavProposal(null)
            if (shownAt != 0L && vm.map.lastMapTouchMs < shownAt && vm.tourSession.mode == AppMode.NAVIGATE) {
                vm.tourSession.navStartZoom = zoomBefore
                vm.map.followMe = true
            }
            shownAt = 0L
            return@LaunchedEffect
        }
        c.setNavProposal(q.line)
        if (!QuestionViewDraft.on) return@LaunchedEffect
        val old = nav.line
        val d = withContext(Dispatchers.Default) { RouteDifference.of(old, q.line) }
        Problems.trace("navigation", "Question view: ${d.fresh.size} pieces, ${d.freshM.toInt()} m of the new way differ")
        if (d.fresh.isEmpty()) return@LaunchedEffect
        c.setTrack(MapController.SRC_NAV_PROPOSAL, d.fresh)
        delay(WholeRoute.SETTLE_MS) // the box stands: the free room is known
        if (shownAt == 0L) zoomBefore = c.map.cameraPosition.zoom
        shownAt = android.os.SystemClock.uptimeMillis()
        val here = vm.tracker.location.value?.let { GeoPoint(it.latitude, it.longitude) }
        vm.map.followMe = false; vm.map.freeLookAt = null
        vm.events += UiEvent.Fit(d.view(here, QuestionViewDraft.room))
    }
}
