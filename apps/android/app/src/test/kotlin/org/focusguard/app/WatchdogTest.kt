package org.focusguard.app

import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import kotlin.concurrent.thread
import org.focusguard.app.protection.Upstream
import org.focusguard.app.protection.UpstreamHealth
import org.focusguard.app.protection.Verdict
import org.focusguard.app.protection.Watchdog
import org.focusguard.app.protection.filterAnswers
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

private val local = InetAddress.getByName("127.0.0.1")

class WatchdogTest {
    private val health = UpstreamHealth()
    private val watchdog = Watchdog(health)

    private fun fail(times: Int, askedAt: Long) = repeat(times) { health.unanswered(askedAt) }

    @Test
    fun `a filter with no server to ask is removed, once it lasts`() {
        assertEquals(Verdict.WAITING, watchdog.judge(true, true, 0, noServers = true))
        assertEquals(Verdict.WAITING, watchdog.judge(true, true, 4_000, noServers = true))
        assertEquals(Verdict.REMOVE_NO_SERVERS, watchdog.judge(true, true, 8_000, noServers = true))
    }

    @Test
    fun `a change of network is not taken for a lack of servers`() {
        repeat(5) {
            assertEquals(Verdict.WAITING, watchdog.judge(true, true, it * 8_000L, noServers = true))
            assertEquals(Verdict.FINE, watchdog.judge(true, true, it * 8_000L + 4_000))
        }
    }

    @Test
    fun `a filter that answers is left alone`() {
        repeat(20) { assertEquals(Verdict.FINE, watchdog.judge(true, true, it * 4_000L)) }
    }

    @Test
    fun `a frozen filter is removed after two silent checks, whatever the network`() {
        assertEquals(Verdict.FINE, watchdog.judge(false, false, 0))
        assertEquals(Verdict.REMOVE, watchdog.judge(false, false, 4_000))
    }

    @Test
    fun `mute servers on a network still judged working get the filter removed`() {
        fail(2, 0)
        assertEquals(Verdict.CHECK_NETWORK, watchdog.judge(true, true, 8_000))
        fail(1, 2_000)
        assertEquals(Verdict.WAITING, watchdog.judge(true, true, 20_000))
        // Asked a second time, halfway.
        assertEquals(Verdict.CHECK_NETWORK, watchdog.judge(true, true, 28_000))
        fail(1, 30_000)
        // A network cut for half a minute must not get the filter removed.
        assertEquals(Verdict.WAITING, watchdog.judge(true, true, 38_000))
        assertEquals(Verdict.REMOVE, watchdog.judge(true, true, 48_000))
    }

    @Test
    fun `a short stall on an idle phone does not get the filter removed`() {
        fail(3, 0)
        assertEquals(Verdict.CHECK_NETWORK, watchdog.judge(true, true, 8_000))
        assertEquals(Verdict.CHECK_NETWORK, watchdog.judge(true, true, 28_000))
        // Nothing has been asked since: nothing shows that the silence goes on.
        assertEquals(Verdict.FINE, watchdog.judge(true, true, 48_000))
        assertEquals(Verdict.FINE, watchdog.judge(true, true, 80_000))
    }

    @Test
    fun `an old silence is not shown as waiting`() {
        fail(2, 0)
        assertEquals(Verdict.CHECK_NETWORK, watchdog.judge(true, true, 8_000))
        assertEquals(Verdict.WAITING, watchdog.judge(true, true, 12_000))
        assertEquals(Verdict.CHECK_NETWORK, watchdog.judge(true, true, 28_000))
        assertEquals(Verdict.FINE, watchdog.judge(true, true, 40_000))
    }

    @Test
    fun `a network judged broken keeps the filter and waits`() {
        fail(2, 0)
        assertEquals(Verdict.CHECK_NETWORK, watchdog.judge(true, true, 8_000))
        fail(5, 8_000)
        repeat(10) { assertEquals(Verdict.WAITING, watchdog.judge(true, false, 12_000 + it * 4_000L)) }
    }

    @Test
    fun `failures from a broken network are not held against the filter once it is back`() {
        fail(5, 0)
        assertEquals(Verdict.WAITING, watchdog.judge(true, false, 20_000))
        // Nothing is being waited for any more, even before the next answer.
        assertEquals(Verdict.FINE, watchdog.judge(true, true, 60_000))
        assertEquals(Verdict.FINE, watchdog.judge(true, true, 90_000))
    }

    @Test
    fun `an old verdict is asked for again before the filter is blamed`() {
        fail(2, 0)
        assertEquals(Verdict.CHECK_NETWORK, watchdog.judge(true, true, 8_000))
        fail(1, 100_000)
        assertEquals(Verdict.CHECK_NETWORK, watchdog.judge(true, true, 110_000))
    }

    @Test
    fun `an answer ends the waiting`() {
        fail(3, 0)
        assertEquals(Verdict.WAITING, watchdog.judge(true, false, 10_000))
        health.answered()
        assertEquals(Verdict.FINE, watchdog.judge(true, false, 40_000))
    }

    @Test
    fun `lookups are sent again and give up only after their patience`() {
        DatagramSocket(0, local).use { mute ->
            val upstream =
                Upstream(
                    { listOf(local) },
                    port = mute.localPort,
                    patienceMs = 300,
                    resendMs = 50,
                    health = health,
                ) { 0L }
            assertNull(upstream.ask(ByteArray(12), tcp = false))
            mute.soTimeout = 100
            repeat(3) { mute.receive(DatagramPacket(ByteArray(64), 64)) }
        }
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
