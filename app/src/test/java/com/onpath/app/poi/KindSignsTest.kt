package com.onpath.app.poi

import com.onpath.app.search.SearchKinds
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Lists and details show the map's symbols (owner 2026-11-17, Chriss 2026-12-27): one pictogram per kind, from the files the map's sprite is made of. */
class KindSignsTest {
    private val sprite = File("src/main/assets/sprites/onpath@2x.json").readText()

    @Test fun everyKindHasTheMapsPictogram() {
        val chosen = Regex("\"(\\w+)\": \\(\"\\w+\", \"([\\w-]+)\"\\)").findAll(File("../tools/make_sprite.py").readText()).associate { it.groupValues[1] to it.groupValues[2] }
        assertEquals("the map's kinds are the app's", PoiKinds.all.map { it.key }.toSet(), chosen.keys)
        for (k in PoiKinds.all) {
            assertTrue("on the map: poi-${k.key}", "\"poi-${k.key}\"" in sprite)
            val svg = File("../tools/icons/${chosen[k.key]}.svg").readText()
            val drawn = Regex("\\sd=\"([^\"]*)\"").findAll(svg).joinToString(" ") { it.groupValues[1].replace(Regex("&#x(9|A|D);", RegexOption.IGNORE_CASE), " ").trim().replace(Regex("\\s+"), " ") }
            assertEquals("${k.key}: run tools/make_kind_signs.py", drawn, KindSigns.path(k.key))
            assertNotNull(kindVector(k.key))
        }
        assertEquals("a store is a shop", KindSigns.path("shop"), KindSigns.path("store"))
        for (k in listOf("park", "ferry")) assertNotNull("♣ and ⛴ are emojis on some phones: $k", kindVector(k))
    }

    @Test fun aKindTheMapHasNoPictogramForKeepsItsCharacter() {
        for (k in listOf("ski_rental", "peak", "place", "address")) assertNull(k, KindSigns.path(k))
        assertEquals("▲", SearchKinds.of("peak").glyph)
    }
}
