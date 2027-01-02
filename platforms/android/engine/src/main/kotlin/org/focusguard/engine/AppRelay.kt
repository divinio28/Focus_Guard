package org.focusguard.engine

import java.io.Closeable
import org.focusguard.ffi.PacketRelay
import org.focusguard.ffi.RelayHost
import org.focusguard.ffi.startRelay
import org.focusguard.ffi.UpstreamQuery as FfiQuery

/** What the relay asks of the app. Called from the relay's own thread. */
interface RelayListener {
    /** Keeps a socket's traffic out of the VPN. */
    fun protect(socket: Int): Boolean

    /** Whether the app behind a connection may use the network. */
    fun allowed(
        tcp: Boolean,
        sourceIp: String,
        sourcePort: Int,
        destinationIp: String,
        destinationPort: Int,
    ): Boolean

    /** Sends a lookup to the network's DNS server, without waiting for it. */
    fun resolve(query: UpstreamQuery)

    /** The relay stopped by itself. */
    fun failed()
}

/** The relay of all traffic, used while apps are being cut. */
class AppRelay private constructor(private val relay: PacketRelay) : Closeable {
    /** What the relay's thread is doing, with its counts. No site and no app. */
    fun progress(): String = relay.progress()

    fun setRules(blocked: Set<String>, allowed: Set<String>, lists: List<ByteArray>) =
        relay.setRules(blocked.toList(), allowed.toList(), lists)

    fun answer(token: Long, answer: ByteArray?) = relay.answer(token.toULong(), answer)

    /** Cuts the open connections of apps that may no longer use the network. */
    fun recheck() = relay.recheck()

    fun sawWitness(name: String): Boolean = relay.sawWitness(name)

    override fun close() {
        relay.stop()
        relay.close()
    }

    companion object {
        /** The MTU the VPN must have. */
        const val MTU = 16_384

        /** Takes over the VPN's file descriptor. Null if the relay can't start. */
        fun start(
            tun: Int,
            listener: RelayListener,
            blocked: Set<String>,
            allowed: Set<String>,
            lists: List<ByteArray>,
            seed: Long,
        ): AppRelay? {
            val host =
                object : RelayHost {
                    override fun protect(socket: Int) = listener.protect(socket)

                    override fun allowed(
                        tcp: Boolean,
                        sourceIp: String,
                        sourcePort: UShort,
                        destinationIp: String,
                        destinationPort: UShort,
                    ) =
                        listener.allowed(
                            tcp,
                            sourceIp,
                            sourcePort.toInt(),
                            destinationIp,
                            destinationPort.toInt(),
                        )

                    override fun resolve(query: FfiQuery) =
                        listener.resolve(
                            UpstreamQuery(query.token.toLong(), query.message, query.tcp),
                        )

                    override fun failed() = listener.failed()
                }
            val relay =
                startRelay(tun, host, blocked.toList(), allowed.toList(), lists, seed.toULong())
            return relay?.let(::AppRelay)
        }
    }
}
