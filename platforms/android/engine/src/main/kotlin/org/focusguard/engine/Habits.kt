package org.focusguard.engine

import org.focusguard.ffi.DayAnswer as CoreDayAnswer
import org.focusguard.ffi.commitmentTitle
import org.focusguard.ffi.habitProgress

/** What the user answered for one local day, counted since 1970-01-01. */
data class DayAnswer(val day: Int, val kept: Boolean)

/** [kept] out of [recorded] days with an answer. Days without one are not failures. */
data class HabitProgress(val kept: Int, val recorded: Int)

object Habits {
    /** The title as it is stored, or null when it is blank. */
    fun title(written: String): String? = commitmentTitle(written)

    /** Over the [days] days that end with [today]. */
    fun progress(answers: List<DayAnswer>, today: Int, days: Int): HabitProgress {
        val core =
            habitProgress(
                answers.map { CoreDayAnswer(it.day, it.kept) },
                today,
                days.toUShort(),
            )
        return HabitProgress(core.kept.toInt(), core.recorded.toInt())
    }
}
