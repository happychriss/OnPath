package com.onpath.app.ui

import com.onpath.app.data.DataFiles
import com.onpath.app.data.Prefs
import com.onpath.app.recording.RecState
import com.onpath.app.routing.Activity
import kotlinx.coroutines.flow.StateFlow

/** The app's [ImportExportHost]: each member hands the call to the view model member the slice's old body called. */
class AppImportExportHost(private val vm: AppViewModel) : ImportExportHost {
    override val recState: StateFlow<RecState?> get() = vm.recState
    override val dataFiles: DataFiles get() = vm.dataFiles
    override val prefs: Prefs get() = vm.prefs
    override val cells: com.onpath.app.cells.MapCells get() = vm.cells
    override val sync: com.onpath.app.plansync.PlanSync get() = vm.sync
    override val events: MutableList<UiEvent> get() = vm.events
    override val activity: Activity get() = vm.planRoute.activity
    override val showSettings: Boolean get() = vm.settingsSlice.showSettings
    override var dataBusy: String?
        get() = vm.dataBusy
        set(v) { vm.dataBusy = v }
    override var restoreProgress: String?
        get() = vm.restoreProgress
        set(v) { vm.restoreProgress = v }
    override var restoreOffer: Boolean
        get() = vm.restoreOffer
        set(v) { vm.restoreOffer = v }
    override var restartForData: Boolean
        get() = vm.restartForData
        set(v) { vm.restartForData = v }
    override var styleVersion: Int
        get() = vm.styleVersion
        set(v) { vm.styleVersion = v }
    override var busy: Busy?
        get() = vm.notices.busy
        set(v) { vm.notices.busy = v }
    override var sac: Int
        get() = vm.planRoute.sac
        set(v) { vm.planRoute.sac = v }
    override var routesOpen: Boolean
        get() = vm.routes.open
        set(v) { vm.routes.open = v }
    override var savedPlaces: com.onpath.app.search.SavedPlaces?
        get() = vm.keptPlaces.savedPlaces
        set(v) { vm.keptPlaces.savedPlaces = v }
    override fun recheckData() = vm.recheckData()
    override fun packageNote() = vm.packageNote()
    override fun say(text: String, kind: NoticeKind, place: NoticePlace) = vm.notices.say(text, kind, place)
    override fun sayInfo(text: String, place: NoticePlace) = vm.notices.sayInfo(text, place)
    override fun sayError(text: String, place: NoticePlace) = vm.notices.sayError(text, place)
    override fun refreshTours() = vm.routesFlow.refreshTours()
    override fun planFactors(a: Activity) = vm.planRoute.planFactors(a)
    override fun defaultName(prefix: String) = vm.defaultName(prefix)
    override fun selectActivity(a: Activity, userChange: Boolean) = vm.planRoute.selectActivity(a, userChange)
    override fun showTrack(s: ShownTrack) = vm.routesFlow.showTrack(s)
}
