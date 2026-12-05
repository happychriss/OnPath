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
import com.onpath.app.domain.WaitStep
import com.onpath.app.domain.WaitStepState
import com.onpath.app.ui.MapLoadCallbacks
import com.onpath.app.ui.MapLoadUi
import com.onpath.app.ui.MapPlaceholder
import com.onpath.app.ui.OnPathTheme
import com.onpath.app.ui.mapLoadButtons
import com.onpath.strings.*
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import java.util.Locale

/**
 * Review pictures (harness only, 2026-12-05) of the build wait window AS THE APP SHOWS IT: every map picture goes through
 * [OneWait] (what PlanWait draws), not MapLoadUi.window alone. The building state is faked (MapLoadUi fields) – no server.
 * „before“ = the old window rebuilt by main d6ae5108d's formula (MULTIDAY_TEXT + buildNote, title, rows, line, count).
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
    private val single = MapLoadUi(MapLoadUi.Kind.PREPARING, 8, 720, regions = 1, bytes = 9 * mb, here = false, building = true, buildEtaS = 720, asked = true)
    private val trip = MapLoadUi(MapLoadUi.Kind.LOADING, 34, 600, regions = 4, bytes = 80 * mb, routing = true, regionsDone = 2, gotBytes = 30 * mb,
        here = false, route = true, asked = true, building = true, buildingAreas = 1, buildEtaS = 540, done = setOf(com.onpath.app.domain.LoadStep.PREPARE))

    /** A searched place, the server builds it, with its estimate (12 min). */
    @Test fun mapEta() = map(single)
    /** The same without an estimate: maps_build_new_few. */
    @Test fun mapNoEta() = map(single.copy(buildEtaS = null, secondsLeft = null))
    /** 3 of 4 areas loading, 1 built (9 min). */
    @Test fun mapOneOfFourBuilt() = map(trip.copy(route = false))
    /** A route that needs maps, no day: the flow with the build title. */
    @Test fun routeNoDay() = flow(trip, null)
    /** A day of a trip while the server builds: the build window as everywhere (Chriss 2026-12-05 16:51). */
    @Test fun dayOne() = flow(trip.copy(multiDay = true), 1)
    /** Item a) after: a trip's areas (multiDay) without a followed day – the multi-day sentence is gone. */
    @Test fun multiDayNoDayAfter() = flow(trip.copy(multiDay = true), null)
    /** Item a) before: the same state by main's formula (title, two rows, line, count, MULTIDAY_TEXT + buildNote). */
    @Test fun multiDayNoDayBefore() {
        val m = trip.copy(multiDay = true)
        val after = run(m, null)
        val old = after.copy(title = Txt.s(Res.string.wait_title_map_route),
            steps = listOf(WaitStep(Txt.s(Res.string.wait_step_load_map), WaitStepState.NOW), WaitStep(Txt.s(Res.string.wait_step_route), WaitStepState.LATER)),
            line = m.line, note = MapLoadUi.MULTIDAY_TEXT + " " + m.buildNote, count = m.count)
        snap(old, null)
    }
    /** Item b) hint (1 area failed) + mobile line with the new text. */
    @Test fun mapHintMobile() = map(trip.copy(route = false, regions = 5, failed = 1, mobile = true))
    @Test fun routeHintMobile() = flow(trip.copy(regions = 5, failed = 1, mobile = true), null)

    private fun run(m: MapLoadUi, day: Int?): WaitWindowUi {
        val w = OneWait()
        w.next(OneWait.In(map = m, day = day), 0)
        return requireNotNull(w.next(OneWait.In(map = m, day = day), 1_000).window) { "the box shows" }
    }

    private fun map(m: MapLoadUi) = snap(run(m, null), m)
    private fun flow(m: MapLoadUi, day: Int?) = snap(run(m, day), null)

    private fun snap(window: WaitWindowUi, map: MapLoadUi?) = paparazzi.snapshot {
        OnPathTheme {
            Box(Modifier.fillMaxSize()) {
                MapPlaceholder(Modifier.fillMaxSize())
                Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.32f)))
                Box(Modifier.fillMaxSize().padding(horizontal = 24.dp), contentAlignment = Alignment.Center) {
                    WaitWindowView(window, if (map != null) mapLoadButtons(map, MapLoadCallbacks())
                        else listOf(WaitButton(str(Res.string.maps_to_background)) {}))
                }
            }
        }
    }
}

/** The wait window tests' device (≈ 390 dp). */
class BuildWaitGermanTest : BuildWaitShots(1024, 420, 1f)
/** Samsung S10: 360 dp (1080 px at 480 dpi). */
class BuildWaitS10GermanTest : BuildWaitShots(1080, 480, 1f)
class BuildWaitS10LargeFontGermanTest : BuildWaitShots(1080, 480, 1.3f)
class BuildWaitS10LargestFontGermanTest : BuildWaitShots(1080, 480, 2f)
