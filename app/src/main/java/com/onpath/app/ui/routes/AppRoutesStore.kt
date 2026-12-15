package com.onpath.app.ui.routes

import com.onpath.app.ui.AppViewModel

/** The app's [RoutesStore]: My routes' list, the recycle bin and the deletes over the tour database. */
class AppRoutesStore(private val vm: AppViewModel) : RoutesStore {
    override fun listTours() = vm.db.listTours()
    override fun listDeleted() = vm.db.listDeleted()
    override fun setDraft(id: Long, draft: Boolean) = vm.db.setDraft(id, draft)
    override fun setDeleted(id: Long, deletedMs: Long?) = vm.db.setDeleted(id, deletedMs)
    override fun loadSegments(id: Long) = vm.db.loadSegments(id)
    override fun deleteForGood(id: Long) { vm.db.deleteTour(id) }
    override fun rename(id: Long, name: String) = vm.db.rename(id, name)
}
