package org.focusguard.app.protection

import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.system.ErrnoException
import android.system.Os
import android.system.OsConstants.POLLERR
import android.system.OsConstants.POLLHUP
import android.system.OsConstants.POLLIN
import android.system.StructPollfd
import java.io.FileDescriptor
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread
import org.focusguard.engine.FilterResult
import org.focusguard.engine.SiteFilter
import org.focusguard.engine.UpstreamQuery

// A slow network holds each of them for seconds.
private const val WORKERS = 32
private const val WAITING = 128
private const val CLOSE_WAIT_MS = 1_000L

/**
 * Carries packets between the VPN and the filter until [close].
 *
 * [onFailure] is called once, from the reading thread, if it stops by itself.
 */
class Tunnel(
    private val vpn: ParcelFileDescriptor,
    private val filter: SiteFilter,
    private val upstream: Upstream,
    private val onFailure: () -> Unit,
) : Filtering {
    override val relaysApps = false
    @Volatile private var closed = false
    private val wake = Os.pipe()
    private val workers =
        ThreadPoolExecutor(WORKERS, WORKERS, 30, TimeUnit.SECONDS, LinkedBlockingQueue(WAITING))
            .apply { allowCoreThreadTimeOut(true) }
    private val reader = thread(name = "dns-filter") { run() }

    @Synchronized
    override fun setRules(blocked: Set<String>, allowed: Set<String>, lists: List<ByteArray>) {
        if (closed) return
        filter.setRules(blocked, allowed)
        filter.setLists(lists)
    }

    @Synchronized
    override fun sawWitness(name: String): Boolean = !closed && filter.sawWitness(name)

    override fun close() {
        closed = true
        wake()
        // A filter that no longer answers must not keep the VPN up, nor the caller waiting.
        reader.join(CLOSE_WAIT_MS)
        vpn.close()
        workers.shutdownNow()
        if (reader.isAlive) return
        // Answers still on their way are dropped before the filter is released.
        synchronized(this) { filter.close() }
        Os.close(wake[0])
        Os.close(wake[1])
    }

    private fun run() {
        try {
            val buffer = ByteArray(32767)
            while (!closed) {
                val fds = arrayOf(readable(vpn.fileDescriptor), readable(wake[0]))
                val timeout = filter.nextTickMs(now())?.toInt() ?: -1
                val ready = Os.poll(fds, timeout)
                if (closed) return
                if (fds[1].revents.toInt() and POLLIN != 0) Os.read(wake[0], buffer, 0, 64)
                val events = fds[0].revents.toInt()
                if (events and (POLLERR or POLLHUP) != 0) break
                if (events and POLLIN != 0) {
                    val length = Os.read(vpn.fileDescriptor, buffer, 0, buffer.size)
                    if (length > 0) apply(filter.packet(buffer.copyOf(length), now()))
                }
                if (ready == 0) apply(filter.tick(now()))
            }
        } catch (error: Exception) {
            // Not logged: a message could quote what was being filtered.
        }
        if (!closed) onFailure()
    }

    @Synchronized
    private fun apply(result: FilterResult) {
        if (closed) return
        result.packets.forEach { packet ->
            try {
                Os.write(vpn.fileDescriptor, packet, 0, packet.size)
            } catch (error: ErrnoException) {
                // A full queue loses the packet, as a network would.
            }
        }
        result.queries.forEach(::send)
    }

    private fun send(query: UpstreamQuery) {
        try {
            workers.execute {
                val answer = upstream.ask(query.message, query.tcp)
                synchronized(this) {
                    if (!closed) apply(filter.answer(query.token, answer, now()))
                }
                // A TCP answer starts timers the reading thread does not know yet.
                if (query.tcp && !closed) wake()
            }
        } catch (error: RejectedExecutionException) {
            apply(filter.answer(query.token, null, now()))
        }
    }

    private fun wake() {
        try {
            Os.write(wake[1], byteArrayOf(0), 0, 1)
        } catch (error: ErrnoException) {
            // Already closed.
        }
    }

    private fun readable(descriptor: FileDescriptor) =
        StructPollfd().apply {
            fd = descriptor
            events = POLLIN.toShort()
        }

    private fun now() = SystemClock.elapsedRealtime()
}
