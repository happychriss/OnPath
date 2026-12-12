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
import com.android.resources.Density
import com.onpath.app.data.Geo
import com.onpath.app.domain.tour.NavProfile
import com.onpath.app.routing.Activity
import com.onpath.app.routing.GeoPoint
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import java.util.Locale
import kotlin.math.sin

/**
 * Navigate's elevation profile of the whole way (Chriss 2026-12-12, [NavProfile]): the part done pale, the line and dot
 * where the walker is, the plan's stops at their places, the goal's flag. A short hike (8 km, 40 % done) and a long bike
 * ride (80 km, 30 % done: is the next climb still readable?), EN and DE.
 */
abstract class NavProfileShots(private val locale: Locale) {
    @get:Rule
    val paparazzi = Paparazzi(
        deviceConfig = DeviceConfig.PIXEL_5.copy(screenWidth = 1024, screenHeight = 2400, xdpi = 428, ydpi = 428, density = Density.create(420)),
        showSystemUi = false,
    )
    private val before = Locale.getDefault()
    @Before fun lang() = Locale.setDefault(locale)
    @After fun back() = Locale.setDefault(before)

    /** [n] points over about [km] km, the height by [ele] (0..1 along the way). */
    private fun line(n: Int, km: Double, ele: (Double) -> Double): List<GeoPoint> {
        val step = km / n / 111.0
        return (0..n).map { i -> GeoPoint(46.60 + i * step * 0.8, 11.10 + i * step * 0.6, ele(i.toDouble() / n)) }
    }
    private fun card(pts: List<GeoPoint>, share: Double, stops: List<Pair<Double, Int>>, activity: Activity): NavUi {
        val total = Geo.length(pts)
        val done = total * share
        val marks = stops.map { (at, nr) -> NavProfile.Mark(total * at, nr, false) } + NavProfile.Mark(total, stops.size + 2, true)
        return NavUi(toGo = ToGo(total - done, 420.0, 3 * 3600.0, 8.0, descentM = 380.0, profile = pts, doneM = done, profileMarks = marks),
            recordedM = done, elapsedS = 5025, arriveAt = "16:40", movingS = 72 * 60.0, breakS = 11 * 60.0, activity = activity)
    }
    private val hike = line(160, 8.0) { t -> 900.0 + 700 * sin(t * 3.0) + 40 * sin(t * 40) }
    private val bike = line(800, 80.0) { t -> 400.0 + 120 * sin(t * 9) + (if (t in 0.36..0.42) (t - 0.36) * 4_000 else if (t > 0.42) 240.0 else 0.0) + 20 * sin(t * 90) }

    @Test fun shortHikeAndLongRide() = paparazzi.snapshot {
        OnPathTheme {
            Box(Modifier.fillMaxSize()) {
                MapPlaceholder(Modifier.fillMaxSize())
                Column(Modifier.padding(top = 40.dp, start = 12.dp, end = 12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    NavStatusCard(card(hike, 0.4, listOf(0.3 to 2, 0.7 to 3), Activity.HIKE), onResume = {}, profileOpen = true)
                    NavStatusCard(card(bike, 0.3, listOf(0.25 to 2, 0.55 to 3, 0.8 to 4), Activity.BIKE_TOURING), onResume = {}, profileOpen = true)
                }
            }
        }
    }
}

class NavProfileEnglishTest : NavProfileShots(Locale.US)
class NavProfileGermanTest : NavProfileShots(Locale.GERMANY)
