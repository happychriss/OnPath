package com.onpath.app.ui

import android.app.Application
import com.onpath.app.cells.BrowserToursLoad
import com.onpath.app.cells.MapCells
import com.onpath.app.cells.StoredBrowserToursDay
import com.onpath.app.debug.launchSafe
import com.onpath.app.ui.routes.ToursStore
import com.onpath.app.ui.sync.ToursMapCount
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.drop

/**
 * Browser tours load their maps by themselves (owner + captain): the app's [ToursMapCount] – „Karten nur im WLAN“ and
 * the network from [MapCells], the free storage of the map store, the day's count in its own preferences file; a joined map
 * area (a new generation) makes the rows (⟳ → ✓) and the queue look again, and so does Wi-Fi coming (no timer of its own). My routes reads [ToursMapCount.maps].
 */
internal fun browserToursQueue(app: Application, tours: ToursStore, cells: () -> MapCells, scope: CoroutineScope): ToursMapCount {
    val q = ToursMapCount(tours, cells, scope, Dispatchers.IO,
        net = { BrowserToursLoad.Net(cells().wifiOnly, cells().unmetered()) },
        freeBytes = { cells().store.root.apply { mkdirs() }.usableSpace.takeIf { it > 0 } },
        dayCount = StoredBrowserToursDay(com.onpath.app.data.SharedPrefsStore(app.getSharedPreferences(StoredBrowserToursDay.FILE, android.content.Context.MODE_PRIVATE))))
    scope.launchSafe("cells", "Browser tours' maps after a new map generation") {
        cells().generation.drop(1).collectLatest { delay(2_000); q.recheck() }
    }
    // the network signal MapCells already has (AppCells: AndroidNetworkStatus.listen → MapCells.networkChanged): Wi-Fi came
    scope.launchSafe("cells", "Browser tours' maps after a network change") { cells().networkChanges.collect { q.networkChanged() } }
    return q
}
