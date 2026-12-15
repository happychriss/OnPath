package com.onpath.app.ui.plan

import com.onpath.app.poi.Poi
import com.onpath.app.search.Place
import com.onpath.app.ui.AppViewModel

/** The app's [KeptPlacesHost]: each member hands the call to the view model member the slice's old body called. */
class AppKeptPlacesHost(private val vm: AppViewModel) : KeptPlacesHost {
    override fun searchMark(): Place? = vm.searchFlow.searchMark
    override fun isCandidate(poi: Poi): Boolean = vm.searchFlow.isCandidate(poi)
}
