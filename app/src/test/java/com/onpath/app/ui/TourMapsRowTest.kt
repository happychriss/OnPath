package com.onpath.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.cash.paparazzi.DeviceConfig
import app.cash.paparazzi.Paparazzi
import com.onpath.app.cells.BrowserToursLoad.Offline
import com.onpath.app.cells.BrowserToursLoad.TourMaps
import com.onpath.app.data.MultiDay
import com.onpath.app.data.Tour
import com.onpath.app.data.TourKind
import com.onpath.app.plansync.SyncMark
import com.onpath.app.routing.GeoPoint
import com.onpath.app.ui.routes.LocalTourMaps
import com.onpath.app.ui.routes.TourMapsBoxContent
import com.onpath.app.ui.routes.TourMapsEntry
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import java.util.Locale

/**
 * My routes' rows with their maps (Fassung E, owner 2026-12-06 – sketch `tourenzeile-kompakt-e.png`): the corner sign on the tile
 * (✓ there, ⟳ loading, ⚠ missing + the red line „Karten fehlen“), „💻 Neu“ / „💻 Geändert“ at the end of the activity line, a
 * multi-day tour with „8 Tage“ top left; the waiting-for-space line; the box from the red line, also with the storage sentence.
 */
abstract class TourMapsRowShots(private val locale: Locale, fontScale: Float) {
    @get:Rule val paparazzi = Paparazzi(deviceConfig = DeviceConfig.PIXEL_8.copy(fontScale = fontScale), showSystemUi = false)
    private val before = Locale.getDefault()
    private val zone = java.util.TimeZone.getDefault()
    @Before fun lang() { Locale.setDefault(locale); java.util.TimeZone.setDefault(java.util.TimeZone.getTimeZone("UTC")) }
    @After fun back() { Locale.setDefault(before); java.util.TimeZone.setDefault(zone) }

    private val now = 1_761_150_000_000L
    private fun planned(id: Long, name: String, act: String, sac: Int, km: Double, up: Double, h: Double, days: MultiDay? = null) =
        Tour(id, TourKind.PLANNED, name, now - id * 3_600_000, act, sac, km * 1000, up, up, h * 3600, "done", routesFixtureVia, uuid = "u-$id", days = days)

    private val tours = listOf(
        planned(1, "Meraner Höhenweg komplett", "HIKE", 3, 98.0, 6100.0, 38.0, days = MultiDay(8)),
        planned(2, "Vigiljoch Runde", "HIKE", 2, 11.9, 740.0, 4.1),
        planned(3, "Etschradweg nach Schlanders", "BIKE_TOURING", 0, 34.2, 380.0, 2.4),
        planned(4, "Meraner Höhenweg: Dorf Tirol – Hochmuth", "HIKE", 3, 16.4, 1020.0, 6.3),
        planned(5, "Waalweg Partschins", "HIKE", 1, 7.8, 180.0, 2.2),
        planned(6, "Hirzer über die Klammeben", "HIKE", 3, 13.0, 1300.0, 5.5),
    )
    private val maps = mapOf(
        1L to TourMaps(Offline.READY), 2L to TourMaps(Offline.MISSING), 3L to TourMaps(Offline.LOADING),
        4L to TourMaps(Offline.READY), 5L to TourMaps(Offline.READY), 6L to TourMaps(Offline.MISSING, lowStorage = true))
    private val marks = mapOf("u-3" to SyncMark.NEW, "u-4" to SyncMark.CHANGED)

    @Test fun rows() = paparazzi.snapshot {
        tours.forEach { t -> RouteLineCache.put(t, listOf((0..80).map { i -> val a = i / 80.0 * 1.7 * Math.PI; val r = 1 + 0.25 * Math.sin(3 * a + t.id)
            GeoPoint(46.67 + 0.012 * r * Math.sin(a), 11.16 + 0.016 * r * Math.cos(a)) })) }
        OnPathTheme {
            CompositionLocalProvider(LocalTourMaps provides TourMapsEntry(maps) {}) {
                RoutesScreen(tours, {}, {}, {}, {}, {}, liveNowMs = now, marks = marks, recentId = -1L)
            }
        }
    }

    private fun box(lowStorage: Boolean) = paparazzi.snapshot {
        OnPathTheme {
            Box(Modifier.fillMaxSize().background(androidx.compose.ui.graphics.Color(0x99000000)).padding(24.dp), contentAlignment = Alignment.Center) {
                TourMapsBoxContent("Vigiljoch Runde", lowStorage, {}, {})
            }
        }
    }
    @Test fun box() = box(lowStorage = false)
    @Test fun boxLowStorage() = box(lowStorage = true)
}

class TourMapsRowGermanTest : TourMapsRowShots(Locale.GERMANY, 1f)
class TourMapsRowGermanLargeFontTest : TourMapsRowShots(Locale.GERMANY, 2f)
class TourMapsRowEnglishTest : TourMapsRowShots(Locale.UK, 1f)
