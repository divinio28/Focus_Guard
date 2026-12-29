package org.focusguard.app.focus

import org.focusguard.app.history.SessionRecord
import org.focusguard.engine.FocusFailure
import org.focusguard.engine.FocusPhase
import org.focusguard.engine.RustFocusSessionEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Drives the screen logic with the real Rust engine and a clock set by hand. */
class FocusSessionControllerTest {
    private class MemoryStorage(override var session: StoredSession? = null) : SessionStorage

    private val minute = 60_000L
    private var now = 1_000_000L
    private var boot = 1
    private var day = 20_000
    private var ids = 0
    private val storage = MemoryStorage()
    private val device =
        Device(
            clock = { now },
            wallClock = { now },
            today = { day },
            bootCount = { boot },
            newId = { "session-${++ids}" },
        )

    private val history = mutableListOf<SessionRecord>()

    private class FakeAlarm : SessionAlarm {
        var at: Long? = null

        override fun schedule(id: String, atElapsedMs: Long) {
            at = atElapsedMs
        }

        override fun cancel() {
            at = null
        }
    }

    private val alarm = FakeAlarm()

    private fun controller() =
        FocusSessionController(RustFocusSessionEngine(), storage, device, alarm) { history += it }

    private fun ring(id: String = "session-1") =
        sessionEndedByAlarm(id, RustFocusSessionEngine(), storage, device, alarm)

    @Test
    fun `the alarm follows start, pause, resume and end`() {
        val controller = controller()
        controller.start()
        assertEquals(now + 25 * minute, alarm.at)

        now += 5 * minute
        controller.pause()
        assertNull(alarm.at)

        now += 60 * minute
        controller.resume()
        assertEquals(now + 20 * minute, alarm.at)

        controller.end()
        assertNull(alarm.at)
    }

    @Test
    fun `opening the app sets the alarm of a running session again`() {
        controller().start()
        val due = alarm.at
        alarm.cancel() // A forced stop removes it.
        now += minute
        controller()
        assertEquals(due, alarm.at)
    }

    @Test
    fun `the alarm reports the session that ran out`() {
        controller().start()
        now += 25 * minute
        assertEquals(25 * minute, ring()?.snapshot?.elapsedMs)
    }

    @Test
    fun `an early alarm is set again and a stale one does nothing`() {
        controller().start()
        now += 24 * minute
        alarm.cancel()
        assertNull(ring())
        assertEquals(now + minute, alarm.at)

        now += minute
        assertNull(ring("another session"))
        boot += 1
        assertNull(ring())
    }

    @Test
    fun `a completed session enters the history once`() {
        val controller = controller()
        controller.start()
        now += 25 * minute
        controller.refresh()
        controller.refresh()
        controller()
        assertEquals(
            listOf(SessionRecord("session-1", 20_000, 1_000_000, 25 * minute, 25 * minute)),
            history,
        )
    }

    @Test
    fun `a session ended early enters the history with the time focused`() {
        val controller = controller()
        controller.start()
        now += 3 * minute
        controller.end()
        controller.dismiss()
        assertEquals(listOf(3 * minute), history.map { it.focusedMs })
    }

    @Test
    fun `a session finished while the app was closed is recorded when it opens`() {
        controller().start()
        now += 90 * minute
        controller()
        assertEquals(listOf(25 * minute), history.map { it.focusedMs })
    }

    @Test
    fun `a session that ran out before the last save is recorded after a restart`() {
        controller().start()
        storage.session = storage.session?.copy(savedAtMs = now + 30 * minute)
        restart()
        assertNull(controller().state.value.snapshot)
        assertEquals(listOf(25 * minute), history.map { it.focusedMs })
    }

    @Test
    fun `runs a session to completion`() {
        val controller = controller()
        controller.select(15)
        controller.start()
        assertEquals(FocusPhase.RUNNING, controller.state.value.snapshot?.phase)

        now += 15 * minute
        controller.refresh()
        assertEquals(FocusPhase.COMPLETED, controller.state.value.snapshot?.phase)

        controller.dismiss()
        assertNull(controller.state.value.snapshot)
        assertNull(storage.session)
    }

    @Test
    fun `pausing stops the count`() {
        val controller = controller()
        controller.start()
        now += 5 * minute
        controller.pause()
        now += 60 * minute
        controller.resume()
        now += minute
        controller.refresh()
        assertEquals(6 * minute, controller.state.value.snapshot?.elapsedMs)
    }

    @Test
    fun `restores a running session after process death`() {
        controller().start()
        now += 10 * minute
        val snapshot = controller().state.value.snapshot
        assertEquals(FocusPhase.RUNNING, snapshot?.phase)
        assertEquals(10 * minute, snapshot?.elapsedMs)
    }

    @Test
    fun `drops a session it cannot restore and says so`() {
        storage.session = StoredSession("x", "damaged", day, 0, boot, 0)
        val state = controller().state.value
        assertNull(state.snapshot)
        assertEquals(FocusFailure.InvalidStoredSession, state.failure)
        assertNull(storage.session)
    }

    @Test
    fun `a restart pauses the session with the time saved until then`() {
        val before = controller()
        before.start()
        now += 3 * minute
        before.refresh() // The minute checkpoint.
        now += 30_000 // Never saved.

        restart()
        val controller = controller()
        assertEquals(FocusPhase.PAUSED, controller.state.value.snapshot?.phase)
        assertEquals(3 * minute, controller.state.value.snapshot?.elapsedMs)
        assertEquals(true, controller.state.value.pausedByRestart)

        controller.resume()
        assertEquals(FocusPhase.RUNNING, controller.state.value.snapshot?.phase)
        assertEquals(false, controller.state.value.pausedByRestart)
    }

    @Test
    fun `going to the background saves the time focused so far`() {
        val before = controller()
        before.start()
        now += 90_000
        before.checkpoint()

        restart()
        assertEquals(90_000L, controller().state.value.snapshot?.elapsedMs)
    }

    @Test
    fun `the restart notice survives closing the app`() {
        controller().start()
        restart()
        controller()
        assertEquals(true, controller().state.value.pausedByRestart)
    }

    @Test
    fun `a session keeps the day it started on`() {
        val controller = controller()
        controller.start()
        day += 1 // Midnight, or a flight to another time zone.
        now += minute
        controller.pause()
        assertEquals(20_000, storage.session?.day)
    }

    /** The monotonic clock starts again from zero and the boot count goes up. */
    private fun restart() {
        boot += 1
        now = 5_000
    }

    @Test
    fun `pausing just after completion only shows the completed session`() {
        val controller = controller()
        controller.start()
        now += 25 * minute
        controller.pause()
        assertEquals(FocusPhase.COMPLETED, controller.state.value.snapshot?.phase)
        assertNull(controller.state.value.failure)
    }

    @Test
    fun `ending just after completion only shows the completed session`() {
        val controller = controller()
        controller.start()
        now += 25 * minute
        controller.end()
        assertEquals(FocusPhase.COMPLETED, controller.state.value.snapshot?.phase)
        assertNull(controller.state.value.failure)
    }

    @Test
    fun `an action the running session refuses is still reported`() {
        val controller = controller()
        controller.start()
        controller.resume()
        assertEquals(
            FocusFailure.ActionNotPossible(FocusPhase.RUNNING),
            controller.state.value.failure,
        )
    }

    @Test
    fun `ending early keeps the focused time`() {
        val controller = controller()
        controller.start()
        now += 3 * minute
        controller.end()
        assertEquals(FocusPhase.ENDED_EARLY, controller.state.value.snapshot?.phase)
        assertEquals(3 * minute, controller.state.value.snapshot?.elapsedMs)
    }

    @Test
    fun `durations move by five minutes and stay in range`() {
        val controller = controller()
        fun selected() = controller.state.value.selectedMinutes

        assertEquals(25, selected())
        controller.lengthen()
        assertEquals(30, selected())
        repeat(10) { controller.shorten() }
        assertEquals(1, selected())
        controller.lengthen()
        assertEquals(5, selected())
        repeat(100) { controller.lengthen() }
        assertEquals(240, selected())
        controller.shorten()
        assertEquals(235, selected())
    }
}
