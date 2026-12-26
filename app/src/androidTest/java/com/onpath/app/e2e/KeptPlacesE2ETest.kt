package com.onpath.app.e2e

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import com.onpath.app.routing.GeoPoint
import com.onpath.app.search.Place
import com.onpath.strings.Res
import com.onpath.strings.Txt
import com.onpath.strings.common_cancel
import com.onpath.strings.place_favourite_add
import com.onpath.strings.place_favourite_on
import com.onpath.strings.place_home_set
import com.onpath.strings.plan_pin_chip_desc
import com.onpath.strings.plan_hint_first_point_question
import com.onpath.strings.search_favourites
import com.onpath.strings.search_home
import com.onpath.strings.search_placeholder
import com.onpath.strings.suggest_ui_from_here
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.maplibre.android.geometry.LatLng

/**
 * „Orte merken“ (owner 2026-11-15, F-PLAN-14): a picked place's menu keeps it as a favourite with one tap (the menu shows
 * the new state), and the empty search then lists the place under „Favourites“ – kept on the phone (its own prefs, read
 * again by a new search). The app has no Zuhause (off 2026-11-19, removed 2026-11-28): the menu offers no „Set as home“,
 * the search shows no „Home“ row, and a home kept by an older version comes back as a favourite – never lost.
 */
@RunWith(AndroidJUnit4::class)
class KeptPlacesE2ETest : E2EBase() {

    @Test fun merkenShowsInTheSearchAnOldHomeIsAFavourite() {
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        val oldHome = Place("home-1", "Mittelstraße 12", "address", MERAN_LAT + 0.01, MERAN_LON, source = Place.Source.MAP)
        // an older version's store: a Zuhause kept
        launch(beforeLaunch = { ctx.getSharedPreferences("onpath-places", 0).edit().clear()
            .putString("home", com.onpath.app.search.SearchStore.encode(oldHome)).commit() })
        val cafe = Place("kept-1", "Café Kept", "cafe", MERAN_LAT, MERAN_LON)
        scenario.onActivity { vm(it).searchFlow.pickSearchResult(cafe) }
        waitUntil("the picked place's menu", 20_000) { read { it.placeMenus.poiMenu } != null }
        // the found place's menu opens while the map moves it into view (ABOVE / BELOW): a tap on the row before it rests
        // lands on the row that was there a moment ago (CI 2026-11-28: „Rundtouren vorschlagen“ instead of „Merken“)
        assertNotNull(findFresh(By.text(Txt.s(Res.string.place_favourite_add)), 5_000))
        pause(1_000, "the menu rests where the map put it")
        clickText(Txt.s(Res.string.place_favourite_add))
        assertNotNull("a tap keeps it: „Gemerkt“", findFresh(By.text(Txt.s(Res.string.place_favourite_on)), 5_000))
        assertTrue("no „Set as home“ in the app", goneFresh(By.text(Txt.s(Res.string.place_home_set)), 2_000))
        shot("kept-menu")

        scenario.onActivity { vm(it).searchFlow.openSearch() }
        assertNotNull("the favourites' head", findFresh(By.text(Txt.s(Res.string.search_favourites)), 10_000))
        assertTrue("no ⌂ Home row in the app", goneFresh(By.text(Txt.s(Res.string.search_home)), 2_000))
        assertEquals("the kept place first, the old home kept as a favourite", listOf("kept-1", "home-1"),
            read { vm -> vm.search.ui.favourites.map { it.place.id } })
        assertEquals("no home in the app", null, read { vm -> vm.search.ui.home })
        shot("kept-search")
    }

    /**
     * Pixel 7, 2026-12-26 (Brno, Olomouc): the menu of a found place was open when its detailed map came; the map centred the place
     * again ([com.onpath.app.ui.MapViewSlice.mapLoaded]), the room made for the menu was lost and the name lay under the clock.
     */
    @Test fun theOpenMenuKeepsItsRoomWhenTheMapCentresThePlaceAgain() {
        launch()
        val kept = Place("room-1", "Café Room", "cafe", MERAN_LAT + 0.002, MERAN_LON)
        scenario.onActivity { vm(it).searchFlow.pickSearchResult(kept) }
        waitUntil("the picked place's menu", 20_000) { read { it.placeMenus.poiMenu } != null }
        pause(1_000, "the menu rests where the map put it")
        var y = 0f
        fun pinY(): Float { onMap { m -> y = m.projection.toScreenLocation(LatLng(kept.lat, kept.lon)).y }; return y }
        val before = pinY()
        assertTrue("the map made room for the menu (else this proves nothing)", read { it.placeMenus.pinMenuMove } > 0)
        // what mapLoaded() sends once the detailed map is there
        scenario.onActivity { vm(it).events.add(com.onpath.app.ui.UiEvent.CenterOn(GeoPoint(kept.lat, kept.lon), 14.0)) }
        pause(2_000, "the flight nearer has ended")
        shot("menu-after-nearer")
        assertEquals("the pin, and with it the menu above it, stays where it was", before, pinY(), 6f)
        assertNotNull("the menu is still open", read { it.placeMenus.poiMenu })
    }

    /**
     * Field bug (Chriss 2026-12-24, „Restaurant Olive“): a found place looked at, nothing chosen, the search tapped again –
     * the pin's name chip lay on the search page and took its taps (seen with the keyboard closed: open, it hides a chip
     * this low). The search covers the map with all its signs; „Cancel“ brings the map back as it was, the found place with
     * its chip included.
     *
     * Nor on a menu of the map (Chriss 2026-12-25, „Hotel Seaview“ on „Rundtour vorschlagen“): a hold just below the place opens
     * its menu over the chip – a tap on the row there is the row's, and the place is still there once the menu closes.
     */
    @Test fun theFoundPlacesChipIsNeverOnTheSearchPageOrAMenu() {
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        launch()
        val olive = Place("olive-1", "Restaurant Olive", "restaurant", MERAN_LAT + 0.002, MERAN_LON)
        val chip = By.desc(Txt.s(Res.string.plan_pin_chip_desc, "Restaurant Olive"))
        scenario.onActivity { vm(it).searchFlow.pickSearchResult(olive) }
        waitUntil("the picked place's menu", 20_000) { read { it.placeMenus.poiMenu } != null }
        pause(1_000, "the menu rests where the map put it")
        shot("chip-1-menu")
        val dp = ctx.resources.displayMetrics.density
        var tip = 0f to 0f
        val origin = IntArray(2)
        fun pinTip() {
            onMap { m -> m.projection.toScreenLocation(LatLng(olive.lat, olive.lon)).let { tip = it.x to it.y } }
            scenario.onActivity { a -> mapView(a)!!.getLocationOnScreen(origin) }
        }
        // nothing chosen: a tap on the map beside the pin closes only the menu (Back is its „Abbrechen“, the pin goes)
        pinTip()
        device.click((origin[0] + 40 * dp).toInt(), (origin[1] + tip.second).toInt())
        assertNotNull("the menu closed, the place keeps its chip", findFresh(chip, 5_000))
        shot("chip-2-map")

        clickText(Txt.s(Res.string.plan_hint_first_point_question))
        assertNotNull("the search page", findFresh(By.text(Txt.s(Res.string.search_placeholder)), 10_000))
        pause(1_000, "the search page has faded in")
        shot("chip-3-search")
        // closes the keyboard only – with none up (a slow emulator) Back would close the page
        if ("mInputShown=true" in device.executeShellCommand("dumpsys input_method")) device.pressBack()
        pause(1_000, "the keyboard is down")
        shot("chip-3b-search-no-keyboard")
        assertTrue("the search page is still open", read { it.searchFlow.searchOpen })
        assertTrue("no chip of the old place on the search page", goneFresh(chip, 2_000))

        clickText(Txt.s(Res.string.common_cancel))
        assertNotNull("Cancel changes nothing: the found place is still there", findFresh(chip, 5_000))
        assertEquals("olive-1", read { it.searchFlow.searchMark?.id })
        shot("chip-4-back")

        // the menu stands above the held spot (22 dp), its last row is 52 dp high: held 78 dp under the pin's tip, that row
        // lies where the chip is (6 to 54 dp under the tip)
        val at = GeoPoint(olive.lat, olive.lon)
        showOnMap(at, at)
        pinTip()
        val chipAt = findFresh(chip, 5_000)!!.visibleCenter
        fun holdBelow() {
            hold(origin[0] + tip.first, origin[1] + tip.second + 78 * dp, takeAddMenu = false)
            waitUntil("the first-point menu", 5_000) { read { it.placeAdd.firstPointMenu } != null }
        }
        holdBelow()
        shot("chip-5-hold-menu")
        device.pressBack() // nothing chosen
        waitUntil("the menu closed", 5_000) { read { it.placeAdd.firstPointMenu } == null }
        assertNotNull("the found place keeps its chip after the menu", findFresh(chip, 5_000))

        holdBelow()
        val row = findFresh(By.text(Txt.s(Res.string.suggest_ui_from_here)), 5_000)!!.visibleBounds
        assertTrue("the test's spot: the chip's place $chipAt lies on the row $row", chipAt.y in row.top..row.bottom)
        device.click(chipAt.x, chipAt.y)
        waitUntil("the tap is the menu row's, not the chip's under it", 5_000,
            { "the place's menu open: ${read { it.placeMenus.poiMenu != null }}" }) { read { it.suggest.wishOpen } }
        shot("chip-6-row-tapped")
    }

    private fun <T> read(f: (com.onpath.app.ui.AppViewModel) -> T): T {
        var v: T? = null
        scenario.onActivity { v = f(vm(it)) }
        @Suppress("UNCHECKED_CAST") return v as T
    }
}
