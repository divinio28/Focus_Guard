package org.focusguard.engine

import org.focusguard.ffi.DnsFilter
import org.focusguard.ffi.FilterOutput
import org.focusguard.ffi.domainFromInput
import org.focusguard.ffi.filterAddresses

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

        /** The domain for what a person typed, or null if it does not name a site. */
        fun domainFrom(input: String): String? = domainFromInput(input)
    }
}
