package com.onpath.app.ui.progress

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import app.cash.paparazzi.DeviceConfig
import app.cash.paparazzi.Paparazzi
import com.android.resources.Density
import com.onpath.app.cells.CellId
import com.onpath.app.cells.CellState
import com.onpath.app.ui.MapLoadCallbacks
import com.onpath.app.ui.MapLoadUi
import com.onpath.app.ui.MapPlaceholder
import com.onpath.app.ui.MapWait
import com.onpath.app.ui.OnPathTheme
import com.onpath.app.ui.mapLoadButtons
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import java.time.Instant
import java.util.Locale
import java.util.TimeZone

/**
 * Reference pictures (2026-12-05, feat/server-wait-in-the-window, Chriss 17:27–17:32): the wait window when a limit of the
 * map server holds the area (the doorman's `wait`), AS THE APP SHOWS IT – the state from [MapWait] (a Queued area with
 * the doorman's fields), drawn through [OneWait]. hour: the build window with the server's time; day: the paused window,
 * „weiter ab 9:14 Uhr“ (retry_at in Berlin time); off: the paused window. DE, ≈ 390 dp.
 */
class ServerWaitPicturesTest {
    @get:Rule val startSpeeds = StartSpeeds()
    @get:Rule
    val paparazzi = Paparazzi(
        deviceConfig = DeviceConfig.PIXEL_5.copy(screenWidth = 1024, screenHeight = 1024 * 2280 / 1080, xdpi = 420, ydpi = 420,
            density = Density.create(420), fontScale = 1f),
        showSystemUi = false,
    )
    private val locale = Locale.getDefault()
    private val zone = TimeZone.getDefault()
    @Before fun germanInBerlin() { Locale.setDefault(Locale.GERMANY); TimeZone.setDefault(TimeZone.getTimeZone("Europe/Berlin")) }
    @After fun back() { Locale.setDefault(locale); TimeZone.setDefault(zone) }

    private val area = CellId(545, 361)
    /** 2026-12-06 09:14:02 in Berlin – the doorman's example `retry_at`. */
    private val nineFourteen = Instant.parse("2026-12-06T08:14:02Z").toEpochMilli()

    @Test fun hour() = snap(CellState.Queued(1, 600, "hour", nineFourteen))
    @Test fun day() = snap(CellState.Queued(1, null, "day", nineFourteen),
        "Kartenserver hat sein Tageslimit erreicht – weiter ab 9:14 Uhr. Fertige Karten laden weiter.")
    @Test fun off() = snap(CellState.Queued(1, null, "off", null), "Neue Gebiete werden gerade nicht gebaut – fertige Karten laden weiter.")

    private fun snap(s: CellState, line: String? = null) {
        val w = MapWait()
        w.update(listOf(area), mapOf(area to s), emptyMap(), null, null, 0)
        val m = requireNotNull(w.update(listOf(area), mapOf(area to s), emptyMap(), null, null, 6_000)).copy(asked = true, here = false)
        val one = OneWait()
        one.next(OneWait.In(map = m), 0)
        val window = requireNotNull(one.next(OneWait.In(map = m), 1_000).window) { "the box shows" }
        if (line != null) assertEquals(line, window.line)
        paparazzi.snapshot {
            OnPathTheme {
                Box(Modifier.fillMaxSize()) {
                    MapPlaceholder(Modifier.fillMaxSize())
                    Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.32f)))
                    Box(Modifier.fillMaxSize().padding(horizontal = 24.dp), contentAlignment = Alignment.Center) {
                        WaitWindowView(window, mapLoadButtons(m, MapLoadCallbacks()))
                    }
                }
            }
        }
    }
}
