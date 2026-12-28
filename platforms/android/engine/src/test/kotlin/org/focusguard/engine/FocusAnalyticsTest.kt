package org.focusguard.engine

import org.junit.Assert.assertEquals
import org.junit.Test

class FocusAnalyticsTest {
    @Test
    fun `a week of records makes the round trip through Rust`() {
        val records = listOf(DayFocus(100, 60_000), DayFocus(100, 60_000), DayFocus(93, 9_000))
        assertEquals(
            FocusSummary(listOf(0, 0, 0, 0, 0, 0, 120_000), 120_000, 1),
            FocusAnalytics.summarize(records, today = 100, days = 7, goalMs = 120_000),
        )
    }
}
