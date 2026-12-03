package com.onpath.app.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Warning
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.onpath.strings.*
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import java.util.Locale

/**
 * PICTURES ONLY (captain 2026-12-03, Chriss 21:59 „lässt einen ahnungslos zurück“): the box before „Los geht’s“ while the
 * route's maps load, in two variants for Chriss to choose. 1: a bar in the box, the time under it when it is known.
 * 2: the box as today plus one line „3 von 7 …“. States: loading, loading without a time, done, no network. The texts
 * for „done“ and „no network“ are proposals (A / B), not product texts yet.
 */
abstract class StartBoxProgressGallery(fontScale: Float = 1f, private val boxWidth: Dp = 366.dp) {
    @get:Rule val paparazzi = ShotGallery.paparazzi(fontScale)

    @Composable private fun Slot(m: Message) = OnPathTheme {
        Box(Modifier.padding(start = MessagePlacement.GAP_DP.dp).width(boxWidth)) { MessageCard(m) }
    }

    private fun missing(progress: MessageProgress?, title: String = Txt.s(Res.string.plan_maps_not_all)) = Message(MessageKind.FRAGE, title,
        buttons = listOf(MessageButton(Txt.s(Res.string.common_cancel)) {}, MessageButton(Txt.s(Res.string.plan_bar_go)) {}.apply { icon = Icons.Filled.Warning }),
        tone = ButtonTone.WARN, progress = progress)
    private fun ready(title: String) = Message(MessageKind.FRAGE, title, buttons = listOf(MessageButton(Txt.s(Res.string.plan_bar_go)) {}), tone = ButtonTone.EDIT)
    private val de get() = Locale.getDefault().language == "de"
    private fun count(done: Int, all: Int) = Txt.s(Res.string.maps_bg_areas_count, done, all)
    private fun time(min: Int) = Txt.s(Res.string.maps_time_minutes, min)
    private val doneA get() = if (de) "Alle Karten für die Route sind geladen." else "All maps for the route are loaded."
    private val doneB get() = if (de) "Fertig – die Route ist offline verfügbar." else "Done – the route is available offline."
    private val offA get() = if (de) "Kein Netz – die übrigen Karten laden, sobald du wieder online bist." else "No connection – the other maps load as soon as you are online."
    private val offB get() = if (de) "Offline: 3 von 7 Karten da, der Rest kommt mit Netz." else "Offline: 3 of 7 maps here, the rest comes with a connection."

    @Test fun variant1() = paparazzi.snapshot {
        Gallery {
            cell("V1 loading") { Slot(missing(MessageProgress(43, "${count(3, 7)} · ${time(2)}"))) }
            cell("V1 loading, no time yet") { Slot(missing(MessageProgress(12, count(1, 7)))) }
        }
    }

    @Test fun variant1End() = paparazzi.snapshot {
        Gallery {
            cell("V1 done (A)") { Slot(ready(doneA)) }
            cell("V1 done (B)") { Slot(ready(doneB)) }
            cell("V1 no network (A)") { Slot(missing(MessageProgress(43, count(3, 7), paused = true), offA)) }
            cell("V1 no network (B)") { Slot(missing(MessageProgress(43, null, paused = true), offB)) }
        }
    }

    @Test fun variant2() = paparazzi.snapshot {
        Gallery {
            cell("V2 loading") { Slot(missing(MessageProgress(null, count(3, 7)))) }
            cell("V2 loading, no time yet") { Slot(missing(MessageProgress(null, count(1, 7)))) }
            cell("V2 done (A)") { Slot(ready(doneA)) }
            cell("V2 no network (A)") { Slot(missing(MessageProgress(null, count(3, 7)), offA)) }
        }
    }
}

class StartBoxProgressGermanTest : StartBoxProgressGallery() {
    private val before = Locale.getDefault()
    @Before fun german() = Locale.setDefault(Locale.GERMANY)
    @After fun back() = Locale.setDefault(before)
}

class StartBoxProgressEnglishTest : StartBoxProgressGallery() {
    private val before = Locale.getDefault()
    @Before fun english() = Locale.setDefault(Locale.UK)
    @After fun back() = Locale.setDefault(before)
}

class StartBoxProgressGermanLargeFontTest : StartBoxProgressGallery(2.0f, (1080 / 2.75f - 2 * MessagePlacement.GAP_DP).dp) {
    private val before = Locale.getDefault()
    @Before fun german() = Locale.setDefault(Locale.GERMANY)
    @After fun back() = Locale.setDefault(before)
}
