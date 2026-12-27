package com.onpath.app.search

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Chriss 2026-12-10: „Torres del Paine“ (Chile) is not found. National parks and protected areas are boundaries in
 * OpenStreetMap (boundary=national_park / protected_area), and the online search dropped every boundary – meant for
 * administrative ones only, whose centroid lies anywhere ("Bozen"). A picked park shows the whole park ([Place.extent]).
 */
class NationalParkSearchTest {
    private fun parse(key: String, value: String, extent: String) = SearchAnswerParser.parse("""{"features":[{"geometry":{"type":"Point","coordinates":[7.0,51.0]},
        "properties":{"name":"X","osm_key":"$key","osm_value":"$value","osm_type":"R","osm_id":1,"extent":$extent}}]}""")

    @Test fun parksStayWithTheirAreaOtherBoundariesStayOut() {
        for ((key, value) in listOf("boundary" to "national_park", "boundary" to "protected_area", "leisure" to "nature_reserve")) {
            val p = parse(key, value, "[6.9,51.1,7.1,50.9]").single()
            assertEquals(value, "park", p.kind)
            assertEquals(value, listOf(6.9, 50.9, 7.1, 51.1), p.extent)
        }
        for (v in listOf("administrative", "postal_code", "political", "census", "")) assertTrue(v, parse("boundary", v, "null").isEmpty())
        // only a park carries its area: a street's extent is no place to show
        assertNull(parse("highway", "residential", "[6.9,51.1,7.1,50.9]").single().extent)
    }

    @Test fun aParkShowsAsPark() {
        assertEquals("Park", SearchKinds.of("park").label)
    }
}
