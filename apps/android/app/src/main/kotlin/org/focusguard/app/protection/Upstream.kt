package org.focusguard.app.protection

import java.io.DataInputStream
import java.io.IOException
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket

private const val DNS_PORT = 53
private const val TIMEOUT_MS = 2500
private const val MAX_SERVERS = 3
private const val MAX_MESSAGE = 65535

/**
 * Sends a query to the network's own DNS servers, one after the other. No other server is ever
 * asked, and nothing is logged.
 *
 * [prepare] and [prepareTcp] keep the socket out of the VPN and on the right network.
 */
class Upstream(
    private val servers: () -> List<InetAddress>,
    private val prepare: (DatagramSocket) -> Unit = {},
    private val prepareTcp: (Socket) -> Unit = {},
    private val port: Int = DNS_PORT,
    private val timeoutMs: Int = TIMEOUT_MS,
    val health: UpstreamHealth = UpstreamHealth(),
    private val now: () -> Long = { System.nanoTime() / 1_000_000 },
) {
    /** The first answer, or null if no server gave one. */
    fun ask(message: ByteArray, tcp: Boolean): ByteArray? {
        val askedAt = now()
        val answer =
            servers().take(MAX_SERVERS).firstNotNullOfOrNull { server ->
                try {
                    if (tcp) overTcp(server, message) else overUdp(server, message)
                } catch (error: IOException) {
                    null
                }
            }
        if (answer == null) health.unanswered(askedAt) else health.answered()
        return answer
    }

    private fun overUdp(server: InetAddress, message: ByteArray): ByteArray =
        DatagramSocket().use { socket ->
            prepare(socket)
            socket.soTimeout = timeoutMs
            // Connected, so that only this server's datagrams are received.
            socket.connect(server, port)
            socket.send(DatagramPacket(message, message.size))
            val answer = DatagramPacket(ByteArray(MAX_MESSAGE), MAX_MESSAGE)
            socket.receive(answer)
            answer.data.copyOf(answer.length)
        }

    private fun overTcp(server: InetAddress, message: ByteArray): ByteArray =
        Socket().use { socket ->
            // Binding creates the file descriptor that protecting the socket needs.
            socket.bind(null)
            prepareTcp(socket)
            socket.soTimeout = timeoutMs
            socket.connect(InetSocketAddress(server, port), timeoutMs)
            val length = byteArrayOf((message.size shr 8).toByte(), message.size.toByte())
            socket.getOutputStream().apply {
                write(length + message)
                flush()
            }
            val input = DataInputStream(socket.getInputStream())
            ByteArray(input.readUnsignedShort()).also(input::readFully)
        }
}
