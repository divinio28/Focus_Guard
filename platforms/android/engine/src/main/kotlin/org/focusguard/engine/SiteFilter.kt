package org.focusguard.engine

import org.focusguard.ffi.DnsFilter
import org.focusguard.ffi.FilterOutput
import org.focusguard.ffi.Protection
import org.focusguard.ffi.ProtectionObservation
import org.focusguard.ffi.domainFromInput
import org.focusguard.ffi.compileList
import org.focusguard.ffi.filterAddresses
import org.focusguard.ffi.listEntries
import org.focusguard.ffi.protectionState
import org.focusguard.ffi.witnessName as ffiWitnessName

/** What to tell the user. Only [ACTIVE] means that filtering works. */
enum class ProtectionState {
    OFF,
    NEEDS_CONSENT,
    CHECKING,
    ACTIVE,
    OTHER_VPN,
    TURNED_OFF,
    STOPPED,
    STRICT_PRIVATE_DNS,
    NOT_VERIFIED,
    INTERNET_BLOCKED,
}

/** What Android was observed to do. [witnessBlocked] is null until a check ends. */
data class Observed(
    val wanted: Boolean,
    val revoked: Boolean,
    val otherVpn: Boolean,
    val consent: Boolean,
    val strictPrivateDns: Boolean,
    val tunnelUp: Boolean,
    val lockdown: Boolean,
    val witnessBlocked: Boolean?,
) {
    /** The Rust core decides what follows. */
    fun state(): ProtectionState {
        val observation =
            ProtectionObservation(
                wanted,
                revoked,
                otherVpn,
                consent,
                strictPrivateDns,
                tunnelUp,
                lockdown,
                witnessBlocked,
            )
        return when (protectionState(observation)) {
            Protection.OFF -> ProtectionState.OFF
            Protection.NEEDS_CONSENT -> ProtectionState.NEEDS_CONSENT
            Protection.CHECKING -> ProtectionState.CHECKING
            Protection.ACTIVE -> ProtectionState.ACTIVE
            Protection.OTHER_VPN -> ProtectionState.OTHER_VPN
            Protection.TURNED_OFF -> ProtectionState.TURNED_OFF
            Protection.STOPPED -> ProtectionState.STOPPED
            Protection.STRICT_PRIVATE_DNS -> ProtectionState.STRICT_PRIVATE_DNS
            Protection.NOT_VERIFIED -> ProtectionState.NOT_VERIFIED
            Protection.INTERNET_BLOCKED -> ProtectionState.INTERNET_BLOCKED
        }
    }
}

/** A list in compact form, and how many domains it holds. */
class Compiled(val bytes: ByteArray, val entries: Int)

/** Addresses of the VPN: the device's own, and the DNS servers it announces. */
data class VpnAddresses(
    val deviceV4: String,
    val serverV4: String,
    val deviceV6: String,
    val serverV6: String,
)

/** A query to send to the network's DNS server. */
class UpstreamQuery(val token: Long, val message: ByteArray, val tcp: Boolean)

/** Packets to write to the VPN, and queries to send to the network. */
class FilterResult(val packets: List<ByteArray>, val queries: List<UpstreamQuery>)

/** The filtering DNS server of the Rust core. Safe to call from several threads. */
class SiteFilter(blocked: Set<String>, allowed: Set<String>, seed: Long, nowMs: Long) :
    AutoCloseable {
    private val filter =
        DnsFilter(blocked.toList(), allowed.toList(), seed.toULong(), nowMs.toULong())

    fun setRules(blocked: Set<String>, allowed: Set<String>) {
        filter.setRules(blocked.toList(), allowed.toList())
    }

    fun packet(packet: ByteArray, nowMs: Long) = result(filter.packet(packet, nowMs.toULong()))

    fun answer(token: Long, answer: ByteArray?, nowMs: Long) =
        result(filter.answer(token.toULong(), answer, nowMs.toULong()))

    fun tick(nowMs: Long) = result(filter.tick(nowMs.toULong()))

    /** Replaces the large lists, in the form [compile] returns. */
    fun setLists(compiled: List<ByteArray>) = filter.setLists(compiled)

    /** Whether a query for this witness name reached the filter. */
    fun sawWitness(name: String): Boolean = filter.sawWitness(name)

    /** Null while there is nothing to wait for. */
    fun nextTickMs(nowMs: Long): Long? = filter.nextTickMs(nowMs.toULong())?.toLong()

    override fun close() = filter.close()

    private fun result(output: FilterOutput) =
        FilterResult(
            output.packets,
            output.queries.map { UpstreamQuery(it.token.toLong(), it.message, it.tcp) },
        )

    companion object {
        fun addresses(): VpnAddresses =
            filterAddresses().let {
                VpnAddresses(it.deviceV4, it.serverV4, it.deviceV6, it.serverV6)
            }

        /** Compiles a list of domains, one per line or in the form of a hosts file. */
        fun compile(source: ByteArray): Compiled =
            compileList(source).let { Compiled(it.bytes, it.entries.toInt()) }

        /** How many domains a compiled list holds, or null if it can't be read. */
        fun entries(compiled: ByteArray): Int? = listEntries(compiled)?.toInt()

        /** A name whose refusal by the filter proves that lookups reach it. */
        fun witnessName(nonce: Long): String = ffiWitnessName(nonce.toULong())

        /** The domain for what a person typed, or null if it does not name a site. */
        fun domainFrom(input: String): String? = domainFromInput(input)
    }
}
