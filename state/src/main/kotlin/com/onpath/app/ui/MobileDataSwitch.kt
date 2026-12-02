package com.onpath.app.ui

/**
 * „Karten auch über Mobilfunk laden“ (Settings → Offline maps, Chriss 2026-11-29): the switch shows the opposite of the
 * stored „only on Wi-Fi“ (`AppSettings.mapsWifiOnly`) – the stored value and its meaning stay. Pure, unit-tested.
 */
object MobileDataSwitch {
    fun shown(wifiOnly: Boolean): Boolean = !wifiOnly
    fun stored(onMobile: Boolean): Boolean = !onMobile
}
