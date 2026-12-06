package com.onpath.app.ui

import com.onpath.app.domain.RoutesTab
import com.onpath.app.plansync.BrowserLink
import com.onpath.app.plansync.SyncProblem
import com.onpath.app.plansync.SyncState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Locale

/** The browser in Meine Touren → Geplant (Chriss 2026-11-30, V1): the offer, the quiet row, the amber reason. */
class BrowserRowUiTest {
    private val now = 1_761_150_000_000L
    private val ok = SyncState(paired = true, peer = "Chrome on Linux", lastOkMs = now - 3 * 60_000, sinceMs = now - 86_400_000, checkedMs = now - 3 * 60_000)

    private fun german(block: () -> Unit) {
        val before = Locale.getDefault()
        Locale.setDefault(Locale.GERMANY)
        try { block() } finally { Locale.setDefault(before) }
    }

    @Test fun notConnectedIsTheOffer() = german {
        val u = BrowserRowUi.of(SyncState(), now)
        assertEquals(BrowserRowUi(BrowserRowUi.Kind.OFFER, "Am Computer planen", "Browser verbinden"), u)
        // unpaired in the browser: pairing again, the same offer, no warning
        assertEquals(BrowserRowUi.Kind.OFFER, BrowserRowUi.of(ok.copy(browser = BrowserLink.UNPAIRED), now).kind)
    }

    @Test fun connectedSaysWhenItSynced() = german {
        assertEquals(BrowserRowUi(BrowserRowUi.Kind.CONNECTED, "Browser verbunden", "abgeglichen vor 3 min", BrowserRowUi.Sync.ON), BrowserRowUi.of(ok, now))
        assertEquals("no pass yet: no time made up", null, BrowserRowUi.of(ok.copy(lastOkMs = 0, checkedMs = 0), now).line)
        // offline is never a warning
        assertEquals(BrowserRowUi.Kind.CONNECTED, BrowserRowUi.of(ok.copy(problem = SyncProblem.Offline), now).kind)
        assertEquals("Geplante Touren gleichen sich nach der Tour ab", BrowserRowUi.of(ok.copy(afterTour = true), now).line)
    }

    /** Not seen yet: never „verbunden“. */
    @Test fun waitingForTheBrowserIsNotConnected() = german {
        val u = BrowserRowUi.of(ok.copy(browser = BrowserLink.WAITING), now)
        assertEquals(BrowserRowUi(BrowserRowUi.Kind.CONNECTED, "Browser-Verbindung", "Wartet auf den Browser …", BrowserRowUi.Sync.ON), u)
    }

    /** Field bug 2026-10-31: unpaired or waiting, a real problem still wins; a tour recording never says „verbunden“ while waiting. */
    @Test fun aRealProblemWinsAndWaitingStaysWaiting() = german {
        val full = SyncProblem.Refused(507, null)
        assertEquals(BrowserRowUi.Kind.PROBLEM, BrowserRowUi.of(ok.copy(browser = BrowserLink.UNPAIRED, problem = full), now).kind)
        assertEquals(BrowserRowUi.Kind.PROBLEM, BrowserRowUi.of(ok.copy(browser = BrowserLink.WAITING, problem = full), now).kind)
        assertEquals("Wartet auf den Browser …", BrowserRowUi.of(ok.copy(browser = BrowserLink.WAITING, afterTour = true), now).line)
    }

    /** The problems that made the amber dot on ☰ stand here in amber, each with its reason. */
    @Test fun everyProblemShowsItsReason() = german {
        val cases = mapOf(
            ok.copy(problem = SyncProblem.Refused(507, "full")) to "Browser-Abgleich ist voll",
            ok.copy(problem = SyncProblem.Refused(503, null)) to "Der Sync-Server lehnt die geplanten Touren ab",
            ok.copy(problem = SyncProblem.Storage) to "Sync-Dateien nicht gespeichert – Speicher voll?",
            SyncState(ended = true) to "Verbindung im Browser beendet",
            ok.copy(lastOkMs = now - 7 * 3_600_000, checkedMs = now) to "Seit über 6 Stunden nicht abgeglichen")
        for ((s, text) in cases) {
            val u = BrowserRowUi.of(s, now)
            assertEquals(text, BrowserRowUi.Kind.PROBLEM, u.kind)
            assertEquals(text, u.line)
        }
    }

    /**
     * The ⟳ beside › (Chriss 2026-12-06, „Ja, so, vor dem Release“): there when paired, on – also during a tour (the half
     * pass) –, grey while offline or while the server asked for quiet; the row's text stays as it is then. The pass done:
     * „abgeglichen gerade eben“.
     */
    @Test fun theSyncButtonIsOnWhenPairedGreyOfflineOrQuietAndOnDuringATour() = german {
        assertEquals("not paired: no ⟳", BrowserRowUi.Sync.NONE, BrowserRowUi.of(SyncState(), now).sync)
        assertEquals("ended in the browser: no ⟳", BrowserRowUi.Sync.NONE, BrowserRowUi.of(SyncState(ended = true), now).sync)
        assertEquals(BrowserRowUi.Sync.ON, BrowserRowUi.of(ok, now).sync)
        val offline = BrowserRowUi.of(ok.copy(problem = SyncProblem.Offline), now)
        assertEquals(BrowserRowUi.Sync.OFFLINE, offline.sync)
        assertEquals("offline: the text stays", "abgeglichen vor 3 min", offline.line)
        val quiet = BrowserRowUi.of(ok, now, quiet = true)
        assertEquals(BrowserRowUi.Sync.QUIET, quiet.sync)
        assertEquals("abgeglichen vor 3 min", quiet.line)
        val tour = BrowserRowUi.of(ok.copy(afterTour = true), now)
        assertEquals("during a tour: on", BrowserRowUi.Sync.ON, tour.sync)
        assertEquals("Geplante Touren gleichen sich nach der Tour ab", tour.line)
        assertEquals("a real problem: the ⟳ can try again", BrowserRowUi.Sync.ON, BrowserRowUi.of(ok.copy(problem = SyncProblem.Storage), now).sync)
        assertEquals("abgeglichen gerade eben", BrowserRowUi.of(ok.copy(lastOkMs = now), now).line)
    }

    /** Changes of the phone not in the mailbox yet: the line counts them (one / more); none – the line as before. */
    @Test fun unsentChangesAreCounted() = german {
        assertEquals("1 Änderung noch nicht im Browser", BrowserRowUi.of(ok.copy(unsent = 1), now).line)
        assertEquals("3 Änderungen noch nicht im Browser", BrowserRowUi.of(ok.copy(unsent = 3), now).line)
        assertEquals("offline with changes: counted, ⟳ grey", BrowserRowUi(BrowserRowUi.Kind.CONNECTED, "Browser verbunden",
            "2 Änderungen noch nicht im Browser", BrowserRowUi.Sync.OFFLINE), BrowserRowUi.of(ok.copy(unsent = 2, problem = SyncProblem.Offline), now))
        assertEquals("abgeglichen vor 3 min", BrowserRowUi.of(ok.copy(unsent = 0), now).line)
        assertEquals("during a tour the tour's line stays", "Geplante Touren gleichen sich nach der Tour ab",
            BrowserRowUi.of(ok.copy(unsent = 2, afterTour = true), now).line)
    }

    @Test fun unsentInEnglish() {
        val before = Locale.getDefault()
        Locale.setDefault(Locale.UK)
        try {
            assertEquals("1 change not in the browser yet", BrowserRowUi.of(ok.copy(unsent = 1), now).line)
            assertEquals("4 changes not in the browser yet", BrowserRowUi.of(ok.copy(unsent = 4), now).line)
        } finally { Locale.setDefault(before) }
    }

    /** Import and sync only bring planned tours: on Gemacht there is nothing of the browser. */
    @Test fun onlyInPlanned() {
        assertTrue(BrowserRowUi.shows(RoutesTab.PLANNED))
        assertFalse(BrowserRowUi.shows(RoutesTab.DONE))
    }
}

/** A done tour's date on its card: the year only when it is another one. */
class RouteRowDateTest {
    private val utc = java.util.TimeZone.getTimeZone("UTC")
    private fun inGerman(block: () -> Unit) { val b = Locale.getDefault(); Locale.setDefault(Locale.GERMANY); try { block() } finally { Locale.setDefault(b) } }

    @Test fun theYearOnlyWhenItIsAnother() = inGerman {
        val t = 1_760_200_000_000L // 11 Oct 2025
        assertEquals("11. Okt.", RouteRowDate.text(t, 1_761_150_000_000L, utc))
        assertEquals("11. Okt. 2025", RouteRowDate.text(t, 1_790_000_000_000L, utc))
        assertEquals("no time stored", null, RouteRowDate.text(0L, t, utc))
    }
}
