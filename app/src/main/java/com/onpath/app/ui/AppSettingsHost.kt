package com.onpath.app.ui

import com.onpath.app.domain.AppMode

/** The app's [SettingsHost]: each member hands the call to the view model member the slice's old body called. */
class AppSettingsHost(private val vm: AppViewModel) : SettingsHost {
    override val planMapShown: Boolean get() = vm.tourSession.mode == AppMode.PLAN && !vm.searchFlow.searchOpen
    override fun clearOfflineResult() { vm.mapData.offlineResult = null }
    override fun syncEndedSeen() = vm.sync.endedSeen()
    override fun mapsWifiOnly(on: Boolean) { vm.cells.wifiOnly = on }
    override fun retime() = vm.planRoute.retime()
    override val tourRecording: Boolean get() = vm.recState.value != null
    override fun recordingSettingsChanged() = vm.recording.settingsChanged()
    override fun markedTrailsChanged() = vm.planRoute.markedTrailsChanged()
}
