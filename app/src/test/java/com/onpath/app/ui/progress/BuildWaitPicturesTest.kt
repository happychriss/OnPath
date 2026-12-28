package com.onpath.app.ui.progress

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.cash.paparazzi.DeviceConfig
import app.cash.paparazzi.Paparazzi
import com.android.resources.Density
import com.onpath.app.ui.MapLoadCallbacks
import com.onpath.app.ui.LoadAmount
import com.onpath.app.ui.MapLoadUi
import com.onpath.app.ui.MapPlaceholder
import com.onpath.app.ui.OnPathShapes
import com.onpath.app.ui.OnPathTheme
import com.onpath.app.ui.common.FloatCard
import com.onpath.app.ui.mapLoadButtons
import com.onpath.app.ui.planFromTrackButtons
import com.onpath.app.ui.planFromTrackCard
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import java.util.Locale

/**
 * Review pictures (harness only, 2026-12-05) of the build wait window AS THE APP SHOWS IT: every map picture goes through
 * [OneWait] (what PlanWait draws), not MapLoadUi.window alone. The building state is faked (MapLoadUi fields) – no server.
 */
abstract class BuildWaitShots(widthPx: Int, density: Int, fontScale: Float) {
    @get:Rule
    val paparazzi = Paparazzi(
        deviceConfig = DeviceConfig.PIXEL_5.copy(screenWidth = widthPx, screenHeight = widthPx * 2280 / 1080, xdpi = density, ydpi = density,
            density = Density.create(density), fontScale = fontScale),
        showSystemUi = false,
    )
    private val before = Locale.getDefault()
    @Before fun lang() = Locale.setDefault(Locale.GERMANY)
    @After fun back() = Locale.setDefault(before)

    private val mb = 1_048_576L
    private val single = MapLoadUi(MapLoadUi.Kind.PREPARING, 8, 720, regions = 1, amount = LoadAmount(0, unknownAreas = 1), here = false, building = true, buildEtaS = 720, asked = true, mobile = true, stoppable = true)
    private val trip = MapLoadUi(MapLoadUi.Kind.LOADING, 34, 600, regions = 4, amount = LoadAmount(50 * mb, 30 * mb, unknownAreas = 1), routing = true, regionsDone = 2,
        here = false, route = true, asked = true, building = true, newMap = true, stoppable = true, buildingAreas = 1, buildEtaS = 540, done = setOf(com.onpath.app.domain.LoadStep.PREPARE))

    /** A searched place, the server builds it, with its estimate (12 min). */
    @Test fun mapEta() = map(single)
    /** A searched place's map loads (Chriss): the bar, how much, „Abbrechen“ beside „OK“. */
    @Test fun mapPlace() = map(MapLoadUi(MapLoadUi.Kind.LOADING, 60, 20, regions = 1, amount = LoadAmount(23 * mb, 8 * mb), here = false, asked = true, mobile = true, stoppable = true))
    /** A trip's new map (multiDay, no followed day), why it takes longer unfolded (Chriss 2026-12-27): title, text, „Abbrechen“ beside „OK“. */
    @Test fun newMapWhy() = flow(trip.copy(multiDay = true), null, unfolded = true)
    @Test fun newMapWhyEnglish() { Locale.setDefault(Locale.UK); flow(trip.copy(multiDay = true), null, unfolded = true) }
    /** Item b) hint (1 area failed) + mobile line with the new text. */
    @Test fun mapHintMobile() = map(trip.copy(route = false, regions = 5, failed = 1, mobile = true))
    @Test fun routeHintMobile() = flow(trip.copy(regions = 5, failed = 1, mobile = true), null)

    /** A long GPX tour becomes a plan (coordinator 2026-12-28): the same bar, „Abbrechen“ alone. */
    @Test fun planFromTrack() = frame { FloatCard(planFromTrackCard(42), planFromTrackButtons {}, Modifier.padding(OnPathShapes.THUMB_EDGE_DP.dp)) }

    private fun run(m: MapLoadUi, day: Int?): WaitWindowUi {
        val w = OneWait()
        w.next(OneWait.In(map = m, day = day), 0)
        return requireNotNull(w.next(OneWait.In(map = m, day = day), 1_000).window) { "the box shows" }
    }

    private fun map(m: MapLoadUi) = snap(run(m, null), m)
    private fun flow(m: MapLoadUi, day: Int?, unfolded: Boolean = false) = snap(run(m, day), null, m, unfolded)

    private fun snap(window: WaitWindowUi, map: MapLoadUi?, flow: MapLoadUi? = null, unfolded: Boolean = false) = frame {
        WaitWindowView(window, if (map != null) mapLoadButtons(map, MapLoadCallbacks()) else flowButtons(flow, MapLoadCallbacks()), unfolded = unfolded)
    }

    private fun frame(card: @Composable () -> Unit) = paparazzi.snapshot {
        OnPathTheme {
            Box(Modifier.fillMaxSize()) {
                MapPlaceholder(Modifier.fillMaxSize())
                Box(Modifier.fillMaxSize().padding(top = 24.dp), contentAlignment = Alignment.BottomCenter) { card() }
            }
        }
    }
}

/** The wait window tests' device (≈ 390 dp). */
class BuildWaitGermanTest : BuildWaitShots(1024, 420, 1f)
class BuildWaitS10LargestFontGermanTest : BuildWaitShots(1080, 480, 2f)
