package com.onpath.app.search

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Chriss 2026-12-10: „Torres del Paine“ (Chile) is not found. National parks and protected areas are boundaries in
 * OpenStreetMap (boundary=national_park / protected_area), and the online search dropped every boundary – meant for
 * administrative ones only, whose centroid lies anywhere ("Bozen"). The Photon answer below is built in Photon's GeoJSON
 * format (as the recorded answers in resources/photon/) – not recorded, the cloud cannot reach Photon; ids are made up.
 */
class NationalParkSearchTest {
    private val photon = File("src/test/resources/photon/torres-del-paine-hilden.json").readText()

    @Test fun photonKeepsParksAndDropsAdministrativeBoundaries() {
        val p = PhotonParser.parse(photon)
        val names = p.map { it.name }
        assertTrue(names.toString(), "Parque Nacional Torres del Paine" in names)
        assertTrue(names.toString(), "Reserva de Biosfera Torres del Paine" in names)
        assertFalse(names.toString(), "Torres del Paine" in names) // the municipality (boundary=administrative)
        assertEquals("park", p.first { it.name == "Parque Nacional Torres del Paine" }.kind)
        assertEquals("park", p.first { it.name == "Reserva de Biosfera Torres del Paine" }.kind)
    }

    @Test fun nominatimKeepsParksAndTownsAndDropsCounties() {
        val json = """[{"osm_type":"relation","osm_id":9000001,"lat":"-50.95","lon":"-73.0","category":"boundary",
            "type":"national_park","addresstype":"national_park","name":"Parque Nacional Torres del Paine",
            "address":{"state":"Región de Magallanes y de la Antártica Chilena","country":"Chile","country_code":"cl"}},
            {"osm_type":"relation","osm_id":9000002,"lat":"-51.1","lon":"-72.7","category":"boundary","type":"administrative",
            "addresstype":"municipality","name":"Torres del Paine"},
            {"osm_type":"relation","osm_id":9000003,"lat":"-51.5","lon":"-72.5","category":"boundary","type":"administrative",
            "addresstype":"county","name":"Última Esperanza"}]"""
        val p = NominatimParser.parse(json)
        // a municipality is a settlement since 2026-12-23 (captain: many towns in AT, CH, IT come so)
        assertEquals(listOf("Parque Nacional Torres del Paine", "Torres del Paine"), p.map { it.name })
        assertEquals("park", p[0].kind)
    }

    @Test fun otherBoundariesStayOut() {
        for (v in listOf("administrative", "postal_code", "political", "census", "")) {
            val json = """{"features":[{"geometry":{"coordinates":[7.0,51.0]},"properties":{"name":"X","osm_key":"boundary",
                "osm_value":"$v","osm_type":"R","osm_id":1}}]}"""
            assertTrue(v, PhotonParser.parse(json).isEmpty())
        }
    }

    @Test fun aParkShowsAsPark() {
        assertEquals("Park", SearchKinds.of("park").label)
    }
}
