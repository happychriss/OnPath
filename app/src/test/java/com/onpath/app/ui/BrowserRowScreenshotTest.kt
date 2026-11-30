package com.onpath.app.ui

import androidx.compose.runtime.CompositionLocalProvider
import app.cash.paparazzi.DeviceConfig
import app.cash.paparazzi.Paparazzi
import com.onpath.app.data.Tour
import com.onpath.app.domain.RoutesTab
import com.onpath.app.plansync.SyncProblem
import com.onpath.app.plansync.SyncState
import com.onpath.app.routing.GeoPoint
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import java.util.Locale

/** Meine Touren with the browser row (Chriss 2026-11-30, V1): offered, connected, a problem, empty, Gemacht without it. */
abstract class BrowserRowShots(private val locale: Locale, fontScale: Float) {
    @get:Rule val paparazzi = Paparazzi(deviceConfig = DeviceConfig.PIXEL_8.copy(fontScale = fontScale), showSystemUi = false)
    private val before = Locale.getDefault()
    private val zone = java.util.TimeZone.getDefault()
    @Before fun lang() { Locale.setDefault(locale); java.util.TimeZone.setDefault(java.util.TimeZone.getTimeZone("UTC")) }
    @After fun back() { Locale.setDefault(before); java.util.TimeZone.setDefault(zone) }

    private val now = 1_761_150_000_000L
    private val on = SyncState(paired = true, peer = "Chrome on Linux", lastOkMs = now - 3 * 60_000, sinceMs = now - 86_400_000, checkedMs = now - 3 * 60_000)
    private val tours: List<Tour> = (0..2).flatMap { k -> routesFixtureTours.map { it.copy(id = it.id + 100 * k, uuid = "u-$k-${it.id}", favourite = k == 1) } }

    private fun shot(s: SyncState, list: List<Tour> = tours, tab: RoutesTab = RoutesTab.PLANNED, fav: Boolean = false) = paparazzi.snapshot {
        list.forEach { t -> RouteLineCache.put(t, listOf((0..80).map { i -> val a = i / 80.0 * 1.7 * Math.PI; val r = 1 + 0.25 * Math.sin(3 * a + t.id)
            GeoPoint(46.67 + 0.012 * r * Math.sin(a), 11.16 + 0.016 * r * Math.cos(a)) })) }
        OnPathTheme {
            CompositionLocalProvider(LocalBrowserEntry provides BrowserEntry(s, now) {}, LocalRestoreRow provides RestoreRow.of(true, {}, {})) {
                RoutesScreen(list, {}, {}, {}, {}, {}, liveNowMs = now, initialTab = tab, recentId = list.firstOrNull()?.id ?: -1L, initialFavouritesOnly = fav,
                    initialActivity = if (fav) com.onpath.app.routing.Activity.HIKE else null)
            }
        }
    }
    @Test fun offer() = shot(SyncState())
    @Test fun connected() = shot(on)
    @Test fun problem() = shot(on.copy(problem = SyncProblem.Refused(507, "full")))
    @Test fun emptyOffer() = shot(SyncState(), emptyList())
    @Test fun done() = shot(on, tab = RoutesTab.DONE)
    @Test fun filtered() = shot(on, fav = true)
}

class BrowserRowGermanTest : BrowserRowShots(Locale.GERMANY, 1f)
class BrowserRowGermanLargeFontTest : BrowserRowShots(Locale.GERMANY, 1.3f)
class BrowserRowEnglishTest : BrowserRowShots(Locale.UK, 1f)
