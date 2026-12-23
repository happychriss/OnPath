package com.onpath.app.ui

import com.onpath.strings.*
import org.junit.Assert.assertEquals
import org.junit.Test

/** The licences of the map data ask for a link (ODbL: the copyright page; OpenMapTiles: its site) – the full credits carry both. */
class MapCreditsTest {
    @Test fun osmAndOpenMapTilesAreLinked() = assertEquals(
        listOf(Txt.s(Res.string.settings_credit_osm) to OSM_COPYRIGHT_URL, Txt.s(Res.string.settings_credit_omt) to OPENMAPTILES_URL),
        MAP_CREDITS.filter { it.link != null }.map { it.text to it.link })
}
