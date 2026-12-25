package com.onpath.app.search

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.cash.paparazzi.DeviceConfig
import app.cash.paparazzi.Paparazzi
import com.android.resources.Density
import com.onpath.app.poi.Poi
import com.onpath.app.ui.MapPlaceholder
import com.onpath.app.ui.OnPathTheme
import com.onpath.app.ui.search.OnlineState
import com.onpath.app.ui.search.PlaceCard
import com.onpath.app.ui.search.PlaceCardUi
import com.onpath.app.ui.search.SearchActions
import com.onpath.app.ui.search.SearchScreen
import com.onpath.app.ui.search.SearchUi
import org.junit.Rule
import org.junit.Test


class FreeRowScreenshotTest {
    @get:Rule
    val paparazzi = Paparazzi(deviceConfig = DeviceConfig.PIXEL_5.copy(screenWidth = 1024, screenHeight = 1300, xdpi = 428, ydpi = 428, density = Density.create(420)), showSystemUi = false)

    private fun street(id: String, n: String, d: Double) = SearchHit(Place(id, n, "street", 46.67, 11.16, address = "39012 Meran", source = Place.Source.MAP), 0.0, 1, d, false, part = true)
    private val streets = listOf(street("a:1", "Cabralstraße", 1200.0), street("a:2", "Cabralweg", 2300.0))
    private val airport = SearchHit(Place("o:W1", "Aeroporto Internacional Amílcar Cabral", "other", 16.74, -22.95, sub = "aerodrome", address = "Rua 5 de Março, 4110 Espargos", source = Place.Source.ONLINE), 0.0, 2, 4400000.0, false)

    private fun shot(name: String, state: OnlineState, row: @androidx.compose.runtime.Composable () -> Unit) {
        val b = java.util.Locale.getDefault(); java.util.Locale.setDefault(java.util.Locale.GERMANY)
        com.onpath.app.ui.search.freeRow = row
        try { paparazzi.snapshot(name) { OnPathTheme {
            val u = SearchUi(query = "Amílcar Cabral Aeroporto", hits = streets, onlineState = state)
            SearchScreen(if (state == OnlineState.LOADING) u else u.copy(onlineState = OnlineState.DONE).answered(), SearchActions(), autoFocus = false) } }
        } finally { java.util.Locale.setDefault(b); com.onpath.app.ui.search.freeRow = null }
    }

    @Test fun free() {
        shot("1_waiting", OnlineState.LOADING) { Box(Modifier.fillMaxWidth().padding(vertical = 38.dp)) }
        shot("2_found", OnlineState.DONE) { Box(Modifier.padding(horizontal = 12.dp, vertical = 4.dp)) { com.onpath.app.ui.search.ResultRow(airport) { } } }
        shot("3_down", OnlineState.DONE) { Box(Modifier.padding(vertical = 12.dp)) { com.onpath.app.ui.search.SearchAgainRow { } } }
    }
}
