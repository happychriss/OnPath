package com.onpath.app.ui

import androidx.compose.runtime.CompositionLocalProvider
import app.cash.paparazzi.DeviceConfig
import app.cash.paparazzi.Paparazzi
import com.onpath.app.data.Tour
import com.onpath.app.plansync.SyncState
import com.onpath.app.routing.GeoPoint
import com.onpath.strings.*
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import java.util.Locale

/** Meine Touren with the browser row, connected. */
abstract class BrowserRowShots(private val locale: Locale, fontScale: Float) {
    @get:Rule val paparazzi = Paparazzi(deviceConfig = DeviceConfig.PIXEL_8.copy(fontScale = fontScale), showSystemUi = false)
    private val before = Locale.getDefault()
    private val zone = java.util.TimeZone.getDefault()
    @Before fun lang() { Locale.setDefault(locale); java.util.TimeZone.setDefault(java.util.TimeZone.getTimeZone("UTC")) }
    @After fun back() { Locale.setDefault(before); java.util.TimeZone.setDefault(zone) }

    private val now = 1_761_150_000_000L
    private val on = SyncState(paired = true, peer = "Chrome on Linux", lastOkMs = now - 3 * 60_000, sinceMs = now - 86_400_000, checkedMs = now - 3 * 60_000)
    private val tours: List<Tour> = (0..2).flatMap { k -> routesFixtureTours.map { it.copy(id = it.id + 100 * k, uuid = "u-$k-${it.id}", favourite = k == 1) } }

    @Test fun connected() = paparazzi.snapshot {
        tours.forEach { t -> RouteLineCache.put(t, listOf((0..80).map { i -> val a = i / 80.0 * 1.7 * Math.PI; val r = 1 + 0.25 * Math.sin(3 * a + t.id)
            GeoPoint(46.67 + 0.012 * r * Math.sin(a), 11.16 + 0.016 * r * Math.cos(a)) })) }
        OnPathTheme {
            CompositionLocalProvider(LocalBrowserEntry provides BrowserEntry(on, now) {}, LocalRestoreRow provides RestoreRow.of(true, {}, {})) {
                RoutesScreen(tours, {}, {}, {}, {}, {}, liveNowMs = now, recentId = tours.first().id)
            }
        }
    }
}

class BrowserRowGermanTest : BrowserRowShots(Locale.GERMANY, 1f)
class BrowserRowGermanLargeFontTest : BrowserRowShots(Locale.GERMANY, 1.3f)
