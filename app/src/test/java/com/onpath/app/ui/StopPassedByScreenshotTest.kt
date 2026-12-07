package com.onpath.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.cash.paparazzi.DeviceConfig
import app.cash.paparazzi.Paparazzi
import com.onpath.app.domain.tour.NextStop
import com.onpath.app.routing.Activity
import com.onpath.app.routing.GeoPoint
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import java.util.Locale
import kotlin.math.sin

/**
 * Navigate: a stop the line never reaches, gone by – the red line in the card (Chriss 2026-12-07: a point is never left
 * unreached without a word), named and by its number, closed and opened, beside the route note.
 */
abstract class StopPassedByShots(private val locale: Locale) {
    @get:Rule val paparazzi = Paparazzi(deviceConfig = DeviceConfig.PIXEL_8, showSystemUi = false)
    private val before = Locale.getDefault()
    @Before fun lang() = Locale.setDefault(locale)
    @After fun back() = Locale.setDefault(before)

    private val pts = (0..120).map { i -> GeoPoint(46.67 + i * 0.0004, 11.16 + i * 0.0003, 350.0 + 600 * sin(i / 38.0)) }
    private fun ui() = NavUi(toGo = ToGo(7_420.0, 512.0, 2 * 3600 + 50 * 60.0, 12.0, descentM = 310.0, profile = pts),
        recordedM = 5_320.0, elapsedS = 5025, arriveAt = "16:40", activity = Activity.HIKE)

    @Test fun stopPassedBy() = paparazzi.snapshot {
        val named = NextStop.PassedBy(1, 2, "Taser Alm").text
        val numbered = NextStop.PassedBy(2, 3, null).text
        OnPathTheme {
            Box(Modifier.fillMaxSize()) {
                MapPlaceholder(Modifier.fillMaxSize())
                Column(Modifier.padding(top = 40.dp, start = 12.dp, end = 12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    NavStatusCard(ui().copy(stopNote = named), onResume = {})
                    NavStatusCard(ui().copy(stopNote = numbered, routeNote = com.onpath.app.time.LineNote((16 * 3600 + 25 * 60) * 1000L, (16 * 3600 + 40 * 60) * 1000L).text()), onResume = {})
                    NavStatusCard(ui().copy(stopNote = named), onResume = {}, profileOpen = true)
                }
            }
        }
    }
}

class StopPassedByScreenshotDeTest : StopPassedByShots(Locale.GERMAN)
class StopPassedByScreenshotEnTest : StopPassedByShots(Locale.ENGLISH)
