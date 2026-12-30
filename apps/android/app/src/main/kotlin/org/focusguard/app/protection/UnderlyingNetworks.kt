package org.focusguard.app.protection

import android.content.Context
import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.os.Build
import android.os.Process
import android.os.SystemClock
import java.net.Inet6Address
import java.util.concurrent.ConcurrentHashMap

// How long Android may still list a VPN of ours after it was closed.
private const val CLOSING_MS = 3000L

/** When the app last gave up its own VPN, in [SystemClock.elapsedRealtime] time. */
@Volatile private var removedAt: Long? = null

/** To be told just before the app removes its VPN by itself, not when another one takes over. */
internal fun removingOwnVpn() {
    removedAt = SystemClock.elapsedRealtime()
}

/** Whether a VPN that is not ours is active. To be asked while ours is down. */
fun otherVpnActive(context: Context): Boolean {
    // Before Android 11 a VPN does not say whose it is: ours, still closing, would pass for another.
    val closing = removedAt?.let { SystemClock.elapsedRealtime() - it < CLOSING_MS } == true
    if (closing && Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return false
    val manager = context.getSystemService(ConnectivityManager::class.java)
    @Suppress("DEPRECATION")
    return manager.allNetworks.any { network ->
        val capabilities = manager.getNetworkCapabilities(network) ?: return@any false
        capabilities.hasTransport(NetworkCapabilities.TRANSPORT_VPN) &&
            // From Android 11, ours can be told apart while it is being taken down.
            (Build.VERSION.SDK_INT < Build.VERSION_CODES.R ||
                capabilities.ownerUid != Process.myUid())
    }
}

/** The networks under the VPN, and their DNS servers. [onChange] may be called often. */
class UnderlyingNetworks(context: Context, private val onChange: () -> Unit = {}) {
    private val manager = context.getSystemService(ConnectivityManager::class.java)
    private val links = ConcurrentHashMap<Network, LinkProperties>()
    private var started = false

    private val callback =
        object : ConnectivityManager.NetworkCallback() {
            override fun onLinkPropertiesChanged(network: Network, properties: LinkProperties) {
                links[network] = properties
                onChange()
            }

            override fun onLost(network: Network) {
                links.remove(network)
                onChange()
            }
        }

    fun start() {
        if (started) return
        started = true
        // The callback reports later; the first queries must not wait for it.
        read()
        // A request asks for networks that are not VPNs, unless told otherwise.
        manager.registerNetworkCallback(
            NetworkRequest.Builder()
                .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                .build(),
            callback,
        )
    }

    fun stop() {
        if (!started) return
        started = false
        manager.unregisterNetworkCallback(callback)
        links.clear()
    }

    /** Reads the current networks once, without listening. */
    fun read() {
        @Suppress("DEPRECATION")
        manager.allNetworks.forEach { network ->
            val capabilities = manager.getNetworkCapabilities(network) ?: return@forEach
            if (
                capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN) &&
                capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            ) {
                manager.getLinkProperties(network)?.let { links[network] = it }
            }
        }
    }

    /** The network Android would use: a validated one first, then by cost. */
    fun best(): Pair<Network, LinkProperties>? {
        var chosen: Pair<Network, LinkProperties>? = null
        var chosenRank = -1
        links.forEach { (network, properties) ->
            val capabilities = manager.getNetworkCapabilities(network)
            if (capabilities == null) {
                // Gone without a word: Android reports no loss for a network it never
                // reported, such as mobile data kept in the background behind Wi-Fi.
                links.remove(network)
            } else if (rank(capabilities) > chosenRank) {
                chosenRank = rank(capabilities)
                chosen = network to properties
            }
        }
        return chosen
    }

    /** Whether Android has seen the network under the VPN reach the Internet. */
    fun works(): Boolean =
        best()?.first?.let(manager::getNetworkCapabilities)
            ?.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) == true

    /**
     * Whether the device is set to send its lookups to a private DNS server of its choosing. Its
     * lookups would then not be answered by the filter. Android 9 introduced the setting.
     */
    fun strictPrivateDns(): Boolean =
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.P &&
            best()?.second?.privateDnsServerName != null

    fun hasIpv6(): Boolean =
        best()?.second?.linkAddresses.orEmpty().any {
            val address = it.address
            address is Inet6Address && !address.isLinkLocalAddress
        }

    private fun rank(capabilities: NetworkCapabilities): Int {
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
