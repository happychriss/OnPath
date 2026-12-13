package com.onpath.app.plansync

import com.onpath.app.plansync.SyncPoll.Shown as S
import com.onpath.app.sync.SyncRound
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Core feature C16, sync while the app stays open (owner 2026-10-30, "like WhatsApp Web"): every 15 s (owner 2026-11-13:
 * "a minute is blöd") while
 * the app is on screen, paired, no tour runs and My routes / Browser sync is shown, every 30 s on the other screens (Chriss 2026-12-13); back-off when the server is
 * not reached, reset on success.
 */
class SyncPollTest {
    private val min = 60_000L
    private val base = 15_000L

    @Test fun pollsEvery15sAndStaysFarUnderTheHostLimit() {
        assertEquals(15_000L, SyncPoll.BASE_MS)
        assertEquals("back-off ceiling unchanged", 10 * min, SyncPoll.MAX_MS)
        // a pass is about two requests: 8 a minute per phone, the host allows 300 a minute per IP
        assertTrue(2 * min / SyncPoll.BASE_MS <= 8)
    }

    @Test fun pullToRefreshStartsAPassOnlyWhenItCan() {
        assertTrue(SyncPoll.pullStarts(paired = true, quiet = false))
        assertFalse("not paired: no gesture, no server", SyncPoll.pullStarts(paired = false, quiet = false))
        assertFalse("the server asked for quiet: its back-off wins, the spinner stops", SyncPoll.pullStarts(paired = true, quiet = true))
    }

    /** Chriss 2026-12-13: what was saved in the browser comes on every screen of the open app, not only in My routes. */
    @Test fun howOftenPerScreenNeverInTheBackgroundAndDuringATourOnlyWhereToursAreShown() {
        fun every(visible: Boolean = true, paired: Boolean = true, recording: Boolean = false, routesScreen: Boolean = false) =
            SyncPoll.everyMs(visible, paired, recording, routesScreen)
        assertEquals("My routes / Browser sync", 15_000L, every(routesScreen = true))
        assertEquals("the Plan map and every other screen", 30_000L, every())
        for (routes in listOf(true, false)) {
            assertEquals("app in the background: nothing", 0L, every(visible = false, routesScreen = routes))
            assertEquals("not paired: never contacts the server", 0L, every(paired = false, routesScreen = routes))
        }
        // Chriss 2026-12-13: „solange meine Touren geöffnet ist, kann es ja ruhig … checken“ – during a tour too, nowhere else
        assertEquals("a tour records, My routes is open", 15_000L, every(recording = true, routesScreen = true))
        assertEquals("a tour records, any other screen: nothing (battery)", 0L, every(recording = true))
        assertEquals("a tour records, the phone in the pocket: nothing", 0L, every(visible = false, recording = true, routesScreen = true))
    }

    /** The last pass counts on every screen; the back-off doubles the screen's own interval, the same ceiling. */
    @Test fun thePlanMapCountsFromTheLastPassAndBacksOffToo() {
        val p = SyncPoll()
        p.passEnded(1_000_000, ok = true)
        assertEquals(30_000L, p.waitMs(1_000_000, SyncPoll.OTHER_MS))
        assertEquals(10_000L, p.waitMs(1_020_000, SyncPoll.OTHER_MS))
        assertEquals("My routes opened meanwhile", 0L, p.waitMs(1_020_000))
        p.passEnded(1_030_000, ok = false)
        assertEquals(min, p.waitMs(1_030_000, SyncPoll.OTHER_MS))
        repeat(9) { p.passEnded(1_030_000, ok = false) }
        assertEquals(10 * min, p.waitMs(1_030_000, SyncPoll.OTHER_MS))
    }

    @Test fun routesScreens() {
        assertTrue("My routes", SyncPoll.routesScreen(routesOpen = true, settingsOpen = false, syncPage = false))
        assertTrue("Settings → Browser sync", SyncPoll.routesScreen(routesOpen = false, settingsOpen = true, syncPage = true))
        assertFalse("the Plan map: the slower poll",
            SyncPoll.routesScreen(routesOpen = false, settingsOpen = false, syncPage = false))
        assertFalse("another Settings page", SyncPoll.routesScreen(routesOpen = false, settingsOpen = true, syncPage = false))
        assertFalse("another Settings page over My routes", SyncPoll.routesScreen(routesOpen = true, settingsOpen = true, syncPage = false))
    }

    @Test fun every15sAfterTheLastPass() {
        val p = SyncPoll()
        assertEquals("nothing ran yet: due at once", 0L, p.waitMs(1_000_000))
        p.requested(1_000_000)
        assertEquals(base, p.waitMs(1_000_000))
        p.passEnded(1_002_000, ok = true) // the pass took 2 s
        assertEquals(base, p.waitMs(1_002_000))
        assertEquals(5_000L, p.waitMs(1_012_000))
        assertEquals(0L, p.waitMs(1_017_000))
        assertEquals(0L, p.waitMs(9_000_000))
        // another trigger (a saved route, back in the app) counts too: the next poll 15 s after it
        p.passEnded(9_000_000, ok = true)
        assertEquals(base, p.waitMs(9_000_000))
    }

    @Test fun backOffDoublesUpToTenMinutesAndSuccessResets() {
        val p = SyncPoll()
        var t = 0L
        val seen = mutableListOf<Long>()
        repeat(6) { t += 1_000; p.passEnded(t, ok = false); seen += p.intervalMs() }
        assertEquals(listOf(30_000L, min, 2 * min, 4 * min, 8 * min, 10 * min), seen)
        assertEquals(10 * min, p.waitMs(t))
        p.passEnded(t, ok = true)
        assertEquals(base, p.intervalMs())
        assertEquals(base, p.waitMs(t))
    }

    @Test fun aPassThatDidNotRunChangesNothing() {
        val p = SyncPoll()
        p.passEnded(100_000, ok = false)
        p.passEnded(500_000, ok = null) // not paired / during a tour: no answer from the server either way
        assertEquals(2 * base, p.intervalMs())
        assertEquals(2 * base - 10_000, p.waitMs(110_000))
    }

    @Test fun whatAReportMeans() {
        fun rep(o: SyncRound.Outcome?, error: Boolean = false) =
            SyncReport(manual = false, result = if (o == null && !error) null else SyncPassResult(o), error = error)
        assertEquals(true, SyncPoll.ok(rep(SyncRound.Outcome.Done(0, 0, 0))))
        assertEquals(true, SyncPoll.ok(rep(SyncRound.Outcome.Ended)))
        assertEquals(false, SyncPoll.ok(rep(SyncRound.Outcome.Offline)))
        assertEquals(false, SyncPoll.ok(rep(SyncRound.Outcome.Refused(503, null))))
        assertEquals(false, SyncPoll.ok(SyncReport(manual = false, result = null, error = true)))
        assertNull(SyncPoll.ok(rep(null)))
    }

    @Test fun myRoutesOrBrowserSyncOpenedPullsRightAway() {
        fun shown(visible: Boolean = true, routes: Boolean = false, planned: Boolean = true, settings: Boolean = false, sync: Boolean = false) =
            SyncPoll.shown(visible, routes, planned, settings, sync)
        assertEquals(S.ROUTES_PLANNED, shown(routes = true))
        assertEquals(S.ROUTES_DONE, shown(routes = true, planned = false))
        assertEquals(S.SYNC_PAGE, shown(settings = true, sync = true))
        assertEquals("Settings over My routes", S.OTHER, shown(routes = true, settings = true))
        assertEquals("app not on screen", S.OTHER, shown(visible = false, routes = true))
        assertEquals("map / Navigate", S.OTHER, shown())

        assertEquals("my routes opened", SyncPoll.opened(S.OTHER, S.ROUTES_PLANNED))
        assertEquals("opened on the Done tab", "my routes opened", SyncPoll.opened(S.OTHER, S.ROUTES_DONE))
        assertEquals("planned tab", SyncPoll.opened(S.ROUTES_DONE, S.ROUTES_PLANNED))
        assertEquals("browser sync opened", SyncPoll.opened(S.OTHER, S.SYNC_PAGE))
        assertEquals("Settings → Browser sync over My routes", "browser sync opened", SyncPoll.opened(S.ROUTES_PLANNED, S.SYNC_PAGE))
        assertEquals("back from Settings to My routes", "my routes opened", SyncPoll.opened(S.SYNC_PAGE, S.ROUTES_PLANNED))
        assertNull("Planned → Done", SyncPoll.opened(S.ROUTES_PLANNED, S.ROUTES_DONE))
        assertNull("left", SyncPoll.opened(S.ROUTES_PLANNED, S.OTHER))
        assertNull("left", SyncPoll.opened(S.SYNC_PAGE, S.OTHER))
        assertNull("no change", SyncPoll.opened(S.ROUTES_PLANNED, S.ROUTES_PLANNED))
    }

    @Test fun passOnOpenIsDebounced() {
        val p = SyncPoll()
        assertTrue("nothing ran yet", p.openDue(1_000, paired = true, busy = false))
        assertFalse("not paired", p.openDue(1_000, paired = false, busy = false))
        assertFalse("a pass runs or waits", p.openDue(1_000, paired = true, busy = true))
        p.requested(100_000) // e.g. the pass on open itself
        assertFalse("asked for 5 s ago", p.openDue(105_000, paired = true, busy = false))
        p.passEnded(102_000, ok = true)
        assertFalse("ended 9 s ago", p.openDue(111_000, paired = true, busy = false))
        assertTrue("ended 10 s ago", p.openDue(112_000, paired = true, busy = false))
        p.passEnded(200_000, ok = false) // offline: the open still tries again after 10 s
        assertTrue(p.openDue(210_000, paired = true, busy = false))
        // the pass on open counts for the poll: the next one 15 s later
        p.passEnded(300_000, ok = true)
        p.requested(400_000)
        assertEquals(base, p.waitMs(400_000))
    }
}
