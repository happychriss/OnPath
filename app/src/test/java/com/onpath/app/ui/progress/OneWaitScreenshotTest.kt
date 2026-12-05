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
import com.onpath.app.domain.WaitSteps
import com.onpath.app.ui.MapLoadUi
import com.onpath.app.ui.MapPlaceholder
import com.onpath.app.ui.OnPathTheme
import com.onpath.strings.*
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import java.util.Locale

/**
 * The one box while a day of a trip is prepared (owner's variant A 2026-12-04, [OneWait]): its three states as the owner builds
 * them – maps loading, the route being computed, done (the last picture, all ticked, 100 %). EN, DE, DE at the largest font.
 */
abstract class OneWaitShots(private val locale: Locale, fontScale: Float) {
    @get:Rule
    val paparazzi = Paparazzi(
        deviceConfig = DeviceConfig.PIXEL_5.copy(screenWidth = 1024, screenHeight = 2400, xdpi = 428, ydpi = 428,
            density = Density.create(420), fontScale = fontScale),
        showSystemUi = false,
    )
    private val before = Locale.getDefault()
    @Before fun lang() = Locale.setDefault(locale)
    @After fun back() = Locale.setDefault(before)

    private val mb = 1_048_576L
    private val maps get() = MapLoadUi(MapLoadUi.Kind.LOADING, 34, 95, regions = 6, bytes = 120 * mb, routing = true, regionsDone = 2,
        gotBytes = 41 * mb, here = false, route = true, multiDay = true, asked = true, done = setOf(com.onpath.app.domain.LoadStep.PREPARE))
    private val route get() = RouteWaitUi(30, WaitSteps.of(listOf("Sendling → Fürstenfeldbruck" to null, Txt.s(Res.string.wait_step_check) to null), 0),
        null, elapsedS = 12, estimateS = 40.0, pieces = 1, pieceFill = 0.4f)

    /** Maps and routing data load: „Tag 1 wird vorbereitet“, the first row running, the count, the rest in the background. */
    @Test fun dayLoadingMaps() = shot { w -> w.next(OneWait.In(map = maps, day = 1), 0); w.next(OneWait.In(map = maps, day = 1), 1_000) }

    /** Maps joined, the route being computed: two rows ticked, „Route berechnen“ running, its time since. */
    @Test fun dayRouting() = shot { w ->
        w.next(OneWait.In(map = maps, day = 1), 0); w.next(OneWait.In(map = maps, day = 1), 1_000)
        w.next(OneWait.In(map = maps.copy(kind = MapLoadUi.Kind.FINISHING, percent = 96), day = 1), 2_000)
        w.next(OneWait.In(route = route, day = 1), 3_000)
    }

    /** 1 of 4 areas still built by the server, past its time (captain 2026-12-05): the build notice and „dauert etwas länger…“ as in the map window. */
    @Test fun dayBuildingLate() = shot { w ->
        val m = maps.copy(regions = 4, regionsDone = 3, building = true, buildingAreas = 1, buildEtaS = 540, late = true)
        w.next(OneWait.In(map = m, day = 1), 0); w.next(OneWait.In(map = m, day = 1), 1_000)
    }

    /** Joined and routed: the last picture, all ticked at 100 % – then the box goes by itself. */
    @Test fun dayDone() = shot { w ->
        w.next(OneWait.In(map = maps, day = 1), 0); w.next(OneWait.In(map = maps, day = 1), 1_000)
        w.next(OneWait.In(route = route, day = 1), 2_000)
        w.next(OneWait.In(), 2_500)
    }

    private fun shot(run: (OneWait) -> OneWait.Shown) {
        val s = run(OneWait())
        val window = requireNotNull(s.window) { "the box shows: $s" }
        paparazzi.snapshot {
            OnPathTheme {
                Box(Modifier.fillMaxSize()) {
                    MapPlaceholder(Modifier.fillMaxSize())
                    Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.32f)))
                    Box(Modifier.fillMaxSize().padding(horizontal = 24.dp), contentAlignment = Alignment.Center) {
                        WaitWindowView(window, listOf(WaitButton(str(Res.string.maps_to_background)) {}))
                    }
                }
            }
        }
    }
}

class OneWaitEnglishTest : OneWaitShots(Locale.US, 1f)
class OneWaitGermanTest : OneWaitShots(Locale.GERMANY, 1f)
class OneWaitLargeFontGermanTest : OneWaitShots(Locale.GERMANY, 2f)
