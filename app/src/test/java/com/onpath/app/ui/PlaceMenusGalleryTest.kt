package com.onpath.app.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.onpath.app.domain.PlaceAddMenu
import com.onpath.app.domain.MapGestures
import com.onpath.app.poi.Poi
import com.onpath.app.recording.GpsStatus
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import java.util.Locale

/**
 * The menus of a held spot / place / route point on the plan map – their rows, texts, tint and fit – as component
 * pictures, two per picture. Each cell is the real menu composable alone, at the width the map's overlays give it
 * ([AnchoredOverlay] / [HoldAddOverlay] allow 320 dp). Where a menu sits at its spot is not checked here: at a point, near
 * the right and the top edge [ScreenshotTest.pointMenuMiddlePoi] and [ScreenshotTest.pointMenuDestination], beside the ring
 * MapGestures.placeBeside's tests; the found place's menu above the pin or as a card [ScreenshotTest.sharedPlaceMenu]
 * (German) and [FoundPlaceMenuLargeFontGermanTest]. The font size 2.0 is a device config of its own
 * ([ShotGallery.paparazzi]).
 */
abstract class PlaceMenusGalleryTest(fontScale: Float = 1f) {
    @get:Rule
    val paparazzi = ShotGallery.paparazzi(fontScale)

    /** A menu as the map's overlay hosts size it: at most 320 dp wide; a little air round it for its shadow. */
    @Composable
    protected fun InOverlay(menu: @Composable () -> Unit) = OnPathTheme {
        Box(Modifier.padding(8.dp).widthIn(max = 320.dp)) { menu() }
    }

    private val inDoubt = listOf(PlaceAddMenu.Item.ADD_STOP, PlaceAddMenu.Item.NEW_DESTINATION)

    /** The held POI's menu (PoiMenu) with the add rows [items]. */
    @Composable
    protected fun PlaceAdd(vararg items: PlaceAddMenu.Item) = InOverlay {
        PoiMenu(Poi("n1", "cafe", "Waldcafé", 46.68, 11.25), onAdd = {}, onGoogle = {}, menu = PlaceAddMenu.Menu(items.toList()))
    }

    /**
     * Hold on a POI in Plan (owner 2026-11-15, variant A; 2026-11-17). In doubt (both about equal), inserting the cheaper:
     * „Insert“ first and tinted, „New destination“ plain under it. Past the goal, appending clearly shorter: only „New
     * destination“. Too far from the plan's last point to route: only „Als Start“ (Chriss).
     */
    @Test fun poiMenuAndClearGoal() = paparazzi.snapshot {
        Gallery {
            cell("poiMenu") { PlaceAdd(*inDoubt.toTypedArray()) }
            cell("poiMenuClearGoal") { PlaceAdd(PlaceAddMenu.Item.NEW_DESTINATION) }
            cell("poiMenuTooFar") { PlaceAdd(PlaceAddMenu.Item.START_HERE) }
        }
    }

}

/** The English and the German 1.0 galleries also hold the menus of the empty plan, the first point and the route point. */
abstract class PlaceMenusGalleryFullTest : PlaceMenusGalleryTest() {

    /**
     * First hold on an empty plan: Start here · Go here (from my location) (position known). Same without a position:
     * "Go here" disabled with the reason.
     */
    @Test fun firstPointMenuAndNoGps() = paparazzi.snapshot {
        Gallery {
            cell("firstPointMenu") { InOverlay { FirstPointMenu(null, onStartHere = {}, onFromMe = {}, onRoundTrip = {}) } }
            cell("firstPointMenuNoGps") { InOverlay { FirstPointMenu(MapGestures.fromMeBlocked(GpsStatus.SEARCHING, null), onStartHere = {}, onFromMe = {}) } }
        }
    }

}

class PlaceMenusGalleryGermanTest : PlaceMenusGalleryFullTest() {
    private val before = Locale.getDefault()
    @Before fun german() = Locale.setDefault(Locale.GERMANY)
    @After fun back() = Locale.setDefault(before)
}


/** German at the phone's largest font (2.0). */
class PlaceMenusGalleryGermanLargeFontTest : PlaceMenusGalleryTest(2.0f) {
    private val before = Locale.getDefault()
    @Before fun german() = Locale.setDefault(Locale.GERMANY)
    @After fun back() = Locale.setDefault(before)
}
