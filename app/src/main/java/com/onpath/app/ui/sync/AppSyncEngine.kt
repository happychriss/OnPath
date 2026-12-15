package com.onpath.app.ui.sync

import com.onpath.app.ui.AppViewModel

/** The app's [SyncEngine]: the plan sync's state and calls, one call each. */
class AppSyncEngine(private val vm: AppViewModel) : SyncEngine {
    override val state get() = vm.sync.state
    override val marks get() = vm.sync.files.marks.state
    override fun loadMarks() { vm.sync.files.marks.all() }
    override fun markSeen(uuid: String) { vm.sync.files.marks.remove(uuid) }
    override fun start() { vm.sync.start() }
    override fun quiet() = vm.sync.quiet()
    override fun busy() = vm.sync.busy()
    override fun request(why: String, manual: Boolean) { vm.sync.request(why, manual) }
    override fun poll(why: String) = vm.sync.poll(why)
}
