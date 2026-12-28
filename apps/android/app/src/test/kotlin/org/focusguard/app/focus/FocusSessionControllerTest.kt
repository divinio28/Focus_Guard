package org.focusguard.app.focus

import org.focusguard.engine.FocusFailure
import org.focusguard.engine.FocusPhase
import org.focusguard.engine.RustFocusSessionEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Drives the screen logic with the real Rust engine and a clock set by hand. */
class FocusSessionControllerTest {
    private class MemoryStorage(override var session: String? = null) : SessionStorage

    private val minute = 60_000L
    private var now = 1_000_000L
    private val storage = MemoryStorage()

    private fun controller() = FocusSessionController(RustFocusSessionEngine(), storage) { now }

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
        storage.session = "damaged"
        val state = controller().state.value
        assertNull(state.snapshot)
        assertEquals(FocusFailure.InvalidStoredSession, state.failure)
        assertNull(storage.session)
    }

    @Test
    fun `recovers when the clock restarts after a reboot`() {
        controller().start()
        now = 5
        val controller = controller()
        assertEquals(FocusFailure.ClockWentBackwards, controller.state.value.failure)

        controller.start()
        assertNull(controller.state.value.failure)
        assertEquals(FocusPhase.RUNNING, controller.state.value.snapshot?.phase)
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
