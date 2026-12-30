package org.focusguard.app.protection

import java.io.DataInputStream
import java.io.IOException
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.net.SocketTimeoutException

private const val DNS_PORT = 53
/** How long a question waits for its answer: a slow mobile network can take several seconds. */
private const val PATIENCE_MS = 8_000
/** A question with no answer yet is sent again, to the next server, after this long. */
private const val RESEND_MS = 2_000
private const val SENDS = 3
private const val TCP_TIMEOUT_MS = 4_000
private const val MAX_SERVERS = 3
private const val MAX_MESSAGE = 65535

/**
 * Sends a query to the network's own DNS servers, and again while no answer comes, so that a
 * lost packet or a slow network does not lose the lookup. No other server is ever asked, and
 * nothing is logged.
 *
 * [prepare] and [prepareTcp] keep the socket out of the VPN and on the right network.
 */
class Upstream(
    private val servers: () -> List<InetAddress>,
    private val prepare: (DatagramSocket) -> Unit = {},
    private val prepareTcp: (Socket) -> Unit = {},
    private val port: Int = DNS_PORT,
    private val patienceMs: Int = PATIENCE_MS,
    private val resendMs: Int = RESEND_MS,
    val health: UpstreamHealth = UpstreamHealth(),
    private val now: () -> Long = { System.nanoTime() / 1_000_000 },
) {
    /** The first answer, or null if no server gave one. */
    fun ask(message: ByteArray, tcp: Boolean): ByteArray? {
        val askedAt = now()
        val asked = servers().take(MAX_SERVERS)
        val answer =
            if (tcp) {
                asked.firstNotNullOfOrNull { attempt { overTcp(it, message) } }
            } else {
                attempt { overUdp(asked, message) }
            }
        if (answer == null) health.unanswered(askedAt) else health.answered()
        return answer
    }

    private fun attempt(exchange: () -> ByteArray?): ByteArray? =
        try {
            exchange()
        } catch (error: IOException) {
            null
        }

    private fun overUdp(asked: List<InetAddress>, message: ByteArray): ByteArray? {
        if (asked.isEmpty()) return null
        return DatagramSocket().use { socket ->
            prepare(socket)
            val start = System.nanoTime()
            val answer = DatagramPacket(ByteArray(MAX_MESSAGE), MAX_MESSAGE)
            var sent = 0
            var reachable = 0
            while (true) {
                val elapsed = ((System.nanoTime() - start) / 1_000_000).toInt()
                if (elapsed >= patienceMs) break
                if (sent < SENDS && elapsed >= sent * resendMs) {
                    val server = asked[sent++ % asked.size]
                    try {
                        socket.send(DatagramPacket(message, message.size, server, port))
                        reachable++
                    } catch (error: IOException) {
                        // No route to this one: the others are still tried.
                    }
                    // Every server was refused at once: nothing will come.
                    if (reachable == 0 && sent >= asked.size) break
                    continue
                }
                val next = if (sent < SENDS) minOf(sent * resendMs, patienceMs) else patienceMs
                socket.soTimeout = maxOf(1, next - elapsed)
                try {
                    socket.receive(answer)
                } catch (error: SocketTimeoutException) {
                    continue
                }
                // Only what a server that was asked sends back counts.
                if (answer.port == port && answer.address in asked) {
                    return@use answer.data.copyOf(answer.length)
                }
                answer.length = MAX_MESSAGE
            }
            null
        }
    }

    private fun overTcp(server: InetAddress, message: ByteArray): ByteArray =
        Socket().use { socket ->
            // Binding creates the file descriptor that protecting the socket needs.
            socket.bind(null)
            prepareTcp(socket)
            socket.soTimeout = minOf(patienceMs, TCP_TIMEOUT_MS)
            socket.connect(InetSocketAddress(server, port), minOf(patienceMs, TCP_TIMEOUT_MS))
            val length = byteArrayOf((message.size shr 8).toByte(), message.size.toByte())
            socket.getOutputStream().apply {
                write(length + message)
                flush()
            }
            val input = DataInputStream(socket.getInputStream())
            ByteArray(input.readUnsignedShort()).also(input::readFully)
        }
}
