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
import com.onpath.app.domain.LoadStep
import com.onpath.app.ui.MapLoadCallbacks
import com.onpath.app.ui.MapLoadUi
import com.onpath.app.ui.MapPlaceholder
import com.onpath.app.ui.OnPathTheme
import com.onpath.app.ui.mapLoadButtons
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import java.util.Locale

/** Proposal pictures only (helper branch, never on main): the megabytes in the wait window. */
class DownloadSizeProposalTest {
    @get:Rule val paparazzi = Paparazzi(deviceConfig = DeviceConfig.PIXEL_5, showSystemUi = false)
    private val before = Locale.getDefault()
    @Before fun lang() = Locale.setDefault(Locale.GERMANY)
    @After fun back() = Locale.setDefault(before)
    private val mb = 1_048_576L

    private val build = MapLoadUi(MapLoadUi.Kind.PREPARING, 82, 60, regions = 1, here = false, building = true, buildEtaS = 60, asked = true, mobile = true)
    private val load = MapLoadUi(MapLoadUi.Kind.LOADING, 88, 20, regions = 1, bytes = 23 * mb, gotBytes = 8 * mb, here = false, asked = true, mobile = true, routing = true)
    private val route = MapLoadUi(MapLoadUi.Kind.LOADING, 40, 300, regions = 4, regionsDone = 2, here = false, asked = true, mobile = true, routing = true,
        route = true, building = true, buildingAreas = 1, buildEtaS = 300, done = setOf(LoadStep.PREPARE))
    private val wifi = MapLoadUi(MapLoadUi.Kind.WIFI, 0, null, regions = 1, here = false, asked = true, at = LoadStep.DOWNLOAD)

    @Test fun a1now() = shot(build, build.window)
    @Test fun a2count() = shot(build, build.window.copy(count = "bis etwa 60 MB"))
    @Test fun a3line() = shot(build, build.window.copy(mobileLine = "Lädt über Mobilfunk · bis etwa 60 MB"))
    @Test fun b2load() = shot(load, load.window)
    @Test fun c1now() = shot(route, route.window)
    @Test fun c2route() = shot(route, route.window.copy(count = "2 von 4 Kartenbereichen · 30 von bis zu 110 MB"))
    @Test fun d1now() = shot(wifi, wifi.window)
    @Test fun d2wifi() = shot(wifi, wifi.window.copy(count = "23 MB"))

    private fun shot(m: MapLoadUi, w: WaitWindowUi) = paparazzi.snapshot {
        OnPathTheme {
            Box(Modifier.fillMaxSize()) {
                MapPlaceholder(Modifier.fillMaxSize())
                Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.32f)))
                Box(Modifier.fillMaxSize().padding(horizontal = 24.dp), contentAlignment = Alignment.Center) {
                    WaitWindowView(w, mapLoadButtons(m, MapLoadCallbacks()))
                }
            }
        }
    }
}
