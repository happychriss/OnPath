package com.onpath.app.ui

import androidx.compose.runtime.CompositionLocalProvider
import app.cash.paparazzi.DeviceConfig
import app.cash.paparazzi.Paparazzi
import com.onpath.app.data.Tour
import com.onpath.app.domain.RoutesTab
import com.onpath.app.plansync.SyncProblem
import com.onpath.app.plansync.SyncState
import com.onpath.app.routing.GeoPoint
import com.onpath.strings.*
import org.junit.After
import org.junit.Before
import org.junit.Rule
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.semantics.getOrNull
import org.junit.Test
import java.util.Locale

/** Meine Touren with the browser row (Chriss 2026-11-30, V1): offered, connected, a problem, empty, Gemacht without it. */
abstract class BrowserRowShots(private val locale: Locale, fontScale: Float) {
    @get:Rule val paparazzi = Paparazzi(deviceConfig = DeviceConfig.PIXEL_8.copy(fontScale = fontScale), showSystemUi = false)
    private val before = Locale.getDefault()
    private val zone = java.util.TimeZone.getDefault()
    @Before fun lang() { Locale.setDefault(locale); java.util.TimeZone.setDefault(java.util.TimeZone.getTimeZone("UTC")) }
    @After fun back() { Locale.setDefault(before); java.util.TimeZone.setDefault(zone) }

    private val now = 1_761_150_000_000L
    private val on = SyncState(paired = true, peer = "Chrome on Linux", lastOkMs = now - 3 * 60_000, sinceMs = now - 86_400_000, checkedMs = now - 3 * 60_000)
    private val tours: List<Tour> = (0..2).flatMap { k -> routesFixtureTours.map { it.copy(id = it.id + 100 * k, uuid = "u-$k-${it.id}", favourite = k == 1) } }

    private fun shot(s: SyncState, list: List<Tour> = tours, tab: RoutesTab = RoutesTab.PLANNED, fav: Boolean = false, pulling: Boolean = false) = paparazzi.snapshot {
        list.forEach { t -> RouteLineCache.put(t, listOf((0..80).map { i -> val a = i / 80.0 * 1.7 * Math.PI; val r = 1 + 0.25 * Math.sin(3 * a + t.id)
            GeoPoint(46.67 + 0.012 * r * Math.sin(a), 11.16 + 0.016 * r * Math.cos(a)) })) }
        OnPathTheme {
            CompositionLocalProvider(LocalBrowserEntry provides BrowserEntry(s, now) {}, LocalRestoreRow provides RestoreRow.of(true, {}, {})) {
                RoutesScreen(list, {}, {}, {}, {}, {}, liveNowMs = now, initialTab = tab, recentId = list.firstOrNull()?.id ?: -1L, initialFavouritesOnly = fav,
                    initialActivity = if (fav) com.onpath.app.routing.Activity.HIKE else null, pulling = pulling)
            }
        }
    }
    /** The seconds between „Verbunden“ and the first tour (Chriss 2026-11-30 21:15): one ring in the browser row in place of › (captain 2026-12-02, A) – it covers nothing; never „Noch keine Pläne“. */
    private fun justPaired(s: SyncState, list: List<Tour>) = paparazzi.snapshot {
        OnPathTheme {
            CompositionLocalProvider(LocalBrowserEntry provides BrowserEntry(s, now) {}) {
                RoutesScreen(list, {}, {}, {}, {}, {}, liveNowMs = now, note = Notice(Txt.s(Res.string.sync_paired_plan), NoticeKind.INFO), onPull = {}, pulling = true)
            }
        }
    }
    @Test fun justPairedWaiting() = justPaired(on.copy(browser = com.onpath.app.plansync.BrowserLink.WAITING, lastOkMs = 0, sinceMs = now), emptyList())
    @Test fun justPairedWithTours() = justPaired(on, tours.take(2))
    /** Just paired, the tours on their way (captain 2026-12-03, variant B): the ring stays, the row says „Geplante Touren werden geladen …“ until they are here. */
    @Test fun justPairedPlansComing() = paparazzi.snapshot {
        OnPathTheme {
            CompositionLocalProvider(LocalBrowserEntry provides BrowserEntry(on.copy(lastOkMs = now), now, arriving = true) {}) {
                RoutesScreen(emptyList(), {}, {}, {}, {}, {}, liveNowMs = now, note = Notice(Txt.s(Res.string.sync_paired_plan), NoticeKind.INFO), onPull = {}, pulling = true)
            }
        }
    }
    /** Tours there, but the filter hides all of them and nothing is under Zuletzt (device test 2026-11-30): the row stays. */
    @Test fun filteredToNothing() = paparazzi.snapshot {
        OnPathTheme {
            CompositionLocalProvider(LocalBrowserEntry provides BrowserEntry(SyncState(), now) {}) {
                RoutesScreen(tours, {}, {}, {}, {}, {}, liveNowMs = now, initialActivity = com.onpath.app.routing.Activity.EBIKE)
            }
        }
    }
    @Test fun offer() = shot(SyncState())
    @Test fun connected() = shot(on)
    @Test fun problem() = shot(on.copy(problem = SyncProblem.Refused(507, "full")))
    @Test fun emptyOffer() = shot(SyncState(), emptyList())
    /**
     * No tour saved yet, a plan open on the map (emulator 2026-12-12, in 0.18.20): the row stood twice – over the list and as
     * its first row. Counted on the composed screen, not only looked at.
     */
    @Test fun planOpenNoTours() {
        var root: androidx.compose.ui.node.RootForTest? = null
        var seen = 0
        paparazzi.snapshot {
            root = androidx.compose.ui.platform.LocalView.current as? androidx.compose.ui.node.RootForTest
            OnPathTheme {
                CompositionLocalProvider(LocalBrowserEntry provides BrowserEntry(SyncState(), now) {}) {
                    androidx.compose.foundation.layout.Box(androidx.compose.ui.Modifier.drawWithContent {
                        drawContent()
                        seen = texts(root!!.semanticsOwner.unmergedRootSemanticsNode).count { it == Txt.s(Res.string.routes_browser_plan) }
                    }) {
                        RoutesScreen(emptyList(), {}, {}, {}, {}, {}, liveNowMs = now,
                            live = com.onpath.app.domain.plan.LivePlan(null, 2, 4_600.0, 611.0, 8_100.0, -1L, emptyList(), unsaved = true))
                    }
                }
            }
        }
        org.junit.Assert.assertEquals("browser rows on the page", 1, seen)
    }
    private fun texts(n: androidx.compose.ui.semantics.SemanticsNode): List<String> =
        n.config.getOrNull(androidx.compose.ui.semantics.SemanticsProperties.Text).orEmpty().map { it.text } + n.children.flatMap { texts(it) }
    @Test fun done() = shot(on, tab = RoutesTab.DONE)
    @Test fun filtered() = shot(on, fav = true)
    // the ⟳ beside › (Chriss 2026-12-06): running (its ring), done, grey offline, on during a tour, changes not sent yet
    @Test fun syncRunning() = shot(on, pulling = true)
    @Test fun syncDone() = shot(on.copy(lastOkMs = now))
    @Test fun syncOffline() = shot(on.copy(problem = SyncProblem.Offline))
    @Test fun syncDuringTour() = shot(on.copy(afterTour = true))
    @Test fun syncUnsent() = shot(on.copy(unsent = 2))
}

class BrowserRowGermanTest : BrowserRowShots(Locale.GERMANY, 1f)
class BrowserRowGermanLargeFontTest : BrowserRowShots(Locale.GERMANY, 1.3f)
class BrowserRowEnglishTest : BrowserRowShots(Locale.UK, 1f)
