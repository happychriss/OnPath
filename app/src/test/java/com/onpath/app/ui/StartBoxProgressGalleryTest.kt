package com.onpath.app.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Warning
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.onpath.app.ui.common.FloatCard
import com.onpath.strings.*
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import java.util.Locale

/**
 * The box before „Los geht’s“ while the route's maps load (Chriss 2026-12-03 21:59 „lässt einen ahnungslos zurück“,
 * 22:50 „ich mag V1A“): a bar in the box with the count, the time under it when it is known; all here (sentence A) and
 * no network (sentence B, grey bar). DE, EN, font 2.0.
 */
abstract class StartBoxProgressGallery(private val fontScale: Float = 1f, private val boxWidth: Dp = 366.dp) {
    @get:Rule val paparazzi = ShotGallery.paparazzi(fontScale)

    @Composable private fun Slot(m: StartCard) = OnPathTheme {
        Box(Modifier.padding(start = MessagePlacement.GAP_DP.dp).width(boxWidth).heightIn(max = 800.dp)) { FloatCard(m.ui, m.buttons) }
    }

    private fun load(percent: Int, line: String?, paused: Boolean = false, offline: Boolean = false, bar: String? = null) =
        com.onpath.app.ui.tour.StartBoxLoad(percent, line, paused, offline, bar)
    private fun box(maps: Boolean, straight: Boolean = false, l: com.onpath.app.ui.tour.StartBoxLoad? = null) =
        startCard(com.onpath.app.ui.tour.StartBox(straight, maps), {}, {}, l, known = com.onpath.app.domain.OfflineReady.Result(
            com.onpath.app.domain.OfflineReady.State.MISSING, 1_200.0, false, 0, marginMissing = true, why = com.onpath.app.domain.OfflineReady.Why.OFFLINE))
    private fun count(done: Int, all: Int) = Txt.s(Res.string.maps_bytes_count, done, all)
    private val missing = true

    /** Loading with the time (at the bar's right end, Fassung C), without a reliable time (only the lower box of the two: at font 2.0 a second row does not fit), with the straight parts too. */
    @Test fun loading() = paparazzi.snapshot {
        Gallery {
            cell("loading") { Slot(box(missing, l = load(43, count(117, 242), bar = com.onpath.app.domain.TimeLeft.barLabel(120)))) }
            cell("no network") { Slot(box(missing, l = load(43, null, paused = true, offline = true))) }
            if (fontScale == 1f) cell("loading, no time yet") { Slot(box(missing, l = load(12, count(12, 242)))) }
            if (fontScale == 1f) cell("straight parts + loading") { Slot(box(missing, straight = true, l = load(43, count(117, 242)))) }
        }
    }

}

class StartBoxProgressGermanTest : StartBoxProgressGallery() {
    private val before = Locale.getDefault()
    @Before fun german() = Locale.setDefault(Locale.GERMANY)
    @After fun back() = Locale.setDefault(before)
}


class StartBoxProgressGermanLargeFontTest : StartBoxProgressGallery(2.0f, (1080 / 2.75f - 2 * MessagePlacement.GAP_DP).dp) {
    private val before = Locale.getDefault()
    @Before fun german() = Locale.setDefault(Locale.GERMANY)
    @After fun back() = Locale.setDefault(before)
}
