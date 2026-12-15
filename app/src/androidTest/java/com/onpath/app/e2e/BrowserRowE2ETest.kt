package com.onpath.app.e2e

import androidx.test.uiautomator.By
import com.onpath.app.ui.SettingsPage
import com.onpath.strings.Res
import com.onpath.strings.Txt
import com.onpath.strings.common_back
import com.onpath.strings.routes_browser_connect
import com.onpath.strings.routes_browser_plan
import com.onpath.strings.routes_tab_done
import com.onpath.strings.routes_tab_planned
import com.onpath.strings.sync_menu_pair
import com.onpath.strings.sync_open_camera
import org.junit.Before
import org.junit.Test

/**
 * The browser in Meine Touren (Chriss 2026-11-30, V1): not connected the card in Geplant, a tap opens the pairing window,
 * back leads to Meine Touren again; nothing of it in Gemacht.
 */
@org.junit.runner.RunWith(androidx.test.ext.junit.runners.AndroidJUnit4::class)
class BrowserRowE2ETest : E2EBase() {
    private fun <T> read(f: (com.onpath.app.ui.AppViewModel) -> T): T {
        var r: T? = null
        scenario.onActivity { r = f(vm(it)) }
        @Suppress("UNCHECKED_CAST") return r as T
    }

    @Before fun setUp() = launch()

    @Test fun theCardOpensThePairingWindowAndBackLeadsToMeineTouren() {
        // the card at the top of the Settings list opens the same window, ← leads back to the list
        scenario.onActivity { vm(it).settingsSlice.openSettings(null) }
        soft("the Settings list shows the pair card") { waitUntil("the card in the Settings list", 8_000) { device.findObject(By.text(Txt.s(Res.string.sync_menu_pair))) != null }; true }
        soft("the card opens the pair window (own page, camera button)") {
            device.findObject(By.text(Txt.s(Res.string.sync_menu_pair)))!!.click()
            waitUntil("the pair page from the list", 8_000) { read { it.settingsSlice.settingsPage == SettingsPage.SYNC } && device.findObject(By.text(Txt.s(Res.string.sync_open_camera))) != null }; true
        }
        soft("← on the pair page leads back to the Settings list, not out of Settings") {
            device.findObject(By.desc(Txt.s(Res.string.common_back)))!!.click()
            waitUntil("the Settings list again", 8_000) { read { it.settingsSlice.showSettings && it.settingsSlice.settingsPage == null } }; true
        }
        scenario.onActivity { vm(it).settingsSlice.showSettings = false; vm(it).settingsSlice.settingsPage = null }
        // a pairing link that cannot be read (cut off, a newer version) lands in the same window, with the error said
        scenario.onActivity { vm(it).links.receive(com.onpath.app.routing.PlanLinks.Found.BrokenPairing, "camera") }
        soft("a pairing link that cannot be read opens the pair window") {
            waitUntil("the pair window after a broken link", 8_000) { read { it.settingsSlice.showSettings && it.settingsSlice.settingsPage == SettingsPage.SYNC } }; true
        }
        scenario.onActivity { vm(it).settingsSlice.showSettings = false; vm(it).settingsSlice.settingsPage = null }
        scenario.onActivity { vm(it).routesGo.openRoutes() }
        val card = Txt.s(Res.string.routes_browser_plan)
        waitUntil("the card in Geplant", 5_000) { device.findObject(By.text(card)) != null && device.findObject(By.text(Txt.s(Res.string.routes_browser_connect))) != null }
        device.findObject(By.text(card)).click()
        waitUntil("the pairing window", 5_000) { device.findObject(By.text(Txt.s(Res.string.sync_open_camera))) != null }
        waitUntil("its own page") { read { it.settingsSlice.showSettings && it.settingsSlice.settingsPage == SettingsPage.SYNC } }
        device.pressBack()
        waitUntil("back in Meine Touren") { read { !it.settingsSlice.showSettings && it.routes.open } }
        waitUntil("the card again", 5_000) { device.findObject(By.text(card)) != null }
        device.findObject(By.textStartsWith(Txt.s(Res.string.routes_tab_done)))!!.click()
        waitUntil("nothing of the browser in Gemacht", 5_000) { device.findObject(By.text(card)) == null }
        device.findObject(By.textStartsWith(Txt.s(Res.string.routes_tab_planned)))!!.click()
        waitUntil("the card in Geplant again", 5_000) { device.findObject(By.text(card)) != null }
        shot("browser-row")
        assertSeen()
    }
}
