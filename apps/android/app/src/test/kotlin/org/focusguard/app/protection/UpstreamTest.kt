package org.focusguard.app.protection

import java.io.DataInputStream
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.ServerSocket
import kotlin.concurrent.thread
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertNull
import org.junit.Test

class UpstreamTest {
    private val local = InetAddress.getByName("127.0.0.1")
    private val query = byteArrayOf(0, 7, 1, 0, 0, 1)

    @Test
    fun `returns what the server answers over UDP`() {
        DatagramSocket(0, local).use { server ->
            thread {
                val received = DatagramPacket(ByteArray(512), 512)
                server.receive(received)
                received.setData(received.data.copyOf(received.length) + 42)
                server.send(received)
            }
            val upstream = Upstream(servers = { listOf(local) }, port = server.localPort)

            assertArrayEquals(query + 42, upstream.ask(query, tcp = false))
        }
    }

    @Test
    fun `returns what the server answers over TCP`() {
        ServerSocket(0, 1, local).use { server ->
            thread {
                server.accept().use { client ->
                    val input = DataInputStream(client.getInputStream())
                    val received = ByteArray(input.readUnsignedShort()).also(input::readFully)
                    val answer = received + 42
                    client.getOutputStream().write(byteArrayOf(0, answer.size.toByte()) + answer)
                }
            }
            val upstream = Upstream(servers = { listOf(local) }, port = server.localPort)

            assertArrayEquals(query + 42, upstream.ask(query, tcp = true))
        }
    }

    @Test
    fun `gives up when no server answers`() {
        DatagramSocket(0, local).use { silent ->
            val upstream =
                Upstream(servers = { listOf(local) }, port = silent.localPort, patienceMs = 100)

            assertNull(upstream.ask(query, tcp = false))
        }
        assertNull(Upstream(servers = { emptyList() }).ask(query, tcp = false))
    }
}
