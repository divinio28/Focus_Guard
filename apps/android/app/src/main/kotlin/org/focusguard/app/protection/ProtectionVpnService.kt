package org.focusguard.app.protection

import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.ServiceInfo
import android.net.ConnectivityManager
import android.net.VpnService
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import java.io.FileDescriptor
import java.io.PrintWriter
import java.net.InetAddress
import java.net.UnknownHostException
import java.security.SecureRandom
import kotlin.concurrent.thread
import org.focusguard.app.R
import org.focusguard.engine.AppRelay
import org.focusguard.engine.SiteFilter

private const val NOTIFICATION = 2

// Large enough for any answer a DNS server sends over UDP.
private const val MTU = 4096

/** Waits before setting the filter up again after it failed. */
private val RETRY_DELAYS_MS = longArrayOf(1_000, 5_000, 30_000)

/** Waits before trying again after the VPN was removed for doing harm; then it stays off. */
private val RESUME_DELAYS_MS = longArrayOf(30_000, 120_000, 600_000)

/** How soon to look again when there is no working network to try on. */
private const val RESUME_WAIT_MS = 30_000L

/** After this long without trouble, what happened before is forgotten. */
private const val STABLE_MS = 300_000L

/** Network changes arrive in bursts: act once they settle. */
private const val SETTLE_MS = 700L
private const val REVOKED_SETTLE_MS = 2_000L
private const val WITNESS_ATTEMPTS = 3

/**
 * The local VPN. Only the DNS servers it announces are routed into it, so other traffic never goes
 * through the app.
 *
 * It stays alive, without a VPN, while strict private DNS prevents filtering, and sets the VPN up
 * again when that setting changes back.
 */
class ProtectionVpnService : VpnService() {
    private lateinit var store: ProtectionStore
    private lateinit var networks: UnderlyingNetworks
    private val handler = Handler(Looper.getMainLooper())
    private val random = SecureRandom()
    private var tunnel: Filtering? = null
    /** Set when the relay stopped by itself: apps are not cut until the choice changes. */
    private var relayFailed = false
    private var cutChoice: Any? = null
    private lateinit var session: SharedPreferences
    // Kept in a field: Android holds its listeners weakly.
    private val sessionChanged =
        SharedPreferences.OnSharedPreferenceChangeListener { _, _ -> handler.post(::evaluate) }
    private val sessionOver = Runnable { evaluate() }
    private var failures = 0
    private var checking = false
    private var checkAgain = false
    private val reevaluate = Runnable { evaluate() }

    private val upstreamHealth = UpstreamHealth()
    private val watchdog = Watchdog(upstreamHealth)
    private val witness = WitnessJudge()
    private val check = Runnable { checkFilter() }
    /** The VPN was removed for doing harm, and is not to come back before [resume]. */
    private var paused = false
    private var removals = 0
    private val resume = Runnable { resume() }
    private val stable = Runnable { recovered() }

    override fun onCreate() {
        super.onCreate()
        alive = true
        store = ProtectionStore(this)
        session = getSharedPreferences("current_session", MODE_PRIVATE)
        session.registerOnSharedPreferenceChangeListener(sessionChanged)
        networks =
            UnderlyingNetworks(this) {
                handler.removeCallbacks(reevaluate)
                handler.postDelayed(reevaluate, SETTLE_MS)
            }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                forgetRemovals()
                turnOff()
                return START_NOT_STICKY
            }
            ACTION_RELOAD -> {
                tunnel?.setRules(store.blocked, store.allowed, ProtectionLists(this).enabled())
                evaluate()
                return keepIfWanted()
            }
            ACTION_CHECK -> {
                networks.read()
                evaluate()
                return keepIfWanted()
            }
            // The system restarts a killed service with no intent.
            null, ACTION_RESTART ->
                if (!store.wanted || store.revoked) {
                    stopSelf()
                    return START_NOT_STICKY
                }
            // The user's button, or Android's always-on VPN.
            else -> {
                store.wanted = true
                forgetRemovals()
                store.revoked = false
                failures = 0
            }
        }
        showNotification()
        ProtectionCheckJob.schedule(this)
        ProtectionGuardService.start(this)
        networks.start()
        evaluate()
        return START_STICKY
    }

    /** Another VPN took over, or the user disconnected ours in Android's settings. */
    override fun onRevoke() {
        // Starting again on our own would fight the other VPN.
        store.revoked = true
        ProtectionGuardService.stop(this)
        closeTunnel()
        // Another VPN shows up a moment after ours is revoked: wait before saying which it was.
        handler.removeCallbacksAndMessages(null)
        handler.postDelayed(
            {
                report { Snapshot() }
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
            },
            REVOKED_SETTLE_MS,
        )
    }

    /** `adb shell dumpsys activity service` shows it. */
    override fun dump(file: FileDescriptor?, writer: PrintWriter, args: Array<out String>?) {
        writer.println("tunnel: " + tunnel?.let { it.javaClass.simpleName }.orEmpty())
        writer.println(tunnel?.progress().orEmpty())
    }

    override fun onDestroy() {
        alive = false
        session.unregisterOnSharedPreferenceChangeListener(sessionChanged)
        handler.removeCallbacksAndMessages(null)
        closeTunnel()
        networks.stop()
        ProtectionStatus.report { Snapshot() }
        super.onDestroy()
    }

    private fun keepIfWanted(): Int {
        if (store.wanted && !store.revoked) return START_STICKY
        stopSelf()
        return START_NOT_STICKY
    }

    private fun turnOff() {
        store.wanted = false
        store.revoked = false
        // Turning protection off is also a manual stop of the cut: it must not come back alone.
        store.cutNow = false
        ProtectionCheckJob.cancel(this)
        ProtectionGuardService.stop(this)
        handler.removeCallbacksAndMessages(null)
        closeTunnel()
        paused = false
        report { Snapshot() }
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    /** Brings the VPN to what the settings allow, then checks that it works. */
    private fun evaluate() {
        if (!store.wanted || store.revoked || paused) return
        if (networks.strictPrivateDns()) {
            // With it, a VPN that only takes lookups would stop every name from resolving.
            closeTunnel()
            report { it.copy(starting = false, tunnelUp = false, strictPrivateDns = true) }
            return
        }
        val choice = Triple(store.cutApps, store.cutNow, store.cutDuringFocus)
        if (choice != cutChoice) {
            // A new choice deserves a new try.
            cutChoice = choice
            relayFailed = false
        }
        handler.removeCallbacks(sessionOver)
        if (store.cutDuringFocus) {
            focusRemainingMs(this)?.let { handler.postDelayed(sessionOver, it + 500) }
        }
        val relay = cutWanted(this) && !relayFailed
        val running = tunnel
        if (running != null && running.relaysApps != relay) closeTunnel()
        val current = tunnel
        if (current == null) {
            startTunnel(relay)
        } else {
            if (relay) current.setCut(cutUids(this))
            report { it.copy(cutting = relay, relayFailed = relayFailed) }
            verify()
        }
    }

    private fun startTunnel(relay: Boolean) {
        report { it.copy(starting = true, strictPrivateDns = false, witnessBlocked = null) }
        try {
            val vpn = establish(relay)
            if (vpn == null) {
                // The consent is gone: nothing to retry.
                report { it.copy(starting = false, tunnelUp = false) }
                return
            }
            val running =
                if (relay) {
                    relayTunnel(vpn)
                } else {
                    dnsTunnel(vpn)
                }
            if (running == null) {
                relayFailed()
                return
            }
            tunnel = running
            watch()
            report {
                it.copy(
                    starting = false,
                    tunnelUp = true,
                    cutting = relay,
                    relayFailed = relayFailed,
                )
            }
            verify()
        } catch (error: Exception) {
            retry()
        }
    }

    private fun dnsTunnel(vpn: ParcelFileDescriptor): Filtering {
        val filter =
            SiteFilter(
                store.blocked,
                store.allowed,
                random.nextLong(),
                SystemClock.elapsedRealtime(),
            )
        filter.setLists(ProtectionLists(this).enabled())
        // Reported from the reading thread, which closing waits for.
        return Tunnel(vpn, filter, upstream()) { handler.post(::retry) }
    }

    private fun relayTunnel(vpn: ParcelFileDescriptor): Filtering? =
        RelayTunnel.start(
            tun = vpn.detachFd(),
            rules = Rules(store.blocked, store.allowed, ProtectionLists(this).enabled()),
            cut = cutUids(this),
            seed = random.nextLong(),
            upstream = upstream(),
            connectivity = getSystemService(ConnectivityManager::class.java),
            protect = ::protect,
            onFailure = { handler.post(::relayFailed) },
        )

    /** The Internet comes back first: lookups are filtered again, and apps are not cut. */
    private fun relayFailed() {
        relayFailed = true
        closeTunnel()
        alertRelayFailed(this)
        report { it.copy(starting = false, tunnelUp = false, cutting = false, relayFailed = true) }
        handler.post(reevaluate)
    }

    private fun retry() {
        closeTunnel()
        val delay = RETRY_DELAYS_MS.getOrNull(failures++)
        if (delay != null) handler.postDelayed(reevaluate, delay)
        report { it.copy(starting = delay != null, tunnelUp = false, witnessBlocked = null) }
    }

    /** Asks Android for a witness name: the filter must receive it and Android be refused. */
    private fun verify() {
        val current = tunnel ?: return
        if (checking) {
            checkAgain = true
            return
        }
        if (networks.best() == null) {
            report { it.copy(online = false, witnessBlocked = null) }
            return
        }
        checking = true
        report { it.copy(online = true) }
        thread(name = "witness") {
            var blocked = false
            for (attempt in 1..WITNESS_ATTEMPTS) {
                blocked = refused(current)
                if (blocked || attempt == WITNESS_ATTEMPTS) break
                Thread.sleep(1_000L * attempt)
            }
            handler.post {
                checking = false
                if (tunnel === current) {
                    if (blocked) failures = 0
                    // A network lost during the check explains a failure by itself.
                    val online = blocked || networks.best() != null
                    val now = System.nanoTime() / 1_000_000
                    val unsteady =
                        ProtectionStatus.observed.value.waitingForNetwork ||
                            upstreamHealth.failing(now)
                    report {
                        it.copy(
                            online = online,
                            witnessBlocked = witness.judge(blocked, online, unsteady, now),
                        )
                    }
                }
                if (checkAgain) {
                    checkAgain = false
                    verify()
                }
            }
        }
    }

    private fun refused(current: Filtering): Boolean {
        val name = SiteFilter.witnessName(random.nextLong())
        return try {
            InetAddress.getByName(name)
            false
        } catch (error: UnknownHostException) {
            current.sawWitness(name)
        }
    }

    /** Publishes what is seen, then updates the notifications to match. */
    private fun report(change: (Snapshot) -> Snapshot) {
        ProtectionStatus.report {
            val changed = change(it)
            changed.copy(
                lockdown =
                    changed.tunnelUp &&
                    Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q &&
                    isLockdownEnabled,
                alwaysOn =
                    if (changed.tunnelUp && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        isAlwaysOn
                    } else {
                        null
                    },
                dnsServers = networks.best()?.second?.dnsServers?.size ?: 0,
                ipv6 = networks.hasIpv6(),
                networksAt = networks.updatedAt,
            )
        }
        val state = protectionState(this, ProtectionStatus.observed.value)
        alertProtection(this, state)
        if (store.wanted && !store.revoked) {
            val waiting = ProtectionStatus.observed.value.waiting
            updateRunningNotification(this, NOTIFICATION, state, waiting)
        }
    }

    private fun showNotification() {
        val notification =
            runningNotification(this, protectionState(this, ProtectionStatus.observed.value))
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

    /** Null when Android's consent is missing. */
    private fun establish(relay: Boolean): ParcelFileDescriptor? {
        val addresses = SiteFilter.addresses()
        val builder =
            Builder()
                .setSession(getString(R.string.app_name))
                .setMtu(if (relay) AppRelay.MTU else MTU)
                .addAddress(addresses.deviceV4, 32)
                .addAddress(addresses.deviceV6, 128)
                .addDnsServer(addresses.serverV4)
                .addDnsServer(addresses.serverV6)
                .setConfigureIntent(openApp(this))
        // Without apps to cut, only the lookups come to us: everything else goes on as usual.
        if (relay) {
            builder.addRoute("0.0.0.0", 0).addRoute("::", 0)
        } else {
            builder.addRoute(addresses.serverV4, 32).addRoute(addresses.serverV6, 128)
        }
        // A VPN counts as a metered network unless it says otherwise.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) builder.setMetered(false)
        return builder.establish()
    }

    private fun upstream() =
        Upstream(
            health = upstreamHealth,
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

    private fun closeTunnel() {
        val running = tunnel ?: return
        tunnel = null
        handler.removeCallbacks(check)
        running.close()
        ProtectionStatus.report { it.copy(waitingForNetwork = false) }
    }

    private fun watch() {
        handler.removeCallbacks(check)
        watchdog.reset()
        witness.reset()
        handler.postDelayed(check, WATCH_PERIOD_MS)
    }

    /** Asks the filter for an answer, away from the main thread, which a frozen filter may hold. */
    private fun checkFilter() {
        val current = tunnel ?: return
        thread(name = "watchdog") {
            val name = SiteFilter.witnessName(random.nextLong())
            val answered = filterAnswers(SiteFilter.addresses().serverV4, name)
            handler.post {
                if (tunnel !== current) return@post
                val now = System.nanoTime() / 1_000_000
                val servers = networks.servers().size
                val verdict =
                    watchdog.judge(answered, networks.works(), now, networks.lacksServers())
                if (verdict == Verdict.REMOVE || verdict == Verdict.REMOVE_NO_SERVERS) {
                    remove(
                        if (verdict == Verdict.REMOVE) {
                            R.string.protection_stalled
                        } else {
                            R.string.protection_no_servers
                        },
                    )
                    return@post
                }
                // A network that came back without an announcement is taken up here.
                val seen = ProtectionStatus.observed.value
                // So is a check that could not conclude while the network did not answer.
                val unchecked =
                    verdict == Verdict.FINE &&
                        seen.witnessBlocked == null &&
                        !upstreamHealth.failing(now)
                if (
                    servers != seen.dnsServers ||
                        unchecked ||
                        (!seen.online && networks.best() != null)
                ) {
                    evaluate()
                }
                if (verdict == Verdict.CHECK_NETWORK) checkNetwork()
                val waiting = verdict != Verdict.FINE
                if (waiting) witness.reset()
                if (waiting != ProtectionStatus.observed.value.waitingForNetwork) {
                    report { it.copy(waitingForNetwork = waiting) }
                }
                // After a silence, ask again at once rather than a period later.
                handler.postDelayed(check, if (answered) WATCH_PERIOD_MS else RECHECK_MS)
            }
        }
    }

    /** Asks Android to test the network again, so that its verdict is a fresh one. */
    private fun checkNetwork() {
        val network = networks.best()?.first ?: return
        getSystemService(ConnectivityManager::class.java).reportNetworkConnectivity(network, false)
    }

    /**
     * The Internet matters more than the filter: the VPN goes, and the user is told, once. It is
     * tried again later, a few times.
     */
    private fun remove(why: Int) {
        handler.removeCallbacks(stable)
        removingOwnVpn()
        closeTunnel()
        if (locked()) {
            // Without a VPN nothing would get through at all: set a new one up instead.
            handler.postDelayed(reevaluate, RETRY_DELAYS_MS[0])
            return
        }
        if (!store.stalled) {
            store.stalled = true
            alertStalled(this, why)
        }
        val delay = RESUME_DELAYS_MS.getOrNull(removals++)
        if (delay == null) {
            turnOff()
            return
        }
        paused = true
        report { it.copy(starting = false, tunnelUp = false, witnessBlocked = null) }
        handler.postDelayed(resume, delay)
    }

    /** Whether Android blocks every connection made outside the VPN. */
    private fun locked() =
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && isLockdownEnabled

    private fun resume() {
        if (!networks.works() || networks.servers().isEmpty()) {
            // Nothing to try on: this does not count as a try.
            handler.postDelayed(resume, RESUME_WAIT_MS)
            return
        }
        paused = false
        evaluate()
        handler.postDelayed(stable, STABLE_MS)
    }

    private fun recovered() {
        if (tunnel == null) return
        forgetRemovals()
    }

    private fun forgetRemovals() {
        handler.removeCallbacks(resume)
        handler.removeCallbacks(stable)
        paused = false
        removals = 0
        store.stalled = false
        cancelStalledAlert(this)
    }

    companion object {
        const val ACTION_START = "org.focusguard.app.protection.START"
        const val ACTION_STOP = "org.focusguard.app.protection.STOP"
        const val ACTION_RELOAD = "org.focusguard.app.protection.RELOAD"
        const val ACTION_CHECK = "org.focusguard.app.protection.CHECK"

        /** Starts again what stopped, without overriding a choice made since. */
        const val ACTION_RESTART = "org.focusguard.app.protection.RESTART"

        /** Whether the service exists in this process. */
        @Volatile
        var alive = false
            private set

        fun intent(context: Context, action: String): Intent =
            Intent(context, ProtectionVpnService::class.java).setAction(action)
    }
}
