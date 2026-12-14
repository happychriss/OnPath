package com.onpath.app.ui.progress

import com.onpath.app.cells.CellId
import com.onpath.app.cells.CellState
import com.onpath.app.ui.MapLoadUi
import com.onpath.app.ui.MapWait
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.Locale

/**
 * One wait window, one title (Chriss / captain 2026-12-11, VISION: nothing flickers; the planner's onboarding-smoke B1b): with a
 * slow answer of the map server the window opened as „Karte für deine Gegend“ and turned into the build window „Detailkarten
 * für diese Gegend“. [MapWait] and [OneWait] run together as PlanWaitHost runs them: the measurement every second and at
 * each new state, the owner's look every half second.
 */
class BuildWindowOneTitleTest {
    private val before = Locale.getDefault()
    @Before fun german() = Locale.setDefault(Locale.GERMANY)
    @After fun back() = Locale.setDefault(before)

    private val a = CellId(543, 361)
    private val b = CellId(544, 361)
    private val run = RouteWaitUi(20, emptyList(), null, elapsedS = 3)
    private val queued = CellState.Queued(1, 300)

    /** What the user sees: each change of the box's title with its time; "" = no box. */
    private fun titles(untilMs: Long, focus: List<CellId> = listOf(a), day: Int? = null, route: Boolean = false, running: Boolean = false,
                       state: (CellId, Long) -> CellState): List<Pair<Long, String>> {
        val wait = MapWait(); val owner = OneWait()
        val seen = mutableListOf(0L to "")
        var ui: MapLoadUi? = null; var last: Map<CellId, CellState> = emptyMap()
        for (t in 0..untilMs step 500) {
            val states = focus.associateWith { state(it, t) }
            if (t % 1000 == 0L || states != last) ui = wait.update(focus, states, emptyMap(), null, null, t)?.copy(asked = true, route = route)
            last = states
            val s = owner.next(OneWait.In(map = ui, route = run.takeIf { running }, day = day), t)
            val title = if (s.sign == OneWait.Sign.BOX) s.window!!.title else ""
            if (title != seen.last().second) seen += t to title
        }
        return seen.drop(1)
    }

    /** The server answers after [ms] that it builds the area. */
    private fun builds(ms: Long) = { _: CellId, t: Long -> if (t < ms) CellState.Requested else queued }

    @Test fun aSlowAnswerOpensTheBuildWindowOnly() {
        for (ms in listOf(1_500L, 2_500L, 3_000L))
            assertEquals("answer after $ms ms", listOf(ms to MapLoadUi.BUILD_TITLE), titles(20_000, state = builds(ms)))
    }

    /** Built, then downloaded: the window that said the server builds the map keeps that title to its end (the planner's B1b). */
    @Test fun theBuiltAreasDownloadKeepsTheBuildTitle() {
        fun at(t: Long, download: (Long) -> CellState) = if (t < 2_000) CellState.Requested else if (t < 12_000) queued else if (t < 30_000) download(t) else CellState.Ready("1")
        val loads = { t: Long -> CellState.Downloading((t - 12_000) * 400, 9_000_000) }
        val seen = titles(40_000) { _, t -> at(t, loads) }
        // … the last picture at 100 % too, then the window goes
        assertEquals(listOf(MapLoadUi.BUILD_TITLE, ""), seen.map { it.second })
        assertEquals(2_000L, seen.first().first)
        assertTrue("open until everything is there: $seen", seen.last().first >= 30_000)
        // the connection lost for a while: the same window, its line says why
        val lost = titles(40_000) { _, t -> at(t) { if (it in 15_000..20_000) CellState.Offline("kein Netz") else loads(it) } }
        assertEquals(listOf(MapLoadUi.BUILD_TITLE, ""), lost.map { it.second })
    }

    /** A limit of the server and a failure say themselves, and the next wait starts with its own title. */
    @Test fun aHoldAFailureAndTheNextWaitHaveTheirOwnTitle() {
        val owner = OneWait()
        val ui = MapLoadUi(MapLoadUi.Kind.PREPARING, 8, 720, regions = 1, asked = true, building = true, buildingAreas = 1)
        val loads = ui.copy(kind = MapLoadUi.Kind.LOADING, percent = 60, building = false)
        fun title(m: MapLoadUi, t: Long) = owner.next(OneWait.In(map = m), t).window?.title
        title(ui, 0)
        assertEquals(MapLoadUi.BUILD_TITLE, title(ui, 1_000))
        assertEquals(MapLoadUi.BUILD_TITLE, title(loads, 2_000))
        val held = ui.copy(serverWait = "day")
        assertEquals("a limit holds the areas: nothing is built", "Karte für deine Gegend", title(held, 2_500))
        assertEquals(MapLoadUi.BUILD_TITLE, title(ui, 2_800))
        val failed = loads.copy(kind = MapLoadUi.Kind.FAILED, reason = "x")
        assertEquals(failed.title, title(failed, 3_000))
        owner.stop()
        title(loads, 10_000)
        assertEquals("Karte für deine Gegend", title(loads, 11_000))
    }

    /**
     * The window behind the map's load sign (MapBackgroundWindow: a picture every second, its title by [BuildTitle]), left open
     * while a build ends: it keeps „Detailkarten für diese Gegend“ too; opened afterwards it has its own title.
     */
    @Test fun theLoadSignsWindowKeepsTheBuildTitle() {
        fun at(t: Long) = if (t < 10_000) queued else if (t in 15_000..18_000) CellState.Offline("kein Netz") else CellState.Downloading((t - 10_000) * 200, 9_000_000)
        val wait = MapWait(); val title = BuildTitle()
        val pictures = (0L..30_000L step 1_000).map { t -> wait.update(listOf(a), mapOf(a to at(t)), emptyMap(), null, null, t)!! }
        assertEquals("the pictures' own titles turn", listOf(MapLoadUi.BUILD_TITLE, "Karte für deine Gegend"), pictures.map { it.window.title }.distinct())
        assertEquals(listOf(MapLoadUi.BUILD_TITLE), pictures.map(title::of).distinct())
        assertEquals("Karte für deine Gegend", BuildTitle().of(pictures.last()))
        val code = java.io.File("src/main/java/com/onpath/app/ui/MapBackgroundUi.kt").readText().substringAfter("fun MapBackgroundWindow(").substringBefore("/** OK; waiting")
        assertTrue("the window asks the rule", code.contains("WaitWindowDialog(shown.window.copy(title = title.of(shown))"))
        assertTrue("anew for each opening", code.indexOf("remember { BuildTitle() }") > code.indexOf("if (!data.background.open) return"))
    }

    /** The maps along a route, a limit of the server and a failure have words of their own there as well. */
    @Test fun theLoadSignsWindowKeepsItsOtherWords() {
        val title = BuildTitle()
        val built = MapLoadUi(MapLoadUi.Kind.PREPARING, 8, 720, regions = 2, building = true, buildingAreas = 1)
        val loads = built.copy(kind = MapLoadUi.Kind.LOADING, building = false)
        assertEquals(MapLoadUi.BUILD_TITLE, title.of(built))
        assertEquals("Karten entlang der Route", title.of(loads.copy(route = true)))
        assertEquals(loads.copy(kind = MapLoadUi.Kind.FAILED).title, title.of(loads.copy(kind = MapLoadUi.Kind.FAILED)))
        assertEquals(MapLoadUi.BUILD_TITLE, title.of(loads))
        assertEquals("Karte für deine Gegend", title.of(built.copy(serverWait = "day")))
        assertEquals("nothing was built: the title is free again", "Karte für deine Gegend", title.of(loads))
    }

    /** Beside a route, or for a day of a trip, the box comes at once as before (Chriss 2026-12-06, captain 2026-12-12). */
    @Test fun aRouteAndADayWaitForNothing() {
        assertEquals(1_000L to "Karten entlang der Route", titles(20_000, listOf(a, b), route = true, state = builds(3_000)).first())
        assertEquals(1_000L to "Tag 1 wird vorbereitet", titles(20_000, listOf(a, b), day = 1, state = builds(3_000)).first())
        assertEquals("a run beside a place's map", 1_000L to "Karte für deine Gegend", titles(20_000, running = true, state = builds(2_500)).first())
    }

    /** Not asked for yet counts as no answer too (a first visit: the area goes None → Requested → Queued). */
    @Test fun notAskedYetIsNoAnswer() =
        assertEquals(listOf(3_000L to MapLoadUi.BUILD_TITLE),
            titles(20_000) { _, t -> if (t < 1_500) CellState.None else if (t < 3_000) CellState.Requested else queued })

    /** The server has the map: the plain window, at once with the answer. */
    @Test fun aMapThatIsThereKeepsItsTitle() =
        assertEquals(listOf(3_000L to "Karte für deine Gegend"),
            titles(20_000) { _, t -> if (t < 3_000) CellState.Requested else CellState.Downloading(t, 9_000_000) })

    /** No answer within 3 s: the window comes as it is – longer without any sign is too long (captain 2026-12-12); a later answer changes its title. */
    @Test fun noAnswerForThreeSecondsShowsTheWindow() {
        assertEquals(listOf(3_000L to "Karte für deine Gegend"), titles(20_000) { _, _ -> CellState.Requested })
        assertEquals(listOf(3_000L to "Karte für deine Gegend", 5_000L to MapLoadUi.BUILD_TITLE), titles(20_000, state = builds(5_000)))
    }

    /** A quick answer and a lost connection: as before, from the first second ([WaitForm.MAP_MS]). */
    @Test fun aKnownStateWaitsForNothing() {
        assertEquals(listOf(1_000L to MapLoadUi.BUILD_TITLE), titles(5_000, state = builds(500)))
        assertEquals(1_000L, titles(5_000) { _, _ -> CellState.Offline("kein Netz") }.single().first)
    }

    /** One of two areas answered: what the server does is known, the window opens. */
    @Test fun oneAnswerOfSeveralIsEnough() =
        assertEquals(listOf(2_000L to MapLoadUi.BUILD_TITLE),
            titles(12_000, listOf(a, b)) { c, t -> if (c == b && t >= 2_000) queued else if (c == b || t < 11_000) CellState.Requested else queued })

    /** The window is up and the user taps another place: it stays up while the server is asked about it. */
    @Test fun anOpenWindowIsNotTakenAway() {
        val owner = OneWait()
        fun ui(s: CellState, t: Long) = MapWait().update(listOf(a), mapOf(a to s), emptyMap(), null, null, t)!!.copy(asked = true)
        owner.next(OneWait.In(map = ui(queued, 0)), 0)
        assertEquals(OneWait.Sign.BOX, owner.next(OneWait.In(map = ui(queued, 1_000)), 1_000).sign)
        for (t in 1_500L..9_000L step 500) assertTrue("at $t", owner.next(OneWait.In(map = ui(CellState.Requested, t)), t).sign == OneWait.Sign.BOX)
    }
}
