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
/** Checks in a row without a DNS server, longer than a change of network takes. */
private const val SERVERLESS_CHECKS = 3
/** Unanswered lookups in a row before Android is asked to look at the network again. */
private const val DOUBTFUL_LOOKUPS = 2
private const val FAILED_LOOKUPS = 3
private const val FAILING_FOR_MS = 10_000L
/** A silence with no newer lookup for longer than this is old news. */
private const val RECENT_MS = 30_000L
/**
 * How long the silence has to outlast Android's verdict before the filter is blamed. Android was
 * measured to still call a cut network working after 25 seconds, so it is asked twice.
 */
private const val VERDICT_WAIT_MS = 40_000L
private const val SECOND_ASK_MS = 20_000L
/** A verdict asked for longer ago than this is asked for again. */
private const val VERDICT_FRESH_MS = 90_000L

/**
 * Whether the DNS servers of the network still answer what the filter passes on. Fed by
 * [Upstream]; nothing about the lookups is kept.
 */
class UpstreamHealth {
    private var failures = 0
    private var failingSince = 0L
    private var failedLast = 0L
    private var answered = 0L

    /** How many answers came, to tell whether one did since a given moment. */
    val answers: Long
        @Synchronized get() = answered

    @Synchronized
    fun answered() {
        failures = 0
        answered++
    }

    /** A lookup that was asked at [askedAt] got no answer. */
    @Synchronized
    fun unanswered(askedAt: Long) {
        if (failures == 0 || askedAt < failingSince) failingSince = askedAt
        failedLast = maxOf(failedLast, askedAt)
        failures++
    }

    /** Lookups are getting nothing right now. */
    @Synchronized
    fun failing(now: Long): Boolean =
        failures >= DOUBTFUL_LOOKUPS && now - failedLast <= RECENT_MS

    /** Several lookups in a row got nothing. */
    @Synchronized
    fun doubtful(): Boolean = failures >= DOUBTFUL_LOOKUPS

    /**
     * Nothing has been answered for a while, although several lookups were tried, one of them
     * asked at [askedSince] or later.
     */
    @Synchronized
    fun stalled(now: Long, askedSince: Long): Boolean =
        failures >= FAILED_LOOKUPS &&
            now - failingSince >= FAILING_FOR_MS &&
            failedLast >= askedSince

    @Synchronized
    fun reset() {
        failures = 0
    }
}

/** How long a missing refusal has to hold before it is said. */
const val CONFIRM_AFTER_MS = 15_000L

/**
 * What the checks of the witness site say: refused, not refused, or nothing to go by yet. While
 * there is no network, or it leaves lookups unanswered, only a refusal tells something. A check
 * can also end just after a silence it went through, so one missing refusal is not believed.
 */
class WitnessJudge {
    private var doubtedAt: Long? = null

    fun judge(blocked: Boolean, online: Boolean, unsteady: Boolean, now: Long): Boolean? {
        if (!online || blocked || unsteady) {
            reset()
            return blocked.takeIf { online && blocked }
        }
        val since = doubtedAt ?: now.also { doubtedAt = it }
        return if (now - since >= CONFIRM_AFTER_MS) false else null
    }

    fun reset() {
        doubtedAt = null
    }
}

enum class Verdict {
    /** Nothing to do. */
    FINE,

    /** Lookups get no answer: Android is to look at the network again. */
    CHECK_NETWORK,

    /** Lookups go unanswered: the network is too weak, or not judged yet. */
    WAITING,

    /** The VPN does harm: it is to be removed. */
    REMOVE,

    /** The VPN has no DNS server to pass lookups to, although there is a network. */
    REMOVE_NO_SERVERS,
}

/**
 * Tells apart three failures. A filter that no longer answers is removed whatever the network. DNS
 * servers that are silent to the filter, on a network Android still finds working after looking
 * again, mean the filter is in the way: it is removed too. On a network Android finds broken, it is
 * kept, and waits.
 */
class Watchdog(private val upstream: UpstreamHealth) {
    private var silent = 0
    private var serverless = 0
    private var waiting = false
    private var answers = 0L
    private var networkWorked = true
    private var checkedAt: Long? = null
    private var askedTwice = false

    /**
     * Call after each probe. [networkWorks] is Android's own verdict on the network.
     * [noServers] says that Android has a network but the filter has no DNS server to ask.
     */
    fun judge(
        filterAnswered: Boolean,
        networkWorks: Boolean,
        now: Long,
        noServers: Boolean = false,
    ): Verdict {
        silent = if (filterAnswered) 0 else silent + 1
        if (silent >= SILENT_PROBES) return Verdict.REMOVE
        serverless = if (noServers) serverless + 1 else 0
        if (serverless >= SERVERLESS_CHECKS) return Verdict.REMOVE_NO_SERVERS
        if (noServers) return Verdict.WAITING
        if (upstream.answers != answers) {
            answers = upstream.answers
            waiting = false
            checkedAt = null
        }
        if (!networkWorks) {
            if (upstream.doubtful()) waiting = true
            networkWorked = false
            checkedAt = null
            return if (waiting) Verdict.WAITING else Verdict.FINE
        }
        if (!networkWorked) {
            // What failed while the network was broken says nothing about it now.
            networkWorked = true
            waiting = false
            upstream.reset()
        }
        val checked = checkedAt
        if (checked == null || now - checked > VERDICT_FRESH_MS) {
            if (upstream.doubtful()) {
                checkedAt = now
                askedTwice = false
                return Verdict.CHECK_NETWORK
            }
        } else if (!askedTwice && now - checked >= SECOND_ASK_MS && upstream.doubtful()) {
            askedTwice = true
            return Verdict.CHECK_NETWORK
        } else if (
            // Failures from before the second question show nothing: a phone that has asked
            // nothing since may be on a network that works again.
            now - checked >= VERDICT_WAIT_MS && upstream.stalled(now, checked + SECOND_ASK_MS)
        ) {
            return Verdict.REMOVE
        }
        // Android still finds the network working, but lookups go unanswered: not "active".
        return if (upstream.failing(now)) Verdict.WAITING else Verdict.FINE
    }

    fun reset() {
        silent = 0
        serverless = 0
        waiting = false
        networkWorked = true
        checkedAt = null
        upstream.reset()
        answers = upstream.answers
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
