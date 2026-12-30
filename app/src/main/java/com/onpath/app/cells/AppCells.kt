package com.onpath.app.cells

import android.content.Context
import com.onpath.app.BuildConfig
import com.onpath.app.data.DataFiles
import com.onpath.app.data.DataStorage
import com.onpath.app.debug.Problems
import com.onpath.app.data.MapServer
import com.onpath.app.routing.RouterClassHash
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * The one [MapCells] of the app process (UI, and later the recording service for T5), started on first use.
 * Server URL and key come from the build ([MapServer]); without a key requests fail with a plain reason.
 */
object AppCells {
    @Volatile private var instance: MapCells? = null

    /** The instance when it was started already (health line), else null – never starts it. */
    fun peek(): MapCells? = instance

    fun get(context: Context): MapCells = instance ?: synchronized(this) {
        instance ?: create(context.applicationContext).also { instance = it }
    }

    private fun create(app: Context): MapCells {
        val net = AndroidNetworkStatus(app)
        val api = MapServer.appKey.takeIf { it.isNotBlank() }?.let { CellApi(MapServer.apiUrl, it, BuildConfig.VERSION_NAME) }
        val cells = MapCells(CellStore(DataFiles(app).dir), api, net, CoroutineScope(SupervisorJob() + Dispatchers.IO +
            com.onpath.app.debug.problemsHandler("cells", "Unexpected error in map loading")), BuildConfig.VERSION_NAME,
            routerClassHash = { profileHash(app) }, storage = DataStorage.get(app),
            newerWanted = newerWanted(app))
        net.listen { cells.networkChanged() }
        cells.start()
        if (api != null) refetchAddresses(cells, api)
        return cells
    }

    /**
     * Address files a failed finish step left out (backlog after 5946071da) are fetched again once, a minute after the start
     * (the first map comes first), under the map setting's Wi-Fi rule; a failure waits for the next start ([AddressFetch]).
     */
    private fun refetchAddresses(cells: MapCells, api: CellApi) {
        CoroutineScope(SupervisorJob() + Dispatchers.IO + com.onpath.app.debug.problemsHandler("cells", "Address refetch failed")).launch {
            kotlinx.coroutines.delay(60_000)
            if (AddressFetch.missing(cells.store).isEmpty()) return@launch
            if (cells.wifiOnly && !cells.unmetered()) { Problems.info("cells", "Address files missing – not fetched (maps only on Wi-Fi)"); return@launch }
            AddressFetch(cells.store, api).fetchMissing()
        }
    }

    /** „Karten im WLAN aktuell halten“ is on and the battery allows it ([NewerMaps.phoneAllows]); asked again while it loads. */
    private fun newerWanted(app: Context): () -> Boolean {
        val prefs = com.onpath.app.data.Prefs(app)
        return {
            try {
                val power = app.getSystemService(Context.POWER_SERVICE) as android.os.PowerManager
                NewerMaps.phoneAllows(prefs.mapsKeepFresh, power.isPowerSaveMode, batteryLevel(app))
            } catch (e: Exception) { Problems.warn("cells", "Battery state unreadable; no newer maps by themselves now", e); false }
        }
    }

    /** Percent from Android's sticky battery broadcast, null = not known. */
    private fun batteryLevel(app: Context): Int? {
        val i = app.registerReceiver(null, android.content.IntentFilter(android.content.Intent.ACTION_BATTERY_CHANGED)) ?: return null
        val level = i.getIntExtra(android.os.BatteryManager.EXTRA_LEVEL, -1); val scale = i.getIntExtra(android.os.BatteryManager.EXTRA_SCALE, -1)
        return if (level < 0 || scale <= 0) null else level * 100 / scale
    }

    /** Hash of the routing profiles this app ships (assets/brouter, the files BRouterEngine installs); null when unreadable. */
    private fun profileHash(app: Context): String? = try {
        RouterClassHash.of { name -> app.assets.open("brouter/$name").use { it.readBytes() } }
    } catch (e: Exception) {
        Problems.warn("routing", "Routing profile hash unknown; map router classes not compared", e)
        null
    }
}
