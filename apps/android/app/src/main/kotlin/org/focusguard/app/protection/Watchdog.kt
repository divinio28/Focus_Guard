package org.focusguard.app.protection

import java.io.IOException
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress

/** How often the filter is checked while the VPN is up. A sleeping phone checks nothing. */
const val WATCH_PERIOD_MS = 4_000L

/** How soon a filter that stayed silent is asked again. */
const val RECHECK_MS = 1_000L

private const val PROBE_TIMEOUT_MS = 3_000
private const val SILENT_PROBES = 2
private const val FAILED_LOOKUPS = 3
private const val FAILING_FOR_MS = 10_000L

/**
 * Whether the DNS servers of the network still answer what the filter passes on. Fed by
 * [Upstream]; nothing about the lookups is kept.
 */
class UpstreamHealth {
    private var failures = 0
    private var failingSince = 0L

    @Synchronized
    fun answered() {
        failures = 0
    }

    /** A lookup that was asked at [askedAt] got no answer. */
    @Synchronized
    fun unanswered(askedAt: Long) {
        if (failures == 0 || askedAt < failingSince) failingSince = askedAt
        failures++
    }

    /** Nothing has been answered for a while, although several lookups were tried. */
    @Synchronized
    fun stalled(now: Long): Boolean =
        failures >= FAILED_LOOKUPS && now - failingSince >= FAILING_FOR_MS

    @Synchronized
    fun reset() {
        failures = 0
    }
}

/**
 * Decides when the VPN is doing harm: it takes the lookups and nothing comes back, although the
 * network under it works. About ten seconds of silence are enough.
 */
class Watchdog(private val upstream: UpstreamHealth) {
    private var silent = 0

    /** Call after each probe. True when the VPN is to be removed. */
    fun stalled(filterAnswered: Boolean, networkWorks: Boolean, now: Long): Boolean {
        if (!networkWorks) {
            // Without a network, silence says nothing about the filter.
            silent = 0
            upstream.reset()
            return false
        }
        silent = if (filterAnswered) 0 else silent + 1
        return silent >= SILENT_PROBES || upstream.stalled(now)
    }

    fun reset() {
        silent = 0
        upstream.reset()
    }
}

/**
 * Sends one lookup to the filter, through the VPN like any app's, and says whether anything came
 * back. The name is made up, so the filter answers it itself and no server is asked.
 */
fun filterAnswers(server: String, name: String, port: Int = 53): Boolean =
    try {
        DatagramSocket().use { socket ->
            socket.soTimeout = PROBE_TIMEOUT_MS
            socket.connect(InetSocketAddress(InetAddress.getByName(server), port))
            val query = lookup(name)
            socket.send(DatagramPacket(query, query.size))
            socket.receive(DatagramPacket(ByteArray(512), 512))
            true
        }
    } catch (error: IOException) {
        false
    }

/** A question for the IPv4 address of a name. */
private fun lookup(name: String): ByteArray {
    // Identifier, "recursion desired", one question.
    val header = byteArrayOf(0x46, 0x47, 1, 0, 0, 1, 0, 0, 0, 0, 0, 0)
    val labels =
        name.split('.').fold(ByteArray(0)) { bytes, label ->
            bytes + label.length.toByte() + label.toByteArray(Charsets.US_ASCII)
        }
    // End of the name, type A, class Internet.
    return header + labels + byteArrayOf(0, 0, 1, 0, 1)
}
