package com.onpath.app.ui.plan

import com.onpath.app.ui.AppViewModel

/** The app's [KeptPlacesHost]: each member hands the call to the view model member the slice's old body called. */
class AppKeptPlacesHost(private val vm: AppViewModel) : KeptPlacesHost {
    override fun searchMark(): com.onpath.app.search.Place? = vm.searchFlow.searchMark
    override fun isCandidate(poi: com.onpath.app.poi.Poi): Boolean = vm.searchFlow.isCandidate(poi)
}
