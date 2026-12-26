package com.onpath.app.cells

/**
 * What the phone says about one network, and whether it loads without asking – the ONE answer behind „Karten nur im WLAN“
 * ([MapCells], routing data, address files) and the word „Mobilfunk“ in the wait windows. Pure; Android fills it in
 * (AndroidNetworkStatus).
 */
data class NetworkKind(val notMetered: Boolean, val wifi: Boolean = false, val cellular: Boolean = false, val vpn: Boolean = false) {
    companion object {
        /** [active]: the network in use; [all]: every network the phone has, asked only for a VPN. */
        fun unmetered(active: NetworkKind?, all: () -> List<NetworkKind>): Boolean = active?.notMetered == true
    }
}
