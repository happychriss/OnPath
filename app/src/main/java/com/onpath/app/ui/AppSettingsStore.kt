package com.onpath.app.ui

import com.onpath.app.data.AppSettings
import com.onpath.app.map.ReliefAuto

/** The app's [SettingsStore]: the settings in the preferences, the routing files and the routing fingerprint. */
class AppSettingsStore(private val vm: AppViewModel) : SettingsStore {
    override var settings: AppSettings
        get() = vm.prefs.settings
        set(v) { vm.prefs.settings = v }
    override var reliefAuto: ReliefAuto.State
        get() = vm.prefs.reliefAuto
        set(v) { vm.prefs.reliefAuto = v }
    override var devToolsUnlocked: Boolean
        get() = vm.prefs.devToolsUnlocked
        set(v) { vm.prefs.devToolsUnlocked = v }
    override var diagnosticsSeenMs: Long
        get() = vm.prefs.diagnosticsSeenMs
        set(v) { vm.prefs.diagnosticsSeenMs = v }
    override fun rd5Files(): List<java.io.File> = vm.dataFiles.segmentsDir.listFiles { f -> f.name.endsWith(".rd5") }.orEmpty().toList()
    override fun fingerprint(): String = vm.routingFingerprint
}
