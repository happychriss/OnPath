package com.onpath.app.ui

import com.onpath.app.data.AppSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * „Karten auch über Mobilfunk laden“ (Chriss 2026-11-29 12:23 / 12:29, no double negation, no line below): the switch shows
 * the opposite of the stored [AppSettings.mapsWifiOnly]. What is stored, and its name, stay – so an update changes nothing
 * for anyone, in either position, and there is nothing to convert.
 */
class MobileDataSwitchTest {
    private fun de(f: String) = File("../strings/src/commonMain/composeResources/values-de/$f").readText()
    private fun en(f: String) = File("../strings/src/commonMain/composeResources/values/$f").readText()

    @Test fun theSwitchIsOnWhenMapsLoadOnMobileToo() {
        val s = File("src/main/java/com/onpath/app/ui/OfflineMapsSection.kt").readText()
        assertTrue(s.contains("toggleable(value = MobileDataSwitch.shown(ui.wifiOnly), role = Role.Switch, onValueChange = { cb.onWifiOnly(MobileDataSwitch.stored(it)) })"))
        assertTrue(s.contains("SettingsSwitch(MobileDataSwitch.shown(ui.wifiOnly))"))
        assertFalse("no line below the title", s.contains("maps_wifi_only_on") || s.contains("maps_wifi_only_off"))
    }

    @Test fun bothStoredPositionsKeepTheirMeaningAcrossTheUpdate() {
        // as stored by 0.18.13: false (not set, the default) = loads on mobile, true = only Wi-Fi
        assertFalse("the shipped state stays: mobile on", AppSettings().mapsWifiOnly)
        for (wifiOnly in listOf(false, true)) {
            assertEquals(!wifiOnly, MobileDataSwitch.shown(wifiOnly))
            assertEquals("flipping it there and back changes nothing", wifiOnly, MobileDataSwitch.stored(MobileDataSwitch.shown(wifiOnly)))
        }
        val p = File("src/main/java/com/onpath/app/data/Prefs.kt").readText()
        assertTrue(p.contains("mapsWifiOnly = sp.getBoolean(\"mapsWifiOnly\", false)") && p.contains(".putBoolean(\"mapsWifiOnly\", v.mapsWifiOnly)"))
    }

    @Test fun theWordsAreTheOwners() {
        assertTrue(de("strings_maps.xml").contains("<string name=\"maps_on_mobile\">Karten auch über Mobilfunk laden</string>"))
        assertTrue(de("strings_maps.xml").contains("<string name=\"maps_wifi_text\">Die Karte wird geladen, sobald du im WLAN bist.</string>"))
        assertTrue(de("strings_maps.xml").contains("<string name=\"maps_load_on_mobile\">Jetzt über Mobilfunk laden</string>"))
        val all = listOf(de("strings_maps.xml"), de("strings_messages.xml")).joinToString()
        assertFalse("one word for it: Mobilfunk", all.contains("mobile Daten", ignoreCase = true))
        assertFalse(all.contains("Karten nur über WLAN laden"))
        assertFalse(listOf(en("strings_maps.xml"), en("strings_messages.xml")).joinToString().contains("only on Wi-Fi"))
    }
}
