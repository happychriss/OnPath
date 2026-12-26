package com.onpath.app.search

import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import app.cash.paparazzi.DeviceConfig
import app.cash.paparazzi.Paparazzi
import com.android.resources.Density
import com.onpath.app.ui.search.*
import com.onpath.app.ui.OnPathTheme
import org.junit.Rule
import org.junit.Test
import java.util.Locale

class PlaceNamesShots {
    @get:Rule val paparazzi = Paparazzi(deviceConfig = DeviceConfig.PIXEL_5.copy(screenWidth = 1024, screenHeight = 1900, xdpi = 428, ydpi = 428, density = Density.create(420)), showSystemUi = false)
    private fun p(n: String, s: String?, k: String, sub: String?, ele: Int? = null) = Place("m:$n", n, k, 49.2, 16.6, ele = ele, sub = sub, source = Place.Source.MAP, second = s)
    private fun shots(l: Locale, places: List<Place>) {
        val b = Locale.getDefault(); Locale.setDefault(l)
        try { for (f in listOf(1f, 2f)) paparazzi.snapshot("${l.language}${f.toInt()}") {
            val d = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides androidx.compose.ui.unit.Density(d.density, f)) { OnPathTheme { Column {
                PlaceCard(PlaceCardUi(places[0], null, 3, "", "OK"), PlaceCardActions())
                SearchScreen(SearchUi(query = "br", hits = places.mapIndexed { i, x -> SearchHit(x, 90.0 - i, 2, 1200.0 + 3000 * i, false) }).answered(), SearchActions(), autoFocus = false)
            } } }
        } } finally { Locale.setDefault(b) }
    }
    @Test fun de() = shots(Locale.GERMANY, listOf(p("Brno", "Brünn", "place", "city"), p("Москва", "Moskau", "place", "city"), p("Sněžka", "Schneekoppe", "peak", null, 1603), p("Meran", null, "place", "town")))
    @Test fun en() = shots(Locale.US, listOf(p("Brno", null, "place", "city"), p("Москва", "Moscow", "place", "city"), p("Sněžka", null, "peak", null, 1603), p("Merano - Meran", null, "place", "town")))
}
