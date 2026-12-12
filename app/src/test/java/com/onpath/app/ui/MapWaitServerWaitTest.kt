package com.onpath.app.ui

import com.onpath.app.cells.CellId
import com.onpath.app.cells.CellState
import com.onpath.app.ui.progress.WaitSign
import com.onpath.strings.*
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.time.Instant
import java.util.Locale
import java.util.TimeZone

/**
 * The doorman's reason a queued area waits (map-hosting.md §7f, 2026-12-05: `wait` hour / day / off + `retry_at`) reaches
 * the wait window's state ([MapLoadUi.serverWait], [MapLoadUi.retryAtMs]). Stage 2 (Chriss 2026-12-05 17:27–17:32): at
 * "hour" the known build window with the server's time; at "day" / "off" the paused window (grey bar) with his words –
 * the time of `retry_at` in the phone's local time („9:14 Uhr“).
 */
class MapWaitServerWaitTest {
    private val locale = Locale.getDefault()
    private val zone = TimeZone.getDefault()
    @Before fun germanInBerlin() { Locale.setDefault(Locale.GERMANY); TimeZone.setDefault(TimeZone.getTimeZone("Europe/Berlin")) }
    @After fun back() { Locale.setDefault(locale); TimeZone.setDefault(zone) }

    private val a = CellId(543, 361)
    private val b = CellId(544, 361)
    private val at = 1_796_548_442_000L

    @Test fun noLimitNoReason() {
        val u = MapWait().update(listOf(a), mapOf(a to CellState.Queued(1, 240)), emptyMap(), null, null, 0)!!
        assertNull(u.serverWait); assertNull(u.retryAtMs)
    }

    @Test fun theReasonAndItsTimeArePassedOn() {
        val u = MapWait().update(listOf(a), mapOf(a to CellState.Queued(1, null, "day", at)), emptyMap(), null, null, 0)!!
        assertEquals("day", u.serverWait); assertEquals(at, u.retryAtMs)
        assertEquals(MapLoadUi.Kind.PREPARING, u.kind) // the window as before
        val off = MapWait().update(listOf(a), mapOf(a to CellState.Queued(1, null, "off", null)), emptyMap(), null, null, 0)!!
        assertEquals("off", off.serverWait); assertNull(off.retryAtMs)
    }

    @Test fun severalAreasTheLongestHoldWins() {
        // off > day > hour; within one reason the latest time (the window waits for the last area)
        val u = MapWait().update(listOf(a, b), mapOf(a to CellState.Queued(1, 300, "hour", at), b to CellState.Queued(2, 900, "hour", at + 60_000)),
            emptyMap(), null, null, 0)!!
        assertEquals("hour", u.serverWait); assertEquals(at + 60_000, u.retryAtMs)
        val d = MapWait().update(listOf(a, b), mapOf(a to CellState.Queued(1, 300, "hour", at + 60_000), b to CellState.Queued(2, null, "day", at)),
            emptyMap(), null, null, 0)!!
        assertEquals("day", d.serverWait); assertEquals(at, d.retryAtMs)
    }

    @Test fun aReadyAreaHoldsNothing() {
        val u = MapWait().update(listOf(a, b), mapOf(a to CellState.Ready("v1"), b to CellState.Queued(1, 60)), emptyMap(), null, null, 0)!!
        assertNull(u.serverWait)
    }

    /** 2026-12-06 09:14:02 in Berlin (the doorman's example `retry_at`). */
    private val nineFourteen = Instant.parse("2026-12-06T08:14:02Z").toEpochMilli()

    /** wait=hour: the known build window „Detailkarten für diese Gegend“ with the server's time (eta_s) – no new text. */
    @Test fun hourShowsTheBuildWindowWithTheServersTime() {
        val u = MapWait().update(listOf(a), mapOf(a to CellState.Queued(1, 600, "hour", nineFourteen)), emptyMap(), null, null, 0)!!
        assertEquals("hour", u.serverWait)
        assertTrue("the build window", u.newBuild)
        assertFalse("not paused", u.paused || u.window.paused)
        assertNull(u.serverHold)
        assertEquals(MapLoadUi.BUILD_TITLE, u.window.title)
        assertEquals("OnPath ist kostenlos und Open Source, deshalb erstellen wir Karten erst bei Bedarf. Das dauert einmalig ein paar Minuten. Danach sind sie für alle sofort da, auch für dich beim nächsten Mal.", u.window.note)
        // the server's time only at the bar's right end (Chriss 2026-12-06, Fassung C)
        assertEquals(com.onpath.app.domain.TimeLeft.barLabel(u.secondsLeft!!), u.window.barLabel)
        assertTrue("at least the server's 10 minutes: ${u.window.barLabel}", com.onpath.app.domain.TimeLeft.minutes(u.secondsLeft!!) >= 10)
        assertNull(u.window.line)
    }

    /** wait=day: the paused window with his words, the time from retry_at in local time; the bar stands. */
    @Test fun dayPausesTheWindowWithTheLocalTime() {
        val w = MapWait()
        val u = w.update(listOf(a), mapOf(a to CellState.Queued(1, null, "day", nineFourteen)), emptyMap(), null, null, 0)!!
        val text = "Kartenserver hat sein Tageslimit erreicht – weiter ab 9:14 Uhr. Fertige Karten laden weiter."
        assertEquals(text, u.serverHold)
        assertTrue("paused: the grey bar", u.paused && u.window.paused)
        assertFalse("no build window", u.newBuild)
        assertEquals(text, u.window.line)
        assertEquals("Karte für deine Gegend", u.window.title)
        assertEquals("the map's sign, never offline", WaitSign.MAP, u.window.sign)
        assertNull("no time left", u.secondsLeft)
        val later = w.update(listOf(a), mapOf(a to CellState.Queued(1, null, "day", nineFourteen)), emptyMap(), null, null, 120_000)!!
        assertEquals("the bar stands while the server holds it", u.percent, later.percent)
        // retry_at on the next day (local): the window says the time only – „ab 9:14 Uhr“, no day (no invented words)
        val next = MapWait().update(listOf(a), mapOf(a to CellState.Queued(1, null, "day", nineFourteen + 86_400_000L)), emptyMap(), null, null, 0)!!
        assertEquals(text, next.window.line)
        // the English proposal (for the captain)
        Locale.setDefault(Locale.US)
        assertEquals("Map server reached its daily limit – resumes at 9:14. Finished maps keep loading.", u.window.line)
    }

    /** wait=off: the paused window with his words, no time. */
    @Test fun offPausesTheWindow() {
        val u = MapWait().update(listOf(a), mapOf(a to CellState.Queued(1, null, "off", null)), emptyMap(), null, null, 0)!!
        val text = "Neue Gebiete werden gerade nicht gebaut – fertige Karten laden weiter."
        assertEquals(text, u.serverHold)
        assertTrue(u.paused && u.window.paused)
        assertFalse(u.newBuild)
        assertEquals(text, u.window.line)
        assertNotNull(u.window.steps.firstOrNull())
        Locale.setDefault(Locale.US)
        assertEquals("New areas are not being built right now – finished maps keep loading.", u.window.line)
    }
}
