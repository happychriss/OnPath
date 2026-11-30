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

    protected val sentence = "Für diese Gegend gibt es noch keine OnPath-Karte. Sie wird jetzt gebaut."

    @Composable
    protected fun BuildWindow(button: String, time: String? = null, here: Boolean = false) =
        WaitWindowView(WaitWindowUi(WaitSign.MAP, if (here) "Karte für deine Gegend" else "Karte für diesen Ort", 0, emptyList(), time,
            bar = false, note = sentence), listOf(WaitButton(button) {}))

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

    @Test fun windowToday() = paparazzi.snapshot { Plan(dialog = {
        MapLoadPanel(MapLoadUi(MapLoadUi.Kind.PREPARING, 8, 840, regions = 1, here = false, building = true, routing = true), MapLoadCallbacks()) }) }
    @Test fun windowNew() = paparazzi.snapshot { Plan(dialog = { BuildWindow("Im Hintergrund laden") }) }
    @Test fun windowNewTime() = paparazzi.snapshot { Plan(dialog = { BuildWindow("Im Hintergrund laden", "noch etwa 14 Minuten") }) }
    @Test fun buttonWords() = paparazzi.snapshot {
        OnPathTheme { Column(Modifier.fillMaxSize().background(Color(0xFF9AA08F)).padding(24.dp)) {
            for (b in listOf("Im Hintergrund laden", "Weiter planen", "OK")) { BuildWindow(b); Spacer(Modifier.height(20.dp)) }
            BuildWindow("Weiter planen", "noch etwa 14 Minuten")
        } }
    }
    @Test fun labelGrey() = paparazzi.snapshot { Plan(label = { MapLoadingLabel("Karte lädt …", MapLoadingLook.GREY, still = .3f) }) }
    @Test fun labelBlue() = paparazzi.snapshot { Plan(label = { MapLoadingLabel("Karte lädt …", MapLoadingLook.BLUE, still = .3f) }) }
    @Test fun labelGreen() = paparazzi.snapshot { Plan(label = { MapLoadingLabel("Karte lädt …", MapLoadingLook.GREEN, still = .3f) }) }
    @Test fun labelRouteToday() = paparazzi.snapshot { Plan(route, offline = OfflineReady.State.LOADING) }
    @Test fun labelRoute() = paparazzi.snapshot { Plan(route, label = { MapLoadingLabel("Offline: lädt …", MapLoadingLook.ORANGE, still = .3f) }) }
    @Test fun doneNoRoute() = paparazzi.snapshot { Plan(label = { MapLoadingLabel("Karte geladen", MapLoadingLook.GREEN, done = true) }) }
    @Test fun doneRoute() = paparazzi.snapshot { Plan(route, offline = OfflineReady.State.READY) }
    @Test fun afterCancelToday() = paparazzi.snapshot { Plan() }
    @Test fun overviewElsewhere() = paparazzi.snapshot { Plan(label = { MapLoadingLabel("Karte lädt …", MapLoadingLook.BLUE, still = .3f) }, overview = true) }
    @Test fun firstPill() = paparazzi.snapshot { Plan(centre = { WaitPill("Karte für deine Gegend", still = .3f) }) }
    @Test fun firstToday() = paparazzi.snapshot { Plan(dialog = {
        MapLoadPanel(MapLoadUi(MapLoadUi.Kind.PREPARING, 8, 840, regions = 1, here = true, building = true, routing = true), MapLoadCallbacks()) }) }
    @Test fun firstNew() = paparazzi.snapshot { Plan(dialog = { BuildWindow("Weiter planen", here = true) }) }
    // ---- round 2, Chriss 2026-11-30 22:12
    private val words2 = "Für diese Gegend gibt es noch keine OnPath-Karte. Das Erstellen dauert ein paar Minuten."
    @Composable private fun Build2(time: String?, here: Boolean = false) = WaitWindowView(WaitWindowUi(WaitSign.MAP,
        if (here) "Karte für deine Gegend" else "Karte für diesen Ort", 0, emptyList(), time, bar = false, note = words2), listOf(WaitButton("Im Hintergrund laden") {}))
    private val building get() = MapLoadUi(MapLoadUi.Kind.PREPARING, 8, 840, regions = 1, here = false, building = true, routing = true)
    private val loading get() = MapLoadUi(MapLoadUi.Kind.LOADING, 44, 130, regions = 9, bytes = 340L * 1_048_576, gotBytes = 120L * 1_048_576, regionsDone = 3, here = false, route = true)
    @Test fun r2Build() = paparazzi.snapshot { Plan(dialog = { Build2(null) }) }
    @Test fun r2BuildTime() = paparazzi.snapshot { Plan(dialog = { Build2("noch etwa 14 Minuten") }) }
    @Test fun r2Load() = paparazzi.snapshot { Plan(route, dialog = { WaitWindowView(loading.window, listOf(WaitButton("Im Hintergrund laden") {})) }) }
    @Test fun r2LoadToday() = paparazzi.snapshot { Plan(route, dialog = { MapLoadPanel(loading, MapLoadCallbacks()) }) }
    @Test fun r2Orange() = paparazzi.snapshot { Plan(label = { MapLoadingLabel("Karte lädt …", MapLoadingLook.ORANGE, still = .3f) }) }
    @Test fun r2OrangeRoute() = paparazzi.snapshot { Plan(route, label = { MapLoadingLabel("Offline: lädt …", MapLoadingLook.ORANGE, still = .3f) }) }
    @Test fun r2ProgressBuild() = paparazzi.snapshot { Plan(dialog = { WaitWindowView(building.window, listOf(WaitButton("OK") {})) }) }
    @Test fun r2ProgressLoad() = paparazzi.snapshot { Plan(route, dialog = { WaitWindowView(loading.window, listOf(WaitButton("OK") {})) }) }
    @Test fun r2Done() = paparazzi.snapshot { Plan(label = { MapLoadingLabel("Karte geladen", MapLoadingLook.GREY, done = true) }) }
    @Test fun r2DoneRoute() = paparazzi.snapshot { Plan(route, offline = OfflineReady.State.READY) }
    @Test fun labelsTogether() = paparazzi.snapshot {
        OnPathTheme { Column(Modifier.fillMaxSize().background(Color(0xFFE8EEDC)).padding(12.dp), horizontalAlignment = Alignment.End) {
            val cam = androidx.compose.runtime.remember { MapCameraState().apply { scale = "500 m" to 64.dp } }
            @Composable fun row(what: String, offline: OfflineReady.State? = null, l: (@Composable () -> Unit)? = null) {
                Text(what, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.fillMaxWidth())
                MapCreditTop(cam, demo = false, onCredits = {}, offline = offline, label = l, modifier = Modifier.padding(bottom = 18.dp))
            }
            row("Ohne Route, grau") { MapLoadingLabel("Karte lädt …", MapLoadingLook.GREY, still = .3f) }
            row("Ohne Route, blau") { MapLoadingLabel("Karte lädt …", MapLoadingLook.BLUE, still = .3f) }
            row("Ohne Route, grün") { MapLoadingLabel("Karte lädt …", MapLoadingLook.GREEN, still = .3f) }
            row("Ohne Route, Karte ist da") { MapLoadingLabel("Karte geladen", MapLoadingLook.GREEN, done = true) }
            row("Mit Route heute", OfflineReady.State.LOADING)
            row("Mit Route neu, orange") { MapLoadingLabel("Offline: lädt …", MapLoadingLook.ORANGE, still = .3f) }
            row("Mit Route, Karte ist da", OfflineReady.State.READY)
        } }
    }
}
class MapBuildPicturesTest : MapBuildPictures()
class MapBuildPicturesLargeFontTest : MapBuildPictures(2f)
