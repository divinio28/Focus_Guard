package org.focusguard.engine

import org.focusguard.ffi.FocusRecord
import org.focusguard.ffi.summarizeFocus

/** Focus time on one local day, as days since 1970-01-01. */
data class DayFocus(val day: Int, val focusedMs: Long)

/** [dailyMs] is oldest first and ends with today. */
data class FocusSummary(val dailyMs: List<Long>, val totalMs: Long, val daysGoalReached: Int)

/** Summaries computed by the Rust core. */
object FocusAnalytics {
    fun summarize(
        records: List<DayFocus>,
        today: Int,
        days: Int,
        goalMs: Long? = null,
    ): FocusSummary {
        val summary =
            summarizeFocus(
                records.map { FocusRecord(it.day, it.focusedMs.toULong()) },
                today,
                days.toUByte(),
                goalMs?.toULong(),
            )
        return FocusSummary(
            dailyMs = summary.dailyMs.map { it.toLong() },
            totalMs = summary.totalMs.toLong(),
            daysGoalReached = summary.daysGoalReached.toInt(),
        )
    }
}
