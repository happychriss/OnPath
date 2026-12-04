package com.onpath.app.ui

import com.onpath.app.cells.CellId
import com.onpath.app.cells.CellState
import com.onpath.app.domain.LoadStep
import com.onpath.app.domain.WaitStepState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Chriss 2026-11-29 on the Pixel 8, München → Hilden: 45 map areas in 8 minutes, the window said „wird vorbereitet …
 * dauert etwas länger“ all the time („als hätte sich das Handy aufgehängt“). Option 2: „28 von 45 Kartenbereichen“ and MB.
 */
class MapWaitCountTest {
    private val mb = 1_048_576L
    private val all = (0 until 45).map { CellId(530 + it % 9, 340 + it / 9) }

    /** The field run: [done] areas are in, one loads, some wait on the server, the last [unasked] were not even asked for yet. */
    private fun states(done: Int, unasked: Int, loading: CellState = CellState.Downloading(4 * mb, 10 * mb)) = all.mapIndexed { i, c ->
        c to when {
            i < done -> CellState.Ready("v")
            i == done -> loading
            i < all.size - unasked -> CellState.Downloading(0, 0)
            else -> CellState.Requested
        }
    }.toMap()

    @Test fun theStepShownIsTheOneRunningWhileAreasAreStillUnprepared() {
        val w = MapWait()
        for (t in 0..300) {
            val ui = w.update(all, states(t / 20, 16), emptyMap(), null, null, t * 1000L)!!
            assertEquals("second $t", MapLoadUi.Kind.LOADING, ui.kind)
        }
    }

    @Test fun aBatchBeingJoinedShowsTheJoinAndDoesNotTickTheLoading() {
        val w = MapWait()
        w.update(all, states(9, 0), emptyMap(), null, null, 0)
        val ui = w.update(all, states(18, 0, CellState.Installing), emptyMap(), null, null, 1_000)!!
        assertEquals(MapLoadUi.Kind.FINISHING, ui.kind)
        // owner's variant A 2026-12-04: a row before the running one is never empty – while a batch is joined the loading row is ticked
        assertEquals(WaitStepState.DONE, ui.steps[1].state)
        assertEquals(WaitStepState.DONE, ui.steps[0].state)
        val next = w.update(all, states(19, 0), emptyMap(), null, null, 30_000)!!
        assertEquals(MapLoadUi.Kind.LOADING, next.kind)
    }

    /** No number the app does not know: areas the server has not spoken about, and no server estimate. */
    @Test fun noTimeWhileAreasAreUnknownAndNoLateLineBesideTheCount() {
        val w = MapWait()
        for (t in 0..600) {
            val ui = w.update(all, states(t / 40, 16), emptyMap(), null, null, t * 1000L)!!
            assertNull("second $t: ${ui.line}", ui.line)
        }
    }

    @Test fun oneAreaWithoutAServerEstimatePromisesNoThreeMinutes() {
        val ui = MapWait().update(all.take(1), mapOf(all[0] to CellState.Requested), emptyMap(), null, null, 0)!!
        assertNull(ui.secondsLeft)
    }

    private fun ui(regions: Int = 45, done: Int = 28, bytes: Long? = 470 * mb, got: Long? = 290 * mb, kind: MapLoadUi.Kind = MapLoadUi.Kind.LOADING) =
        MapLoadUi(kind, 62, null, regions = regions, bytes = bytes, regionsDone = done, gotBytes = got, here = false)

    @Test fun theCountAndTheMegabytes() {
        assertEquals("28 of 45 map areas · 290 of 470 MB", ui().window.count)
        assertEquals("a size is not known: no MB, never a guess", "28 of 45 map areas", ui(got = null).window.count)
        assertEquals("one area: only its MB", "12 of 28 MB", ui(1, 0, 28 * mb, 12 * mb).window.count)
        assertNull("failed: nothing is counted", ui(kind = MapLoadUi.Kind.FAILED).window.count)
        assertEquals("offline: what is there stays readable", "28 of 45 map areas · 290 of 470 MB", ui(kind = MapLoadUi.Kind.OFFLINE).window.count)
    }

    @Test fun theMegabytesOnlyWhenTheServerNamedEverySize() {
        val w = MapWait()
        val some = { c: CellId -> if (c == all.last()) null else 10 * mb }
        val open = w.update(all, states(9, 16), emptyMap(), null, null, 0, known = some)!!
        assertNull(open.gotBytes)
        assertEquals("9 of 45 map areas", open.count)
        val told = w.update(all, states(9, 16), emptyMap(), null, null, 1_000, known = { 10 * mb })!!
        assertEquals("9 of 45 map areas · 94 of 450 MB", told.count)
    }

    @Test fun theTitleSaysTheRouteOnlyForItsMaps() {
        assertEquals("Maps along the route", ui().copy(route = true).title)
        assertEquals("Map for this place", ui().title)
        assertEquals("one area is no route", "Map for this place", ui(1, 0).copy(route = true).title)
        assertTrue(ui(kind = MapLoadUi.Kind.FAILED).copy(route = true).title.contains("could not"))
    }

    /** Bonn 13:11 on 2026-11-29: 9 s download, a 2.9 MB package behind it, 13.1 s join – the number never ran out before the end. */
    @Test fun theTimeCountsThePackageAndTheJoin() {
        MapWait.joinBytesPerS = 20.0 * mb
        val w = MapWait()
        val c = all[0]
        var ended = -1
        val left = HashMap<Int, Int?>()
        for (t in 0..40) {
            val s = when { t < 9 -> CellState.Downloading(t * 2 * mb, 18 * mb); t < 28 -> CellState.Installing; else -> CellState.Ready("v") }
            val u = w.update(listOf(c), mapOf(c to s), mapOf(all[1] to 360 * mb), null, null, t * 1000L, besideLeft = if (t < 18) 3 * mb else 0L)
            if (u == null || u.percent == 100) { ended = t; break }
            assertFalse("second $t: said it takes longer", u.late)
            left[t] = u.secondsLeft
        }
        assertEquals(28, ended)
        for ((t, l) in left) if (l != null) assertTrue("second $t said $l s, it took ${ended - t}", l >= ended - t)
    }

    /**
     * Samsung S10, Chriss 2026-12-04 18:52: 5 areas downloaded, then a 38 s join – the box said „0 von 5 · fast fertig“ and its
     * time stood at „noch etwa 15 Sekunden“. An area counts once it is downloaded (not only after the join), and a join past
     * its time says „dauert etwas länger…“ with several areas too (the `!many` of 8a39c690d only hid the line while
     * areas were not even known – that rule stays: [noTimeWhileAreasAreUnknownAndNoLateLineBesideTheCount]).
     */
    @Test fun severalAreasJoiningCountAsDownloadedAndSayWhenItTakesLonger() {
        MapWait.joinBytesPerS = 20.0 * mb
        val five = all.take(5)
        val w = MapWait()
        for (t in 0..4) w.update(five, five.associateWith { CellState.Downloading(t * 2 * mb, 10 * mb) }, emptyMap(), null, null, t * 1000L)
        var late = false
        for (t in 5..120) {
            val u = w.update(five, five.associateWith { CellState.Installing }, emptyMap(), null, null, t * 1000L)!!
            assertEquals("second $t", MapLoadUi.Kind.FINISHING, u.kind)
            assertEquals("second $t: downloaded areas count", 5, u.regionsDone)
            assertTrue("second $t: ${u.count}", u.count!!.startsWith("5 of 5 map areas"))
            if (u.late) { late = true; assertEquals(com.onpath.app.domain.TimeLeft.LATE, u.line) }
        }
        assertTrue("a join past its time says it takes longer", late)
    }

    @Test fun aBatchBeingJoinedCountsItsAreasAndNeverShowsZero() {
        val w = MapWait()
        val ui = w.update(all, states(18, 0, CellState.Installing), emptyMap(), null, null, 1_000)!!
        assertEquals("18 ready + the one being joined", 19, ui.regionsDone)
        val dl = w.update(all, states(18, 0, CellState.Downloaded), emptyMap(), null, null, 2_000)!!
        assertEquals(19, dl.regionsDone)
    }

    /** Chriss 2026-11-29 20:31: an area that could not be loaded is named, while the rest loads and at the end. */
    @Test fun aFailedAreaIsNamed() {
        val run = ui(done = 28).copy(failed = 1, route = true)
        assertEquals("28 of 44 map areas · 290 of 470 MB", run.window.count)
        assertEquals("1 map area could not be loaded", run.window.hint)
        assertEquals("2 map areas could not be loaded", run.copy(failed = 2).window.hint)
        assertNull("none failed: nothing", ui().window.hint)
        val end = ui(done = 44, kind = MapLoadUi.Kind.FAILED).copy(failed = 1)
        assertEquals("1 of 45 map areas could not be loaded", end.title)
        assertNull("the title says it", end.window.hint)
        assertEquals("all of them: the old words", "The map for this place could not be loaded", ui(done = 0, kind = MapLoadUi.Kind.FAILED).copy(failed = 45).title)
        assertEquals("one area: the old words", "The map for this place could not be loaded", ui(1, 0, kind = MapLoadUi.Kind.FAILED).copy(failed = 1).title)
    }

    /** Chriss 2026-11-29 20:31 („2“): on mobile data the window says so and leads to the setting. */
    @Test fun onMobileDataTheWindowLeadsToTheSetting() {
        val on = ui().copy(mobile = true)
        assertEquals("Loading over mobile data.", on.window.mobileLine)
        assertNull("on Wi-Fi: nothing", ui().window.mobileLine)
        for (k in listOf(MapLoadUi.Kind.WIFI, MapLoadUi.Kind.OFFLINE, MapLoadUi.Kind.FAILED)) assertNull("$k", ui(kind = k).copy(mobile = true).window.mobileLine)
        val flow = java.io.File("src/main/java/com/onpath/app/ui/MapDataFlow.kt").readText()
        assertTrue(flow.contains("mobile = !cells.unmetered()"))
        val host = java.io.File("src/main/java/com/onpath/app/ui/progress/PlanWait.kt").readText()
        assertTrue(host.contains("val onSetting = { vm.settingsSlice.openSettings(SettingsPage.OFFLINE_MAPS) }"))
        assertTrue("the window makes room for the settings page", host.contains("val blocked by rememberUpdatedState(vm.setup.setupOpen || vm.settingsSlice.showSettings)"))
    }
}
