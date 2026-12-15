package com.onpath.app.ui.sync

import android.content.Intent
import com.onpath.app.routing.GeoPoint
import com.onpath.app.routing.SharedPlan
import com.onpath.app.ui.AppViewModel
import com.onpath.app.ui.NoticePlace
import com.onpath.app.ui.SettingsPage
import com.onpath.app.ui.UiEvent
import com.onpath.strings.*
import kotlinx.coroutines.flow.first

/** The app's [PlanLinkHost]: each member hands the call to the view model member the slice's old body called. */
class AppPlanLinkHost(private val vm: AppViewModel) : PlanLinkHost {
    override fun backToMap() {
        vm.routes.open = false; vm.settingsSlice.showSettings = false; vm.mapData.offlineResult = null; vm.planRoute.timeDetails = null; vm.planEdit.routeDetailsOpen = false; vm.searchFlow.searchOpen = false
        vm.placeMenus.closeMapOverlays()
    }
    override fun sayError(text: String, place: NoticePlace) { vm.notices.sayError(text, place) }
    override fun receivePairing(secret: ByteArray, via: String) { if (!vm.pairing.startedInRoutes) backToMap(); vm.pairing.receivePairing(secret, via) }
    override fun openSyncSettings() { vm.settingsSlice.openSettings(SettingsPage.SYNC) }
    override suspend fun startModeKnown() {
        if (!vm.map.startModeKnown) androidx.compose.runtime.snapshotFlow { vm.map.startModeKnown }.first { it }
    }
    override fun navigating(): Boolean = vm.routesGo.navigating(vm.recState.value != null)
    override fun planPoints(): List<GeoPoint> = vm.plan.points.toList()
    override fun savedPoints(): List<GeoPoint>? = vm.plan.savedPoints
    override fun open(plan: SharedPlan, via: String) { if (vm.routesFlow.shown != null) vm.routesFlow.closeShown(); vm.routesGo.openSharedPlan(plan, via) }
    override fun share(link: String, title: String?) {
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, link)
            title?.let { putExtra(Intent.EXTRA_SUBJECT, it) }
        }
        vm.events += UiEvent.Share(Intent.createChooser(send, Txt.s(Res.string.plan_share_plan)))
    }
    override var storedLinkPoints: List<GeoPoint>?
        get() = vm.prefs.planLinkPoints
        set(v) { vm.prefs.planLinkPoints = v }
}
