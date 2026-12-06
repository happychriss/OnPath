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
 * The search's four moments (owner 2026-12-06: „nix mit online suche, einfach nur den kreisel, für beide suchen“):
 * searching – a spinner in place of the 🔍, no text line; hits – the 🔍 back; nothing – „Kein Treffer …“ only once
 * offline AND online have ended; online unreachable – the offline answer, the same end text. [SearchUi.searching].
 */
abstract class SearchSpinnerScreenshots(private val locale: Locale) {
    @get:Rule
    val paparazzi = Paparazzi(
        deviceConfig = DeviceConfig.PIXEL_5.copy(
            screenWidth = 1024, screenHeight = 2400, xdpi = 428, ydpi = 428, density = Density.create(420),
        ),
        showSystemUi = false,
    )

    private val before = Locale.getDefault()
    @Before fun language() = Locale.setDefault(locale)
    @After fun back() = Locale.setDefault(before)

    private fun SearchUi.offlineDone() = answered()

    private val hits = listOf(
        SearchHit(Place("m1", "Algund", "place", 46.68, 11.12, sub = "village", source = Place.Source.MAP), 128.0, 3, 3100.0, false),
        SearchHit(Place("n2", "Spar Algund", "supermarket", 46.68, 11.13), 98.0, 3, 3300.0, false),
    )

    private fun shot(u: SearchUi) = paparazzi.snapshot { OnPathTheme { SearchScreen(u, SearchActions(), autoFocus = false) } }

    /** Offline and online still on their way: the spinner in the field, nothing under the categories. */
    @Test fun searching() = shot(SearchUi(query = "Spar Algund", onlineState = OnlineState.LOADING))

    /** Offline answered, online still on its way: the offline rows, the spinner stays, no „Online-Suche läuft…“. */
    @Test fun searchingWithHits() = shot(SearchUi(query = "Spar Algund", hits = hits, onlineState = OnlineState.LOADING).offlineDone())

    @Test fun hits() = shot(SearchUi(query = "Spar Algund", hits = hits, onlineState = OnlineState.DONE).offlineDone())

    /** Both ended, nothing: only now the end text. */
    @Test fun nothing() = shot(SearchUi(query = "Spar Algunt", onlineState = OnlineState.DONE).offlineDone())

    /** Online unreachable (offline / timeout after 6 s): the offline answer – here none – with the same end text. */
    @Test fun onlineUnreachable() = shot(SearchUi(query = "Spar Algunt", onlineState = OnlineState.FAILED).offlineDone())
}

class SearchSpinnerGermanScreenshotTest : SearchSpinnerScreenshots(Locale.GERMANY)

class SearchSpinnerEnglishScreenshotTest : SearchSpinnerScreenshots(Locale.UK)
