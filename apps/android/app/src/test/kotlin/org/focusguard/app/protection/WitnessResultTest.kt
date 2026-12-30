package org.focusguard.app.protection

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class WitnessResultTest {
    private val witness = WitnessJudge()

    private fun check(
        blocked: Boolean,
        now: Long,
        online: Boolean = true,
        unsteady: Boolean = false,
    ) = witness.judge(blocked, online, unsteady, now)

    @Test
    fun anUnansweredCheckOnAnUnsteadyNetworkSaysNothing() {
        // Nothing to go by: no alert, and protection is not called active either.
        assertNull(check(blocked = false, now = 0, unsteady = true))
        assertNull(check(blocked = false, now = CONFIRM_AFTER_MS, unsteady = true))
    }

    @Test
    fun aCheckThatEndsJustAfterASilenceSaysNothing() {
        assertNull(check(blocked = false, now = 0))
    }

    @Test
    fun aMissingRefusalThatHoldsIsReported() {
        check(blocked = false, now = 0)
        assertEquals(false, check(blocked = false, now = CONFIRM_AFTER_MS))
    }

    @Test
    fun aRefusalOrASilenceStartsTheWaitAgain() {
        check(blocked = false, now = 0)
        assertEquals(true, check(blocked = true, now = 1, unsteady = true))
        assertNull(check(blocked = false, now = CONFIRM_AFTER_MS))
        witness.reset()
        assertNull(check(blocked = false, now = 2 * CONFIRM_AFTER_MS))
    }

    @Test
    fun withoutANetworkNothingIsKnown() {
        assertNull(check(blocked = false, now = 0, online = false))
    }
}
