package com.onpath.web

import com.onpath.app.routing.GeoPoint
import com.onpath.app.routing.OfflineCorridor
import com.onpath.app.routing.Rd5Parts
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer

/**
 * Parts with no data (open sea, no ways) are never downloaded (worker.ts: „empty part“), so they must not count as
 * missing routing data: Chriss' Papua New Guinea plan (2026-12-10) – a leg with no way over 450 km of sea, every byte
 * there – said „Karte lädt, sobald du online bist“ (RoutingDataNotice NOT_YET) instead of the router's answer. The
 * notice's check is [Engine.dataMissing]: a part counts only when its tile's layout gives it bytes or the layout itself
 * is not known yet (offline: nothing can be said, as before).
 */
class WebSeaPartsTest {
    private val tile = "E145_S10.rd5"
    private val pts = "-7.5,147.3;-7.6,147.7" // well inside the tile, the bike corridor too
    private val needed = Rd5Parts.forCorridor(listOf(GeoPoint(-7.5, 147.3), GeoPoint(-7.6, 147.7)), OfflineCorridor.BIKE_M)

    /** The tile's 200-byte index: every part empty, except [withData] (100 bytes each). */
    private fun layout(withData: Set<Int>) {
        val b = ByteBuffer.allocate(Rd5Parts.INDEX_BYTES)
        var end = Rd5Parts.INDEX_BYTES.toLong()
        for (i in 0 until Rd5Parts.PARTS) { if (i in withData) end += 100; b.putLong(end) }
        Engine.putLayout(tile, b.array(), ByteArray(64))
    }

    @Test fun seaPartsAreNotMissingData() {
        assertTrue(needed.all { it.tile == tile })
        layout(emptySet())
        assertFalse("parts without data are not missing", Engine.dataMissing(pts, "BIKE_TOURING"))
    }

    @Test fun aPartWithDataNotLoadedIsMissing() {
        layout(setOf(needed.first().index))
        assertTrue(Engine.dataMissing(pts, "BIKE_TOURING"))
    }

    @Test fun aTileTheServerDoesNotHaveIsNotMissing() {
        // the map server has no such file (404 – open sea, BRouter has none): nothing to load, nothing missing
        Engine.noTile("E150_S5.rd5")
        assertFalse(Engine.dataMissing("-2.5,152.3;-2.6,152.7", "BIKE_TOURING"))
    }

    @Test fun aTileWithoutItsLayoutIsMissing() {
        assertTrue(Engine.dataMissing("-7.5,152.3;-7.6,152.7", "BIKE_TOURING")) // E150_S10: layout never fetched
    }
}
