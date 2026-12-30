package org.focusguard.app.protection

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class WitnessResultTest {
    @Test
    fun anUnansweredCheckOnAnUnsteadyNetworkSaysNothing() {
        // Nothing to go by: no alert, and protection is not called active either.
        assertNull(witnessResult(blocked = false, online = true, unsteady = true))
    }

    @Test
    fun aCheckNotRefusedOnASteadyNetworkIsReported() {
        assertEquals(false, witnessResult(blocked = false, online = true, unsteady = false))
    }

    @Test
    fun aRefusalCountsEvenOnAnUnsteadyNetwork() {
        assertEquals(true, witnessResult(blocked = true, online = true, unsteady = true))
    }

    @Test
    fun withoutANetworkNothingIsKnown() {
        assertNull(witnessResult(blocked = false, online = false, unsteady = false))
    }
}
