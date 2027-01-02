package org.focusguard.app.protection

import android.net.ConnectivityManager
import android.os.Build
import android.system.OsConstants.IPPROTO_TCP
import android.system.OsConstants.IPPROTO_UDP
import java.net.InetAddress
import java.net.InetSocketAddress
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import org.focusguard.engine.AppRelay
import org.focusguard.engine.RelayListener
import org.focusguard.engine.UpstreamQuery

private const val WORKERS = 16
private const val WAITING = 128
private const val NO_UID = -1

/** All traffic goes through the relay, which refuses the connections of the cut apps. */
class RelayTunnel private constructor(
    private val upstream: Upstream,
    private val connectivity: ConnectivityManager,
    private val protector: (Int) -> Boolean,
    private val onFailure: () -> Unit,
) : Filtering,
    RelayListener {
    @Volatile private var closed = false
    @Volatile private var cut: Set<Int> = emptySet()
    private var relay: AppRelay? = null
    private val workers =
        ThreadPoolExecutor(WORKERS, WORKERS, 30, TimeUnit.SECONDS, LinkedBlockingQueue(WAITING))
            .apply { allowCoreThreadTimeOut(true) }

    override val relaysApps = true

    @Synchronized
    override fun setRules(blocked: Set<String>, allowed: Set<String>, lists: List<ByteArray>) {
        relay?.setRules(blocked, allowed, lists)
    }

    @Synchronized
    override fun setCut(uids: Set<Int>) {
        if (uids == cut) return
        cut = uids
        relay?.recheck()
    }

    // Not synchronized: it is read while something is stuck.
    override fun progress(): String = relay?.progress().orEmpty()

    @Synchronized
    override fun sawWitness(name: String): Boolean = relay?.sawWitness(name) == true

    override fun close() {
        val running =
            synchronized(this) {
                closed = true
                relay.also { relay = null }
            }
        workers.shutdownNow()
        // Outside the lock: stopping waits for the relay's thread, which may be calling us.
        running?.close()
    }

    override fun protect(socket: Int): Boolean = protector(socket)

    override fun allowed(
        tcp: Boolean,
        sourceIp: String,
        sourcePort: Int,
        destinationIp: String,
        destinationPort: Int,
    ): Boolean {
        // The relay only runs from Android 10, where the owner of a connection can be known.
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return true
        val uid =
            try {
                connectivity.getConnectionOwnerUid(
                    if (tcp) IPPROTO_TCP else IPPROTO_UDP,
                    InetSocketAddress(InetAddress.getByName(sourceIp), sourcePort),
                    InetSocketAddress(InetAddress.getByName(destinationIp), destinationPort),
                )
            } catch (error: SecurityException) {
                NO_UID
            } catch (error: IllegalArgumentException) {
                NO_UID
            }
        // An unknown owner keeps its connection: cutting must never catch another app.
        return uid == NO_UID || uid !in cut
    }

    override fun resolve(query: UpstreamQuery) {
        try {
            workers.execute { deliver(query.token, upstream.ask(query.message, query.tcp)) }
        } catch (error: RejectedExecutionException) {
            // Called from the relay's thread: answering only queues a message for it.
            deliver(query.token, null)
        }
    }

    override fun failed() {
        if (!closed) onFailure()
    }

    private fun deliver(token: Long, answer: ByteArray?) {
        synchronized(this) { if (!closed) relay?.answer(token, answer) }
    }

    companion object {
        /** Takes over the VPN's file descriptor. Null if the relay can't start. */
        fun start(
            tun: Int,
            rules: Rules,
            cut: Set<Int>,
            seed: Long,
            upstream: Upstream,
            connectivity: ConnectivityManager,
            protect: (Int) -> Boolean,
            onFailure: () -> Unit,
        ): RelayTunnel? {
            val tunnel = RelayTunnel(upstream, connectivity, protect, onFailure)
            tunnel.cut = cut
            val relay =
                AppRelay.start(tun, tunnel, rules.blocked, rules.allowed, rules.lists, seed)
                    ?: return null
            synchronized(tunnel) { tunnel.relay = relay }
            return tunnel
        }
    }
}
