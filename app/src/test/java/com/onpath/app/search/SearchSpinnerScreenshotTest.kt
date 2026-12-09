package com.onpath.app.search

import app.cash.paparazzi.DeviceConfig
import app.cash.paparazzi.Paparazzi
import com.android.resources.Density
import com.onpath.app.ui.OnPathTheme
import com.onpath.app.ui.search.OnlineState
import com.onpath.app.ui.search.SearchActions
import com.onpath.app.ui.search.SearchScreen
import com.onpath.app.ui.search.SearchUi
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import java.util.Locale

/** The offline answer for the text on screen is there (no spinner from the offline side, [SearchUi.searching]). */
internal fun SearchUi.answered() = copy(offlineFor = key)

/**
 * The search's four end states, the same on app and planner (owner 2026-12-06: „einfach nur den kreisel, für beide
 * suchen“ + „wenn nichts gefunden, weder in den karten noch online als meldung“), one picture each, German:
 * 1 searching – only the ring in place of the 🔍, no text; 2 both ended, nothing – „Nichts gefunden – weder in der Karte
 * noch online.“; 3 online down (offline / error / 6 s), map hits – the hits, no text; 4 online down, map nothing –
 * „In der Karte nichts gefunden.“ (owner 2026-12-06 10:33), no line about online. [SearchUi.searching], [SearchUi.nothingFound].
 */
class SearchSpinnerScreenshotTest {
    @get:Rule
    val paparazzi = Paparazzi(
        deviceConfig = DeviceConfig.PIXEL_5.copy(
            screenWidth = 1024, screenHeight = 2400, xdpi = 428, ydpi = 428, density = Density.create(420),
        ),
        showSystemUi = false,
    )

    private val before = Locale.getDefault()
    @Before fun language() = Locale.setDefault(Locale.GERMANY)
    @After fun back() = Locale.setDefault(before)

    private val hits = listOf(
        SearchHit(Place("m1", "Algund", "place", 46.68, 11.12, sub = "village", source = Place.Source.MAP), 128.0, 3, 3100.0, false),
        SearchHit(Place("n2", "Spar Algund", "supermarket", 46.68, 11.13), 98.0, 3, 3300.0, false),
    )

    private fun shot(u: SearchUi) = paparazzi.snapshot { OnPathTheme { SearchScreen(u, SearchActions(), autoFocus = false) } }

    /** 1: offline and online still on their way – the ring in the field, nothing under the categories. */
    @Test fun state1Searching() = shot(SearchUi(query = "Spar Algund", onlineState = OnlineState.LOADING))

    /** 2: both answered, both empty – one line. */
    @Test fun state2NothingAnywhere() = shot(SearchUi(query = "Spar Algunt", onlineState = OnlineState.DONE).answered())

    /** 3: online down, the map's hits stay – under them the line that the online search is not answering (captain 2026-12-09). */
    @Test fun state3MapHitsOnlineDown() = shot(SearchUi(query = "Spar Algund", hits = hits, onlineState = OnlineState.FAILED).answered())

    /** 4: online down, the map found nothing – the map's line and the online line. */
    @Test fun state4MapNothingOnlineDown() = shot(SearchUi(query = "Spar Algunt", onlineState = OnlineState.FAILED).answered())
}
