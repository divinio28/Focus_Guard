package org.focusguard.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

/** Calls the real Rust library through UniFFI and JNA. Nothing is mocked. */
class RustFocusSessionEngineTest {
    private val engine = RustFocusSessionEngine()
    private val minute = 60_000L

    @Test
    fun `a session makes the round trip through Rust`() {
        val session = engine.start(plannedMs = 25 * minute, nowMs = 1_000)

        assertEquals(
            FocusSnapshot(FocusPhase.RUNNING, 25 * minute, 10 * minute, 15 * minute),
            engine.snapshot(session, 1_000 + 10 * minute),
        )
        assertEquals(
            FocusPhase.COMPLETED,
            engine.snapshot(session, 1_000 + 25 * minute).phase,
        )
    }

    @Test
    fun `paused time is not counted`() {
        val paused = engine.pause(engine.start(25 * minute, 0), 5 * minute)
        assertEquals(FocusPhase.PAUSED, engine.snapshot(paused, 90 * minute).phase)

        val resumed = engine.resume(paused, 100 * minute)
        assertEquals(6 * minute, engine.snapshot(resumed, 101 * minute).elapsedMs)
    }

    @Test
    fun `ending early keeps the focused time`() {
        val ended = engine.end(engine.start(25 * minute, 0), 3 * minute)
        val snapshot = engine.snapshot(ended, 50 * minute)
        assertEquals(FocusPhase.ENDED_EARLY, snapshot.phase)
        assertEquals(3 * minute, snapshot.elapsedMs)
    }

    @Test
    fun `a session survives storage`() {
        val session = engine.start(25 * minute, 42)
        assertEquals(session, engine.decode(engine.encode(session)))
    }

    @Test
    fun `Rust errors arrive as structured failures`() {
        assertFailure(FocusFailure.DurationOutOfRange(minute, 240 * minute)) {
            engine.start(0, 0)
        }
        assertFailure(FocusFailure.ActionNotPossible(FocusPhase.RUNNING)) {
            engine.resume(engine.start(minute, 0), 1)
        }
        assertFailure(FocusFailure.ClockWentBackwards) {
            engine.snapshot(engine.start(minute, 10), 9)
        }
        assertFailure(FocusFailure.InvalidStoredSession) { engine.decode("not a session") }
    }

    @Test
    fun `limits come from the core`() {
        assertEquals(minute..240 * minute, engine.durationRangeMs)
    }

    @Test
    fun `negative times are refused before reaching Rust`() {
        assertThrows(IllegalArgumentException::class.java) { engine.start(-1, 0) }
    }

    private fun assertFailure(expected: FocusFailure, block: () -> Unit) {
        val error = assertThrows(FocusEngineException::class.java) { block() }
        assertEquals(expected, error.failure)
    }
}
