package org.focusguard.app.focus

import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Test

class TimeFormatTest {
    @Test
    fun `countdown reaches zero only when time is up`() {
        assertEquals("25:00", formatCountdown(1_500_000, Locale.FRENCH))
        assertEquals("24:59", formatCountdown(1_498_001 + 999, Locale.FRENCH))
        assertEquals("00:01", formatCountdown(1, Locale.ENGLISH))
        assertEquals("00:00", formatCountdown(0, Locale.ENGLISH))
        assertEquals("4:00:00", formatCountdown(14_400_000, Locale.ENGLISH))
    }

    @Test
    fun `minutes round in the honest direction`() {
        assertEquals(1, minutesLeft(1))
        assertEquals(2, minutesLeft(60_001))
        assertEquals(0, minutesDone(59_999))
        assertEquals(1, minutesDone(60_000))
    }
}
