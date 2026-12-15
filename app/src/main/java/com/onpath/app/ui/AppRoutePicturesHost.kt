package com.onpath.app.ui

import com.onpath.app.data.AppSettings
import com.onpath.app.data.DataFiles
import com.onpath.app.data.Tour
import com.onpath.app.domain.AppMode
import com.onpath.app.recording.RecState
import kotlinx.coroutines.flow.StateFlow

/** The app's [RoutePicturesHost]: each member hands the call to the view model member the slice's old body called. */
class AppRoutePicturesHost(private val vm: AppViewModel) : RoutePicturesHost {
    override val mode: AppMode get() = vm.tourSession.mode
    override val recState: StateFlow<RecState?> get() = vm.recState
    override val settings: AppSettings get() = vm.settingsSlice.settings
    override val dataFiles: DataFiles get() = vm.dataFiles
    override val devToolsShown: Boolean get() = vm.settingsSlice.devToolsShown
    override fun detailedAreas() = vm.mapData.detailedAreas()
    override fun packageAreas() = vm.mapData.packageAreas()
    override suspend fun followedPlanLine(t: Tour) = vm.followedPlanLine(t)
}
