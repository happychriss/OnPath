package com.onpath.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material.icons.filled.Warning
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import app.cash.paparazzi.DeviceConfig
import app.cash.paparazzi.Paparazzi
import com.android.resources.Density
import com.onpath.app.domain.OfflineReady
import com.onpath.app.ui.common.FloatBar
import com.onpath.app.ui.common.FloatCard
import com.onpath.app.ui.common.FloatTone
import com.onpath.app.ui.tour.StartBox
import com.onpath.app.ui.tour.StartBoxLoad
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import java.io.File
import java.util.Locale
import com.onpath.strings.*

/** The one box before a tour starts and a large route's question (Chriss 2026-11-29 22:14 / 22:25 / 22:28): words, buttons, where they hang. */
class StartBoxTest {
    private val before = Locale.getDefault()
    @Before fun german() = Locale.setDefault(Locale.GERMANY)
    @After fun back() = Locale.setDefault(before)

    private val SEES = "Du kannst starten: Route und Abbiegehinweise sind da, die Karte fehlt dort noch."
    private fun gap(m: Double, why: OfflineReady.Why?) = OfflineReady.Result(OfflineReady.State.MISSING, m, false, 0, marginMissing = true, why = why)
    private fun of(straight: Boolean, maps: Boolean) = startCard(StartBox(straight, maps), {}, {})

    @Test fun missingMapsAreSaidOnTheYellowButton() {
        val m = of(false, true)
        assertEquals("not known how much: no made-up length", "Karten noch nicht vollständig", m.ui.title)
        assertEquals("no second line, no „5 von 9“", emptyList<String>(), m.ui.texts)
        assertEquals("nothing loads (Chriss 2026-12-27)", listOf("Zurück zum Plan", "Mit Kartenlücken los"), m.buttons.map { it.label })
        assertEquals(listOf(FloatTone.WAY_OUT, FloatTone.WARN), m.buttons.map { it.tone })
        assertNotNull("with a warning sign", m.buttons.last().icon)
    }

    @Test fun straightPartsAndMapsAreOneBox() {
        val m = of(true, true)
        assertEquals("Teile dieser Route wurden nicht gefunden", m.ui.title)
        assertEquals(listOf("Die gestrichelten Teile sind gerade Linien, keine Wege.", "Es sind noch nicht alle Karten für die Route geladen."), m.ui.texts)
        assertEquals(listOf("Zurück zum Plan", "Mit Kartenlücken los"), m.buttons.map { it.label })
        assertEquals("only straight parts: no word of maps", listOf("Abbrechen", "Los geht’s"), of(true, false).buttons.map { it.label })
        assertEquals("the maps came meanwhile: only the straight parts are left",
            listOf("Die gestrichelten Teile sind gerade Linien, keine Wege."), of(true, false).ui.texts)
    }

    /** V1A (Chriss 2026-12-03 22:50): the bar and line of the map wait in the box; without a network the box says what is here. */
    @Test fun whileTheMapsLoadTheBoxShowsTheirProgress() {
        val taps = mutableListOf<String>()
        fun words(load: StartBoxLoad?, known: OfflineReady.Result) = startCard(StartBox(false, true), {}, { taps += "back" }, load, known = known, onWait = { taps += "wait" })
            .buttons.also { it.first().onClick() }.map { it.label }
        val wait = listOf("Auf Karten warten", "Mit Kartenlücken los"); val back = listOf("Zurück zum Plan", "Mit Kartenlücken los")
        assertEquals("they load", wait, words(StartBoxLoad(43, "117 von 242 MB", false), gap(1_200.0, null)))
        assertEquals("asked for a moment ago, no progress yet", wait, words(null, OfflineReady.Result(OfflineReady.State.LOADING, 0.0, false, 0)))
        assertEquals("paused: nothing to wait for", back, words(StartBoxLoad(43, null, true), gap(1_200.0, OfflineReady.Why.WIFI)))
        assertEquals("no network", back, words(StartBoxLoad(43, null, true, offline = true), gap(1_200.0, OfflineReady.Why.OFFLINE)))
        assertEquals("only „Auf Karten warten“ waits", listOf("wait", "wait", "back", "back"), taps)
        val here = mapsCompleteMessage({ taps += "go" }, { taps += "later" })
        assertEquals("then Plan says it, the start is the user's", listOf("Karten vollständig", "Später", "Los geht’s"), listOf(here.title) + here.buttons.map { it.label })
        here.buttons.last().onClick(); assertEquals("go", taps.last())
        val loading = startCard(StartBox(false, true), {}, {}, StartBoxLoad(43, "117 von 242 MB", false), known = gap(1_200.0, null)).ui
        assertEquals("Karten noch nicht vollständig", loading.title)
        assertEquals("117 von 242 MB", loading.status)
        assertEquals("why folds out", Txt.s(Res.string.plan_maps_loading_why), loading.answer)
        assertEquals("the start waits for nothing", Txt.s(Res.string.plan_start_goes_on), loading.hint)
        val stopped = startCard(StartBox(false, true), {}, {}, StartBoxLoad(43, null, true), known = gap(1_200.0, OfflineReady.Why.FAILED)).ui
        assertEquals("failed: for how much, why, and what one sees then", "Für 1,2 km fehlt noch die Karte", stopped.title)
        assertEquals(listOf("Das Laden ist fehlgeschlagen. $SEES"), stopped.texts)
        assertNull(stopped.question); assertNull(stopped.hint)
        assertEquals(FloatBar(43), loading.bar)
        val off = startCard(StartBox(false, true), {}, {}, StartBoxLoad(43, null, true, offline = true), known = gap(1_200.0, OfflineReady.Why.OFFLINE))
        assertEquals("Für 1,2 km fehlt noch die Karte", off.ui.title)
        assertEquals(listOf("Gerade kein Netz. $SEES"), off.ui.texts)
        assertNull("nothing moves: no bar", off.ui.bar)
        val margin = startCard(StartBox(false, true), {}, {}, StartBoxLoad(43, null, true, offline = true), known = gap(0.0, OfflineReady.Why.OFFLINE)).ui
        assertEquals("only beside the route: no stretch of it is without a map", "Karten noch nicht vollständig" to listOf("Gerade kein Netz."), margin.title to margin.texts)
        val changed = startCard(StartBox(false, false), {}, {}, null, ready = false)
        assertEquals("the route changed while the start waits: it says that it records", Txt.s(Res.string.nav_notif_wait_title), changed.ui.title)
        assertEquals("what is recorded is dropped by „Abbrechen“ only", "Abbrechen", changed.buttons.first().label)
        assertEquals("Los geht’s waits for the new route, Abbrechen never", listOf(false, true), changed.buttons.map { it.busy })
        assertNull("all there: no bar", startCard(StartBox(true, false), {}, {}, StartBoxLoad(100, null, false)).ui.bar)
    }

    /** „Doppelt?“ (Chriss): it stood at the top while the wait window for the routing data stood below. */
    @Test fun theLargeRoutesQuestionNamesTheSizeAndWaitsForTheWaitWindow() {
        val wait = com.onpath.app.ui.progress.OneWait()
        val data = MapLoadUi(MapLoadUi.Kind.LOADING, 34, null, asked = true)
        fun top(map: MapLoadUi?, now: Long) = wait.next(com.onpath.app.ui.progress.OneWait.In(map = map), now).let { s ->
            s.sign to PlanTop.routeAsk("ask", startBox = false, waits = s.chipSilent, window = false)
        }
        val box = com.onpath.app.ui.progress.OneWait.Sign.BOX
        assertEquals("before the window comes: no question that goes again at once", null, top(data, 0).second)
        assertEquals("the window alone", box to null, top(data, 1_000))
        wait.toBackground()
        assertEquals("OK: the data load on, now it asks", com.onpath.app.ui.progress.OneWait.Sign.NONE to "ask", top(data, 1_500))
        top(null, 9_000) // that wait is over
        assertEquals("a new wait", null, top(data, 20_000).second)
        top(data, 21_000)
        assertEquals("all there: it asks", "ask", (22_000L..30_000L step 500).map { top(null, it) }.last().second)
        assertNull("the sign's own window is one too", PlanTop.routeAsk("ask", startBox = false, waits = false, window = true))
        assertNull("the start's box asks itself", PlanTop.routeAsk("ask", startBox = true, waits = false, window = false))

        val m = routeAskMessage(420L * 1_048_576, {}, {})
        assertEquals("Karten für die Tour laden?", m.title)
        assertEquals("Ohne Karten geht die Tour unterwegs nicht offline. Etwa 420 MB.", m.detail)
        assertEquals(listOf("Später", "Laden"), m.buttons.map { it.label })
        assertEquals("before the start the same words", listOf(m.title, m.detail) to listOf("Später", "Laden"),
            routeAskCard(420L * 1_048_576, {}, {}).let { listOf(it.ui.title, it.ui.texts.single()) to it.buttons.map { b -> b.label } })
    }

    private fun answer(known: com.onpath.app.domain.OfflineReady.Result?, limitMs: Long = 2_000, check: () -> com.onpath.app.domain.OfflineReady.Result?): Boolean {
        var out: Boolean? = null
        kotlinx.coroutines.runBlocking { RouteOffline.missing(this, known, check, { out = it }, limitMs) }
        return out!!
    }
    private fun result(s: com.onpath.app.domain.OfflineReady.State) = com.onpath.app.domain.OfflineReady.Result(s, 0.0, false, 0)
    private val ready = result(com.onpath.app.domain.OfflineReady.State.READY)

    /** Captain 2026-11-29 22:50: what Plan knows answers at once; unknown, failed or too slow = the box, never a silent start. */
    @Test fun anUnknownStateShowsTheBoxAndAKnownOneCostsNothing() {
        assertFalse(answer(ready) { error("never asked") })
        assertTrue(answer(result(com.onpath.app.domain.OfflineReady.State.LOADING)) { error("never asked") })
        assertFalse(answer(null) { ready })
        assertTrue("it cannot tell", answer(null) { null })
        assertTrue("too slow", answer(null, limitMs = 50) { Thread.sleep(400); ready })
        // Pixel 7, 2026-12-04: „Los geht's“ did nothing – a check that throws must still answer, else every later tap is silent
        assertTrue("it threw", answer(null) { throw IllegalStateException("cells broke") })
        assertTrue("an Error too", answer(null) { throw StackOverflowError() })
    }

    /** Pixel 7, 2026-11-30: the box half over „Nur Übersichtskarte · Detailkarte laden“ – one sign at a place, in every combination. */
    @Test fun nothingElseStandsWhereTheBoxStands() {
        val yesNo = listOf(false, true)
        for (m in yesNo) for (p in yesNo) for (strip in yesNo) for (overview in yesNo) {
            val open = PlanTop.of(true, "message".takeIf { m }, "pill".takeIf { p }, strip, overview)
            val what = "message $m pill $p strip $strip overview $overview"
            assertNull(what, open.message); assertNull(what, open.pill)
            assertFalse(what, open.strip); assertFalse(what, open.overview)
            assertTrue("$what: the box stands there, the waiting sign keeps away", open.boxStands)
            val closed = PlanTop.of(false, "message".takeIf { m }, "pill".takeIf { p }, strip, overview)
            assertEquals("$what, box closed: at most one of them", listOf(closed.message != null, closed.pill != null, closed.strip).count { it },
                if (m || p || strip) 1 else 0)
            assertEquals(what, overview, closed.overview)
            assertEquals(what, m || p, closed.boxStands)
        }
    }

    /**
     * Pixel 7, 2026-11-30 (picture 18): „Nur Übersichtskarte · Detailkarte laden“ stood while the white pill waited for that very map.
     * Its state is the waiting rule's own ([com.onpath.app.ui.progress.WaitForm]); when the wait is over the pill comes back.
     */
    @Test fun theOverviewPillGoesWhileTheUserWaitsForTheMap() {
        val yesNo = listOf(false, true)
        for (form in com.onpath.app.ui.progress.WaitForm.entries) for (box in yesNo) for (m in yesNo) for (p in yesNo) for (overview in yesNo) {
            val placed = PlanTop.of(box, "message".takeIf { m }, "pill".takeIf { p }, overview = overview, mapWait = form)
            val what = "$form box $box message $m pill $p overview $overview"
            assertEquals(what, overview && !box && form == com.onpath.app.ui.progress.WaitForm.NOTHING, placed.overview)
            assertEquals("$what: the wait moves nothing else", PlanTop.of(box, "message".takeIf { m }, "pill".takeIf { p }).boxStands, placed.boxStands)
        }
        val pill = File("src/main/java/com/onpath/app/ui/progress/WaitPill.kt").readText()
        assertTrue("one source: the rule itself", pill.contains("if (MapWaitTitle.now == null) WaitForm.NOTHING else WaitForm.of(waited)"))
        assertTrue("gone with the wait", pill.contains("onDispose { MapWaitTitle.form = WaitForm.NOTHING }"))
    }

    /** The box said „Offline verfügbar“ while the word top right still said „lädt …“ (Pixel 7, 2026-11-30): one answer for both. */
    @Test fun theBoxAndTheWordTopRightReadTheSameState() {
        val vm = File("src/main/java/com/onpath/app/ui/tour/AppTourSessionHost.kt").readText()
        assertTrue(vm.contains("if (line === vm.route?.points) vm.mapData.knownOffline(line, activity)?.let { vm.offlineReady = it }; done(missing)"))
    }

    /** The screen draws only what [PlanTop] lets through (with or without the strip). */
    @Test fun theScreenAsksPlanTop() {
        val map = File("src/main/java/com/onpath/app/ui/MapScreen.kt").readText()
        assertTrue(map.contains("PlanTop.of(vm.tourSession.startBox != null, "))
        for ((draw, from) in listOf("    MessageSlot(" to "placed.message", "MapNoticePill(" to "placed.pill"))
            Regex(Regex.escape(draw) + "(\\w+(\\.\\w+)?)").findAll(map).forEach { assertEquals(draw, from, it.groupValues[1]) }
        if (map.contains("BackgroundDownloadChip(")) assertTrue(map.substringBefore("BackgroundDownloadChip(").takeLast(200).contains("placed.strip"))
        assertTrue(map.substringBefore("OverviewPill(onLoad").takeLast(700).contains("PlanTop.of<Any, Any>(vm.tourSession.startBox != null, null, null, overview = true, mapWait = com.onpath.app.ui.progress.MapWaitTitle.form).overview"))
        assertTrue(map.contains("vm.mapData.topBoxShown = placed.boxStands"))
    }

    @Test fun theSignBesideTheOfflineLineSaysTheSame() {
        assertEquals(androidx.compose.material.icons.Icons.Filled.Warning, OfflineSign.of(com.onpath.app.domain.OfflineReady.State.MISSING))
        assertEquals(androidx.compose.material.icons.Icons.Filled.Sync, OfflineSign.of(com.onpath.app.domain.OfflineReady.State.LOADING))
        assertNull(OfflineSign.of(com.onpath.app.domain.OfflineReady.State.READY))
        assertTrue(File("src/main/java/com/onpath/app/ui/PlanPanel.kt").readText().contains("OfflineSign.of(state) ?: Icons.Filled.CloudDone"))
    }

    @Test fun wiring() {
        val ui = "src/main/java/com/onpath/app/ui"
        assertTrue(File("$ui/RouteDialogs.kt").readText().contains("StartBoxHost(vm)"))
        assertTrue(File("$ui/PlanQuestion.kt").readText().contains("PlanTop.routeAsk(vm.mapData.routeAsk, vm.tourSession.startBox != null, com.onpath.app.ui.progress.PlanWait.chipSilent, vm.mapData.background.open)?.let { routeAskMessage(it.bytes"))
        assertTrue(File("$ui/PlanQuestion.kt").readText().contains("if (vm.tourSession.mapsComplete && !covered) mapsCompleteMessage("))
        val flow = File("$ui/MapDataFlow.kt").readText()
        assertTrue("a build that cannot load maps never asks", flow.contains("if (!cells.downloadsAvailable) done(false)"))
        assertTrue("the answer survives a restart", flow.contains("answers = com.onpath.app.cells.StoredRouteAnswers("))
        assertTrue("MD-11: a trip's day is never asked", flow.contains("ask = cells.tourCells.isEmpty()"))
        val check = File("$ui/RouteOffline.kt").readText()
        assertTrue("the whole margin", check.contains("cells.cellsAlong(line, OfflineCorridor.marginM(activity))"))
        assertTrue("a cut-off corridor is said", check.contains("cutOff = along.size >= CellTriggers.CORRIDOR_LIMIT"))
        assertFalse("one check, not two", flow.contains("OfflineReady.of("))
    }
}

/** The boxes drawn; the large font is the subclass. */
open class StartBoxScreenshotTest {
    private val before = Locale.getDefault()
    @Before fun german() = Locale.setDefault(Locale.GERMANY)
    @After fun back() = Locale.setDefault(before)
    open val scale = 1f

    @get:Rule
    val paparazzi = Paparazzi(
        deviceConfig = DeviceConfig.PIXEL_5.copy(screenWidth = 1024, screenHeight = 4000, xdpi = 428, ydpi = 428, density = Density.create(420)),
        showSystemUi = false,
    )

    @Test fun boxes() {
        paparazzi.unsafeUpdateConfig(paparazzi.let { DeviceConfig.PIXEL_5.copy(screenWidth = 1024, screenHeight = 4000, xdpi = 428, ydpi = 428,
            density = Density.create(420), fontScale = scale) })
        paparazzi.snapshot {
            OnPathTheme {
                Column(Modifier.background(Color(0xFFE8EEDC)).fillMaxSize().padding(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    for (b in listOf(StartBox(false, true), StartBox(true, true), StartBox(false, false)))
                        startCard(b, {}, {}).let { FloatCard(it.ui, it.buttons) }
                    PlanQuestionCard(mapsCompleteMessage({}, {}))
                    PlanQuestionCard(routeAskMessage(420L * 1_048_576, {}, {}))
                }
            }
        }
    }
}

class StartBoxLargeFontScreenshotTest : StartBoxScreenshotTest() { override val scale = 2f }
