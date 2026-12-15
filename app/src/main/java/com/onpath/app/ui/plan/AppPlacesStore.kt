package com.onpath.app.ui.plan

import com.onpath.app.backup.Backups
import com.onpath.app.search.SavedPlaces
import com.onpath.app.ui.AppViewModel

/** The app's [PlacesStore]: the kept places in the search store; each member passes the old arguments on unchanged. */
class AppPlacesStore(private val vm: AppViewModel) : PlacesStore {
    override fun saved(): SavedPlaces = vm.searchStore.saved()
    override fun update(change: (SavedPlaces) -> SavedPlaces): SavedPlaces =
        vm.searchStore.update(change = change)
    override fun backupChanged() = Backups.placesChanged(vm.getApplication())
    override fun syncChanged() = vm.sync.changed("kept places")
}
