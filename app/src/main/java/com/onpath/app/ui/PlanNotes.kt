package com.onpath.app.ui

import com.onpath.app.domain.AppMode
import com.onpath.strings.*
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.LocationSearching
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.dp

/**
 * The one quiet note on the Plan map: Plan's only GPS words, after the user's own tap (owner, PlanGps), else a short INFO
 * (vm.say → NoticeSurface.MAP_LINE, e.g. "Relief off – the map runs smoother"), which goes by itself after MapNote.MS.
 * It stands under the overview pill's row, or under what really stands there ([pillPx] high, 0 = nothing: two lines at a
 * large font), and moves up before the sheet ([sheetPx] high) would cover it.
 */
@Composable
internal fun PlanNoteHost(vm: AppViewModel, pillPx: Int, sheetPx: () -> Int) {
    if (vm.tourSession.mode != AppMode.PLAN || vm.searchFlow.searchOpen) return
    val gps = vm.map.planGpsNote
    val text = when (gps) {
        PlanGps.Note.SEARCHING -> str(Res.string.plan_searching_gps)
        PlanGps.Note.TURN_NEEDS_POSITION -> str(Res.string.msg_no_position_turn)
        PlanGps.Note.ROUTE_BACK_NO_POSITION -> str(Res.string.msg_route_back_no_position)
        PlanGps.Note.ONE_POINT_NO_POSITION -> str(Res.string.msg_one_point_no_position)
        null -> vm.notices.mapNote?.text ?: return
    }
    val rowTop = MessagePlacement.topDp(MessageScreen.PLAN, planTopDp = creditBlockDp())
    val strip = if (vm.mapData.backgroundStripShown) vm.mapData.backgroundStripBottomDp else null
    QuietPill(text, if (gps != null) Icons.Outlined.LocationSearching else Icons.Outlined.Info,
        Modifier.statusBarsPadding().fillMaxSize()
            .padding(start = PlanGps.noteStartDp(activityButtonShown = false).dp, end = OverviewPillPlace.EDGE_DP.dp)
            .layout { note, c ->
                val p = note.measure(c.copy(minWidth = 0, minHeight = 0))
                val gap = MessagePlacement.GAP_DP.dp.roundToPx()
                val pillTop = OverviewPillPlace.topDp(rowTop, strip).dp.roundToPx()
                val highest = if (pillPx > 0) pillTop + pillPx + gap else pillTop
                layout(c.maxWidth, c.maxHeight) {
                    p.place(0, PlanGps.noteTopPx(maxOf(PlanGps.noteTopDp(rowTop, strip).dp.roundToPx(), highest), highest,
                        p.height, sheetTopPx = c.maxHeight - sheetPx(), gapPx = gap))
                }
            })
}
