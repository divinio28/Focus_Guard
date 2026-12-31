package org.focusguard.app.protection

import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkInfo
import java.net.InetAddress
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowNetwork
import org.robolectric.shadows.ShadowNetworkCapabilities
import org.robolectric.shadows.ShadowNetworkInfo

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class UnderlyingNetworksTest {
    private val context = RuntimeEnvironment.getApplication()
    private val manager = context.getSystemService(ConnectivityManager::class.java)
    private val android = shadowOf(manager)
    private val wifi: Network = ShadowNetwork.newInstance(7)
    private val server = InetAddress.getByName("192.0.2.1")
    private val networks = UnderlyingNetworks(context)

    private val capabilities: NetworkCapabilities =
        ShadowNetworkCapabilities.newInstance().also {
            shadowOf(it).apply {
                addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
                addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                addCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN)
                addCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
            }
        }
    private val properties = LinkProperties().apply { setDnsServers(listOf(server)) }

    @Before
    fun noNetwork() {
        android.clearAllNetworks()
    }

    private fun connect() {
        @Suppress("DEPRECATION")
        val info: NetworkInfo =
            ShadowNetworkInfo.newInstance(
                NetworkInfo.DetailedState.CONNECTED,
                ConnectivityManager.TYPE_WIFI,
                0,
                true,
                NetworkInfo.State.CONNECTED,
            )
        android.addNetwork(wifi, info)
        android.setNetworkCapabilities(wifi, capabilities)
        android.setLinkProperties(wifi, properties)
    }

    private fun servers() = networks.best()?.second?.dnsServers.orEmpty()

    /** What the service does on each check, until the verdict or three checks. */
    private fun verdict(): Verdict {
        val watchdog = Watchdog(UpstreamHealth())
        return (0..2).map { watchdog.judge(true, true, it * 4_000L, networks.lacksServers()) }
            .last()
    }

    @Test
    fun `a network with no DNS server gets the VPN removed`() {
        properties.setDnsServers(emptyList())
        connect()
        networks.start()

        assertEquals(Verdict.REMOVE_NO_SERVERS, verdict())
    }

    @Test
    fun `a network Android says nothing about gets the VPN removed`() {
        connect()
        android.setNetworkCapabilities(wifi, null)
        properties.interfaceName = "wlan0"
        networks.start()

        assertEquals(Verdict.REMOVE_NO_SERVERS, verdict())
    }

    @Test
    fun `with servers, or with no network at all, the VPN stays`() {
        networks.start()
        assertEquals(Verdict.FINE, verdict())

        connect()
        assertEquals(Verdict.FINE, verdict())
    }

    @Test
    fun `a network with no capabilities for a moment is not forgotten`() {
        connect()
        networks.start()
        assertEquals(listOf(server), servers())

        android.setNetworkCapabilities(wifi, null)
        assertNull(networks.best())
        android.setNetworkCapabilities(wifi, capabilities)

        assertEquals(listOf(server), servers())
    }

    @Test
    fun `a network Android never announced again is found by reading the list`() {
        networks.start()
        assertNull(networks.best())

        connect()

        assertEquals(listOf(server), servers())
    }
}
