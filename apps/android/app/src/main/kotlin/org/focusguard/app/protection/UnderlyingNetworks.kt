package org.focusguard.app.protection

import android.content.Context
import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import java.util.concurrent.ConcurrentHashMap

/** The networks under the VPN, and their DNS servers. */
class UnderlyingNetworks(context: Context) {
    private val manager = context.getSystemService(ConnectivityManager::class.java)
    private val links = ConcurrentHashMap<Network, LinkProperties>()

    private val callback =
        object : ConnectivityManager.NetworkCallback() {
            override fun onLinkPropertiesChanged(network: Network, properties: LinkProperties) {
                links[network] = properties
            }

            override fun onLost(network: Network) {
                links.remove(network)
            }
        }

    fun start() {
        // The callback reports later; the first queries must not wait for it.
        @Suppress("DEPRECATION")
        manager.allNetworks.forEach { network ->
            val capabilities = manager.getNetworkCapabilities(network) ?: return@forEach
            if (capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN)) {
                manager.getLinkProperties(network)?.let { links[network] = it }
            }
        }
        // A request asks for networks that are not VPNs, unless told otherwise.
        manager.registerNetworkCallback(
            NetworkRequest.Builder()
                .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                .build(),
            callback,
        )
    }

    fun stop() {
        manager.unregisterNetworkCallback(callback)
        links.clear()
    }

    /** The network Android would use: a validated one first, then by cost. */
    fun best(): Pair<Network, LinkProperties>? =
        links.entries
            .maxByOrNull { rank(manager.getNetworkCapabilities(it.key)) }
            ?.let { it.key to it.value }

    private fun rank(capabilities: NetworkCapabilities?): Int {
        if (capabilities == null) return -1
        val transport =
            when {
                capabilities.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> 3
                capabilities.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> 2
                capabilities.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> 1
                else -> 0
            }
        val validated =
            capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
        return if (validated) 10 + transport else transport
    }
}
