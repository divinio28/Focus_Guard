package org.focusguard.app.protection

import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.VpnService
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import java.security.SecureRandom
import org.focusguard.engine.SiteFilter

private const val NOTIFICATION = 2

// Large enough for any answer a DNS server sends over UDP.
private const val MTU = 4096

/**
 * The local VPN. Only the DNS servers it announces are routed into it, so other traffic never goes
 * through the app.
 */
class ProtectionVpnService : VpnService() {
    private lateinit var store: ProtectionStore
    private lateinit var networks: UnderlyingNetworks
    private var tunnel: Tunnel? = null

    override fun onCreate() {
        super.onCreate()
        store = ProtectionStore(this)
        networks = UnderlyingNetworks(this)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                store.wanted = false
                shutDown(FilterState.STOPPED)
                return START_NOT_STICKY
            }
            ACTION_RELOAD -> {
                tunnel?.setRules(store.blocked, store.allowed) ?: stopSelf()
                return START_STICKY
            }
            // The system restarts a killed service with no intent.
            null ->
                if (!store.wanted) {
                    stopSelf()
                    return START_NOT_STICKY
                }
        }
        // The user's button, or Android's always-on VPN.
        store.wanted = true
        showNotification()
        if (tunnel == null) start()
        return START_STICKY
    }

    /** Another VPN took over, or the user disconnected ours in Android's settings. */
    override fun onRevoke() {
        store.wanted = false
        shutDown(FilterState.STOPPED)
    }

    override fun onDestroy() {
        close()
        super.onDestroy()
    }

    private fun showNotification() {
        val notification = runningNotification(this)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(
                NOTIFICATION,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SYSTEM_EXEMPTED,
            )
        } else {
            startForeground(NOTIFICATION, notification)
        }
    }

    private fun start() {
        ProtectionStatus.filter.value = FilterState.STARTING
        try {
            networks.start()
            val vpn = establish() ?: return shutDown(FilterState.FAILED)
            val filter =
                SiteFilter(
                    store.blocked,
                    store.allowed,
                    SecureRandom().nextLong(),
                    SystemClock.elapsedRealtime(),
                )
            tunnel = Tunnel(vpn, filter, upstream()) { fail() }
            ProtectionStatus.filter.value = FilterState.RUNNING
        } catch (error: Exception) {
            shutDown(FilterState.FAILED)
        }
    }

    /** Null when Android's consent is missing. */
    private fun establish(): ParcelFileDescriptor? {
        val addresses = SiteFilter.addresses()
        val builder =
            Builder()
                .setSession(getString(org.focusguard.app.R.string.app_name))
                .setMtu(MTU)
                .addAddress(addresses.deviceV4, 32)
                .addAddress(addresses.deviceV6, 128)
                .addDnsServer(addresses.serverV4)
                .addDnsServer(addresses.serverV6)
                .addRoute(addresses.serverV4, 32)
                .addRoute(addresses.serverV6, 128)
                .setConfigureIntent(openApp(this))
        // A VPN counts as a metered network unless it says otherwise.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) builder.setMetered(false)
        return builder.establish()
    }

    private fun upstream() =
        Upstream(
            servers = { networks.best()?.second?.dnsServers.orEmpty() },
            prepare = { socket ->
                protect(socket)
                networks.best()?.first?.bindSocket(socket)
            },
            prepareTcp = { socket ->
                protect(socket)
                networks.best()?.first?.bindSocket(socket)
            },
        )

    private fun fail() {
        // Called from the reading thread, which closing waits for.
        Handler(Looper.getMainLooper()).post { shutDown(FilterState.FAILED) }
    }

    private fun shutDown(state: FilterState) {
        close()
        ProtectionStatus.filter.value = state
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun close() {
        val running = tunnel ?: return
        tunnel = null
        running.close()
        networks.stop()
        ProtectionStatus.filter.value = FilterState.STOPPED
    }

    companion object {
        const val ACTION_START = "org.focusguard.app.protection.START"
        const val ACTION_STOP = "org.focusguard.app.protection.STOP"
        const val ACTION_RELOAD = "org.focusguard.app.protection.RELOAD"

        fun intent(context: Context, action: String): Intent =
            Intent(context, ProtectionVpnService::class.java).setAction(action)
    }
}
