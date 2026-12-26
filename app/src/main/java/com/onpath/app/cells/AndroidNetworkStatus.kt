package com.onpath.app.cells

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import com.onpath.app.debug.Problems

/** [NetworkStatus] from Android's ConnectivityManager (no Google Play Services). */
class AndroidNetworkStatus(context: Context) : NetworkStatus {
    private val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager

    private fun caps(): NetworkCapabilities? = try { cm.getNetworkCapabilities(cm.activeNetwork) } catch (e: Exception) {
        Problems.warn("cells", "Network state unreadable; treated as offline", e); null
    }

    override fun connected(): Boolean = caps()?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true

    override fun unmetered(): Boolean = NetworkKind.unmetered(caps()?.let(::kind)) { all() }

    private fun kind(c: NetworkCapabilities) = NetworkKind(notMetered = c.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED),
        wifi = c.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) || c.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET),
        cellular = c.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR), vpn = c.hasTransport(NetworkCapabilities.TRANSPORT_VPN))

    /** Every network with internet, also those under a VPN; asked once per question, no callback to keep in step. */
    @Suppress("DEPRECATION")
    private fun all(): List<NetworkKind> = try {
        cm.allNetworks.mapNotNull(cm::getNetworkCapabilities).filter { it.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) }.map(::kind)
    } catch (e: Exception) {
        Problems.warn("cells", "Networks under the VPN unreadable; treated as mobile data", e); emptyList()
    }

    /** Calls [onChange] whenever the default network changes (Wi-Fi back, offline …). */
    fun listen(onChange: () -> Unit) {
        try {
            cm.registerDefaultNetworkCallback(object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) { Problems.trace("net", "Network there: the app knows now"); onChange() }
                override fun onLost(network: Network) { Problems.trace("net", "Network lost: the app knows now"); onChange() }
                override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) = onChange()
            })
        } catch (e: Exception) {
            Problems.warn("cells", "Network changes not watched; map downloads retry on their own timer", e)
        }
    }
}
