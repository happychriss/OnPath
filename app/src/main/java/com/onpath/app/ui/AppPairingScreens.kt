package com.onpath.app.ui


/** The app's [PairingFlow.Screens]: each member hands the call to the view model member the slice's old body called. */
class AppPairingScreens(private val vm: AppViewModel) : PairingFlow.Screens {
    override var showSettings: Boolean
        get() = vm.settingsSlice.showSettings
        set(v) { vm.settingsSlice.showSettings = v }
    override var settingsPage: SettingsPage?
        get() = vm.settingsSlice.settingsPage
        set(v) { vm.settingsSlice.settingsPage = v }
    override var routesOpen: Boolean
        get() = vm.routes.open
        set(v) { vm.routes.open = v }
    override var syncNote: SyncNote?
        get() = vm.syncNote
        set(v) { vm.syncNote = v }
    override fun openSettings(page: SettingsPage?) = vm.settingsSlice.openSettings(page)
    override fun say(text: String, kind: NoticeKind, place: NoticePlace) = vm.notices.say(text, kind, place)
}
