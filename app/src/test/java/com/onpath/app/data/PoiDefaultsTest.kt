package com.onpath.app.data

import com.onpath.app.poi.PoiGroup
import com.onpath.app.poi.PoiKinds
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Owner: all sights and viewpoints on by default – also for users who never touched the POI filter. */
class PoiDefaultsTest {
    private val dir = File(System.getProperty("java.io.tmpdir"))

    @Test fun sightsAreShownByDefault() {
        PoiKinds.inGroup(PoiGroup.SIGHT).forEach { assertTrue("${it.key} hidden", it.key !in PoiKinds.defaultHidden) }
        assertTrue("parking stays off", "parking" in PoiKinds.defaultHidden)
        assertEquals(PoiKinds.defaultHidden, Prefs(MapPrefs(), dir).settings.hiddenPoiKinds)
    }

    @Test fun untouchedOldDefaultIsUpgraded() {
        val oldDefault = setOf("shop", "parking", "toilets", "picnic", "info", "bike_shop", "charging", "church", "chapel")
        val store = MapPrefs(mutableMapOf("poiHidden" to oldDefault.toMutableSet()))
        assertEquals(PoiKinds.defaultHidden, Prefs(store, dir).settings.hiddenPoiKinds)
        assertEquals(PoiKinds.defaultHidden, Prefs(store, dir).settings.hiddenPoiKinds) // stored, next session too
    }

    @Test fun userChoiceIsKept() {
        val chosen = setOf("shop", "parking", "church", "chapel", "bus") // the user hid bus stops
        val store = MapPrefs(mutableMapOf("poiHidden" to chosen.toMutableSet()))
        assertEquals(chosen, Prefs(store, dir).settings.hiddenPoiKinds)

        // An update brings new kinds (0.18.25: via ferratas, trams, ferries, rescue points): what the user hid as a whole stays hidden
        fun after(vararg stored: Pair<String, Any?>): Set<String> {
            val values = mutableMapOf<String, Any?>("poiDefaultsVer" to 3, *stored)
            val first = Prefs(MapPrefs(values), dir).settings.hiddenPoiKinds
            assertEquals("the next start reads the same", first, Prefs(MapPrefs(values), dir).settings.hiddenPoiKinds)
            return first
        }
        val new = setOf("via_ferrata", "tram", "ferry", "rescue")
        val all = PoiKinds.all.map { it.key }.toSet()
        val transport = setOf("bus", "train", "lift", "parking")
        assertEquals("„Hide all“ stays all", all, after("poiHidden" to all - new))
        assertEquals("a hidden group stays hidden, the others show their new kinds",
            PoiKinds.defaultHidden + transport + setOf("tram", "ferry"), after("poiHidden" to PoiKinds.defaultHidden + transport))
        assertEquals("a group off by default only is no choice: rescue points show", PoiKinds.defaultHidden, after("poiHidden" to PoiKinds.defaultHidden))
        assertEquals("one kind left on: the group is not hidden", all - new - "bus", after("poiHidden" to all - new - "bus") - setOf("via_ferrata", "rescue"))
        assertEquals("chosen with the new kinds on the page: kept", transport + "tram", after("poiHidden" to transport + "tram"))
        // after the update the user's own choice counts, also trams alone in a hidden group
        val p = Prefs(MapPrefs(mutableMapOf("poiHidden" to all - new, "poiDefaultsVer" to 3)), dir)
        p.settings = p.settings.copy(hiddenPoiKinds = transport)
        assertEquals(transport, p.settings.hiddenPoiKinds)
        // the next kinds: the store names those it knew
        assertEquals("a kind this store did not know, its group hidden", transport + setOf("tram", "ferry"),
            after("poiHidden" to transport + "tram", "poiKnown" to all - "ferry"))
    }

    @Test fun upgradeRunsOnce() {
        // After the upgrade the user hides churches again (= the old default set): that choice stays.
        val store = MapPrefs()
        val p = Prefs(store, dir)
        p.settings = p.settings.copy(hiddenPoiKinds = PoiKinds.defaultHidden + setOf("church", "chapel"))
        assertEquals(PoiKinds.defaultHidden + setOf("church", "chapel"), Prefs(store, dir).settings.hiddenPoiKinds)
    }
}
