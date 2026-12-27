package com.onpath.app.ui.plan

import android.app.Application
import com.onpath.app.debug.Problems
import com.onpath.app.routing.EngineProvider
import com.onpath.app.routing.Rd5Parts
import com.onpath.app.ui.AppViewModel
import java.io.File

/** The app's [RouterPort]: the routing engine, its fingerprints, the leg cache folder and the part versions of the routing data. */
class AppRouterPort(private val vm: AppViewModel) : RouterPort {
    override fun create() = EngineProvider.create(vm.getApplication(), vm.dataFiles.segmentsDir)
    override val isRealRouter: Boolean get() = EngineProvider.isRealRouter
    override fun fingerprint(): String = vm.routingFingerprint
    override fun fingerprint(trails: Int): String = EngineProvider.fingerprint(vm.getApplication(), trails)
    override val legsDir: File get() = File(vm.getApplication<Application>().filesDir, "legs")
    // the database knows it from the app's start on, before the service is back; not readable = as if one runs
    override fun tourOpen(): Boolean = vm.recState.value != null || try { vm.db.findActiveRecording() != null } catch (e: Exception) {
        Problems.warn("routing", "Open tour not read; a stored walk stays as it is", e); true
    }
    override fun partVersion(part: Rd5Parts.Part) = vm.mapData.routingData.store.partVersion(part)
}
