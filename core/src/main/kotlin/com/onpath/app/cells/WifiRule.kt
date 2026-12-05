package com.onpath.app.cells

/**
 * „Karten nur im WLAN“ while an area already loads (F-OFF-03, flow 7 – captain 2026-12-05): the Wi-Fi may go, or the user turn the
 * setting on, after [MapCells]' worker chose the area. [MapCells] asks [allows] before every file and every 256 KB of one
 * (HttpDownload's progress) and stops with [NoWifi] like a broken connection: the area waits for Wi-Fi, its part files stay and
 * are resumed (Range) on Wi-Fi. At most the rest of the 256 KB step in flight (plus one 128 KB read) still comes over mobile data.
 */
object WifiRule {
    /** Loading may go on: the setting is off, the user said „über mobile Daten laden“ for it, or the network is unmetered. */
    fun allows(wifiOnly: Boolean, approvedMobile: Boolean, unmetered: () -> Boolean): Boolean = !wifiOnly || approvedMobile || unmetered()

    /** The download stops: no Wi-Fi any more under „Karten nur im WLAN“. */
    class NoWifi : RuntimeException("Wi-Fi gone – „Karten nur im WLAN“")
}
