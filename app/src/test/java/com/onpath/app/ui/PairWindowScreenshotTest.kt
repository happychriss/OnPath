package com.onpath.app.ui

import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.boundsInRoot
import app.cash.paparazzi.DeviceConfig
import app.cash.paparazzi.Paparazzi
import com.onpath.app.data.AppSettings
import com.onpath.app.data.DataFiles
import com.onpath.strings.*
import org.junit.After
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import java.util.Locale

/**
 * The pairing window „Mit Browser verbinden“ (owner 2026-11-28 10:54, F-PLAN-28) and its card on the Settings list on a Pixel 8 (1080 × 2400, 420 dpi): not
 * paired, a scanned code's check digits, paired. Every pairing path lands here, so its one action must be on the first
 * screen: „Kamera öffnen“ / „Verbinden“ is asserted to lie inside the screen – at the normal font and the large ones.
 */
abstract class PairWindowShots(private val locale: Locale, fontScale: Float, device: DeviceConfig = DeviceConfig.PIXEL_8) {
    @get:Rule
    val paparazzi = Paparazzi(deviceConfig = device.copy(fontScale = fontScale), showSystemUi = false)

    private val before = Locale.getDefault()
    private val zone = java.util.TimeZone.getDefault()
    @Before fun lang() { Locale.setDefault(locale); java.util.TimeZone.setDefault(java.util.TimeZone.getTimeZone("UTC")) }
    @After fun back() { Locale.setDefault(before); java.util.TimeZone.setDefault(zone) }

    private val now = 1_761_150_000_000L // 22 Oct 2025, 16:20 UTC

    /**
     * The window as the app draws it: Settings at [SettingsPage.SYNC] (with a backup – it must not show here); the
     * browser part – with its one action at its end ([action], for the message) – lies wholly on the first screen.
     */
    private fun window(sync: SyncUi, action: () -> String) {
        val label = action()
        var content: Rect? = null
        var screen: Rect? = null
        paparazzi.snapshot {
            CompositionLocalProvider(LocalPairWindowPlaced provides { content = it }) {
                Box(Modifier.fillMaxSize().onGloballyPositioned { screen = it.boundsInRoot() }) {
                    OnPathTheme {
                        SettingsScreen(AppSettings(), {}, listOf(DataFiles.Check("base.pmtiles", true, "Base map")), "/x", "0.18.11", {},
                            page = SettingsPage.SYNC, sync = sync, now = now,
                            backup = BackupUi("Documents/OnPath", now - 3 * 3_600_000, 28, null, custom = false))
                    }
                }
            }
        }
        val c = content
        assertNotNull("the browser part is drawn", c)
        assertTrue("the browser part with „$label“ lies on the first screen ($c in $screen)", c!!.bottom <= screen!!.bottom && c.top >= 0f)
    }

    /** The Settings list with the browser's card on top (owner 2026-11-28, P1): its status, then „Sicherung“ as a topic. */
    private fun list(sync: SyncUi) = paparazzi.snapshot {
        OnPathTheme {
            SettingsScreen(AppSettings(), {}, listOf(DataFiles.Check("base.pmtiles", true, "Base map")), "/x", "0.18.11", {},
                sync = sync, now = now, update = AppViewModel.UpdateState.UpToDate, diagnostics = true,
                backup = BackupUi("Documents/OnPath", now - 3 * 3_600_000, 28, null, custom = false))
        }
    }

    @Test fun listNotPaired() = list(SyncUi())
    @Test fun listPaired() = list(SyncUi(paired = true, peer = "Chrome on Linux", lastOkMs = now - 60_000, sinceMs = now - 3 * 86_400_000L))

    /** Not paired (owner 2026-12-06 13:12): three steps, Kamera öffnen under step 3, „Deine Daten gehören dir“ below. */
    @Test fun notPaired() = window(SyncUi()) { Txt.s(Res.string.sync_open_camera) }
    /** Unpaired in the browser: the grey line, the same three steps, Trennen. */
    @Test fun unpairedInBrowser() = window(SyncUi(paired = true, browser = com.onpath.app.plansync.BrowserLink.UNPAIRED)) {
        Txt.s(Res.string.sync_unpair)
    }
    @Test fun askCheck() = window(SyncUi(askCheck = "395 514")) { Txt.s(Res.string.sync_pair) }
    @Test fun paired() = window(SyncUi(paired = true, peer = "Chrome on Linux", lastOkMs = now - 60_000, sinceMs = now - 3 * 86_400_000L)) {
        Txt.s(Res.string.sync_unpair)
    }
}

class PairWindowGermanTest : PairWindowShots(Locale.GERMANY, 1.0f)
class PairWindowGermanLargeFontTest : PairWindowShots(Locale.GERMANY, 1.3f)
class PairWindowGermanLargestFontTest : PairWindowShots(Locale.GERMANY, 2.0f)
class PairWindowEnglishTest : PairWindowShots(Locale.UK, 1.0f)
class PairWindowEnglishLargeFontTest : PairWindowShots(Locale.UK, 1.3f)
/** A small phone: 360 × 640 dp (945 × 1680 px at 420 dpi) at the large font – the steps and the info box still on the first screen. */
class PairWindowGermanSmallTest : PairWindowShots(Locale.GERMANY, 1.3f, DeviceConfig.PIXEL_8.copy(screenWidth = 945, screenHeight = 1680))
class PairWindowEnglishSmallTest : PairWindowShots(Locale.UK, 1.3f, DeviceConfig.PIXEL_8.copy(screenWidth = 945, screenHeight = 1680))
