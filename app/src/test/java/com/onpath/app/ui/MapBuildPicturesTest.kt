package com.onpath.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import app.cash.paparazzi.DeviceConfig
import app.cash.paparazzi.Paparazzi
import com.android.resources.Density
import com.onpath.app.domain.OfflineReady
import com.onpath.app.routing.Activity
import com.onpath.app.routing.GeoPoint
import com.onpath.app.routing.PlannedLeg
import com.onpath.app.routing.PlannedRoute
import com.onpath.app.ui.progress.WaitButton
import com.onpath.app.ui.progress.WaitPill
import com.onpath.app.ui.progress.WaitSign
import com.onpath.app.ui.progress.WaitWindowUi
import com.onpath.app.ui.progress.WaitWindowView
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import java.util.Locale
import kotlin.math.sin

/** PICTURE BRANCH (Chriss 2026-11-30 22:00): „Karte wird erst gebaut“ – window, button words, the label top right. Words are proposals. */
abstract class MapBuildPictures(fontScale: Float = 1f) {
    @get:Rule
    val paparazzi = Paparazzi(
        deviceConfig = DeviceConfig.PIXEL_5.copy(screenWidth = 1024, screenHeight = 2400, xdpi = 428, ydpi = 428, density = Density.create(420),
            fontScale = fontScale), showSystemUi = false)
    private val before = Locale.getDefault()
    @Before fun lang() = Locale.setDefault(Locale.GERMANY)
    @After fun back() = Locale.setDefault(before)

    private val pts = (0..120).map { i -> GeoPoint(55.75 + i * 0.0004, 37.6 + i * 0.0003, 150.0 + 60 * sin(i / 38.0)) }
    private val route = PlannedRoute(listOf(PlannedLeg(pts, false)), 12_480.0, 142.0, 110.0, 3.2 * 3600, null)

    @Composable
    protected fun Plan(r: PlannedRoute? = null, label: (@Composable () -> Unit)? = null, offline: OfflineReady.State? = null,
                       overview: Boolean = false, centre: (@Composable () -> Unit)? = null, dialog: (@Composable () -> Unit)? = null) = OnPathTheme {
        Box(Modifier.fillMaxSize()) {
            MapPlaceholder(Modifier.fillMaxSize())
            Box(Modifier.fillMaxWidth().align(Alignment.BottomCenter)) {
                PlanPanel(PlanUi(if (r == null) 0 else 2, r, false, null, canUndo = false, canRedo = false, activity = Activity.HIKE, size = PlanSize.COMPACT), PlanCallbacks())
            }
            Box(Modifier.fillMaxSize().padding(top = 32.dp)) {
                val cam = androidx.compose.runtime.remember { MapCameraState().apply { scale = "500 m" to 64.dp } }
                MapCreditTop(cam, demo = false, onCredits = {}, offline = offline, label = label,
                    modifier = Modifier.align(Alignment.TopEnd).padding(top = CreditPlace.TOP_DP.dp, end = 12.dp))
                if (overview) OverviewPill({}, Modifier.align(Alignment.TopCenter).padding(horizontal = OverviewPillPlace.SIDE_DP.dp)
                    .padding(top = OverviewPillPlace.topDp(MessagePlacement.topDp(MessageScreen.PLAN, planTopDp = creditBlockDp()), null).dp))
                centre?.let { Box(Modifier.align(Alignment.Center)) { it() } }
            }
            dialog?.let { Box(Modifier.fillMaxSize().background(Color(0x99000000)), contentAlignment = Alignment.Center) { Box(Modifier.padding(24.dp)) { it() } } }
        }
    }

    // ---- round 2, Chriss 2026-11-30 22:12
    private val building get() = MapLoadUi(MapLoadUi.Kind.PREPARING, 8, 840, regions = 1, here = false, building = true, routing = true)
    private val loading get() = MapLoadUi(MapLoadUi.Kind.LOADING, 44, 130, regions = 9, bytes = 340L * 1_048_576, gotBytes = 120L * 1_048_576, regionsDone = 3, here = false, route = true)
    private val waitCb = MapLoadCallbacks()
    @Composable private fun L(route: OfflineReady.State?, sign: MapBackground.Sign?) = MapBackground.label(route, sign, false, false)!!.let { MapBackgroundLabel(it, {}, still = .3f) }
    @Composable private fun Progress(ui: MapLoadUi) = WaitWindowView(ui.window, backgroundButtons(ui, {}, {}, {}))
    @Test fun r3Build() = paparazzi.snapshot { Plan(dialog = { MapLoadPanel(building, waitCb) }) }
    @Test fun r3BuildNoTime() = paparazzi.snapshot { Plan(dialog = { MapLoadPanel(building.copy(secondsLeft = null), waitCb) }) }
    @Test fun r3First() = paparazzi.snapshot { Plan(dialog = { MapLoadPanel(building.copy(here = true), waitCb) }) }
    @Test fun r3FirstPill() = paparazzi.snapshot { Plan(centre = { WaitPill("Karte für deine Gegend", still = .3f) }) }
    @Test fun r3Load() = paparazzi.snapshot { Plan(route, dialog = { MapLoadPanel(loading, waitCb) }) }
    @Test fun r3Wifi() = paparazzi.snapshot { Plan(dialog = { MapLoadPanel(loading.copy(kind = MapLoadUi.Kind.WIFI, secondsLeft = null, at = com.onpath.app.domain.LoadStep.DOWNLOAD), waitCb) }) }
    @Test fun r3Orange() = paparazzi.snapshot { Plan(label = { L(null, MapBackground.Sign.LOADING) }) }
    @Test fun r3OrangeRoute() = paparazzi.snapshot { Plan(route, label = { L(OfflineReady.State.LOADING, null) }) }
    @Test fun r3Done() = paparazzi.snapshot { Plan(label = { L(null, MapBackground.Sign.DONE) }) }
    @Test fun r4Green() = paparazzi.snapshot { Plan(label = { MapBackgroundLabel(MapBackground.label(null, MapBackground.Sign.DONE, false, false, true)!!, {}) }) }
    @Test fun r4GreenRoute() = paparazzi.snapshot { Plan(route, label = { MapBackgroundLabel(MapBackground.label(OfflineReady.State.READY, null, false, false, true)!!, {}) }) }
    @Test fun r3DoneRoute() = paparazzi.snapshot { Plan(route, offline = OfflineReady.State.READY) }
    @Test fun r3ProgressBuild() = paparazzi.snapshot { Plan(dialog = { Progress(building) }) }
    @Test fun r3ProgressLoad() = paparazzi.snapshot { Plan(route, dialog = { Progress(loading) }) }
    @Test fun r3RouteWindow() = paparazzi.snapshot { Plan(dialog = { WaitWindowView(com.onpath.app.ui.progress.RouteWaitUi(40, com.onpath.app.domain.WaitSteps.of(listOf("Abschnitt 1" to null, "prüfen" to null), 0), null, elapsedS = 12, afterMap = true, pieces = 1, piecesDone = 0, pieceFill = .4f).window, listOf(WaitButton("Abbrechen") {})) }) }
    @Test fun r3Signs() = paparazzi.snapshot {
        OnPathTheme { Column(Modifier.fillMaxSize().background(Color(0xFFE8EEDC)).padding(12.dp), horizontalAlignment = Alignment.End) {
            val cam = androidx.compose.runtime.remember { MapCameraState().apply { scale = "500 m" to 64.dp } }
            for (l in listOf(Locale.GERMANY, Locale.US)) { Locale.setDefault(l)
                for (s in listOf(MapBackground.Sign.LOADING, MapBackground.Sign.DONE, MapBackground.Sign.WIFI, MapBackground.Sign.OFFLINE, MapBackground.Sign.SERVER, MapBackground.Sign.FAILED)) {
                    val t = MapBackground.label(null, s, false, false)!!
                    MapCreditTop(cam, demo = false, onCredits = {}, label = { MapBackgroundLabel(t, {}, still = .3f) }, modifier = Modifier.padding(bottom = 6.dp))
                }
            }
            Locale.setDefault(Locale.GERMANY)
        } }
    }
}
class MapBuildPicturesTest : MapBuildPictures()
class MapBuildPicturesLargeFontTest : MapBuildPictures(2f)
