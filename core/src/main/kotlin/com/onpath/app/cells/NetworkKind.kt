package com.onpath.app.cells

/**
 * What the phone says about one network, and whether it loads without asking – the ONE answer behind „Karten nur im WLAN“
 * ([MapCells], routing data, address files) and the word „Mobilfunk“ in the wait windows. Pure; Android fills it in
 * (AndroidNetworkStatus).
 */
data class NetworkKind(val notMetered: Boolean, /** Wi-Fi or a cable. */ val wifi: Boolean = false, val cellular: Boolean = false, val vpn: Boolean = false) {
    companion object {
        /**
         * [active]: the network in use; [all]: every network the phone has, asked only for a metered VPN. Android calls a VPN
         * metered unless its app says otherwise, also over Wi-Fi (Chriss 2026-12-26): then the Wi-Fi under it answers. A VPN
         * that also runs over mobile data, or does not say what it runs over, stays metered – never mobile data unasked.
         */
        fun unmetered(active: NetworkKind?, all: () -> List<NetworkKind>): Boolean {
            if (active == null || active.notMetered || !active.vpn) return active?.notMetered == true
            if (!active.wifi || active.cellular) return false
            val under = all().filter { !it.vpn && it.wifi }
            return under.isNotEmpty() && under.all { it.notMetered }
        }
    }
}
