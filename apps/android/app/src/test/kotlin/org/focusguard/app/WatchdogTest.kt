package org.focusguard.app

import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import kotlin.concurrent.thread
import org.focusguard.app.protection.Upstream
import org.focusguard.app.protection.UpstreamHealth
import org.focusguard.app.protection.Watchdog
import org.focusguard.app.protection.filterAnswers
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

private val local = InetAddress.getByName("127.0.0.1")

class WatchdogTest {
    private val health = UpstreamHealth()
    private val watchdog = Watchdog(health)

    @Test
    fun `a filter that answers is left alone`() {
        repeat(20) { assertFalse(watchdog.stalled(true, true, it * 4_000L)) }
    }

    @Test
    fun `a frozen filter is given up after two silent checks`() {
        assertFalse(watchdog.stalled(false, true, 0))
        assertTrue(watchdog.stalled(false, true, 7_000))
    }

    @Test
    fun `silence without a network says nothing`() {
        assertFalse(watchdog.stalled(false, true, 0))
        assertFalse(watchdog.stalled(false, false, 7_000))
        assertFalse(watchdog.stalled(false, true, 14_000))
    }

    @Test
    fun `mute DNS servers are given up after ten seconds of failures`() {
        val mute = DatagramSocket(0, local)
        mute.use {
            var now = 0L
            val upstream =
                Upstream({ listOf(local) }, port = it.localPort, timeoutMs = 50, health = health) {
                    now
                }
            repeat(3) { _ -> upstream.ask(ByteArray(12), tcp = false) }
            assertFalse(watchdog.stalled(true, true, 9_000))
            now = 9_000
            assertTrue(watchdog.stalled(true, true, 10_000))
        }
    }

    @Test
    fun `one answer forgets the failures before it`() {
        repeat(5) { health.unanswered(0) }
        health.answered()
        assertFalse(health.stalled(60_000))
    }

    @Test
    fun `the check hears a filter that answers, and only that one`() {
        DatagramSocket(0, local).use { server ->
            val answering = thread {
                val question = DatagramPacket(ByteArray(512), 512)
                server.receive(question)
                server.send(question)
            }
            assertTrue(filterAnswers("127.0.0.1", "w-1.focus-guard.invalid", server.localPort))
            answering.join()
            assertFalse(filterAnswers("127.0.0.1", "w-2.focus-guard.invalid", server.localPort))
        }
    }
}
