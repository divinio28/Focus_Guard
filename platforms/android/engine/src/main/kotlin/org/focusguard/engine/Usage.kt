package org.focusguard.engine

import org.focusguard.ffi.UsageChange as CoreChange
import org.focusguard.ffi.UsageKind as CoreKind
import org.focusguard.ffi.reminderDue
import org.focusguard.ffi.usageToday

enum class UsageKind { OPENED, LEFT, SCREEN_OFF }

/** One change Android saw: [app] and [screen] are empty when the display went dark. */
data class UsageChange(val app: String, val screen: String, val atMs: Long, val kind: UsageKind)

/** The app at the front, if any, and the time spent in each one since the start of the day. */
data class UsageToday(val front: String?, val totals: Map<String, Long>)

/** Computed by the Rust core. */
object Usage {
    fun today(changes: List<UsageChange>, fromMs: Long, nowMs: Long): UsageToday {
        val core =
            usageToday(
                changes.map {
                    CoreChange(it.app, it.screen, it.atMs.toULong(), it.kind.core())
                },
                fromMs.toULong(),
                nowMs.toULong(),
            )
        return UsageToday(core.front, core.totals.associate { it.app to it.usedMs.toLong() })
    }

    /** Without hours, both of [fromMinute] and [toMinute] are null. */
    fun reminderDue(
        limitMs: Long,
        fromMinute: Int?,
        toMinute: Int?,
        minuteOfDay: Int,
        usedMs: Long,
    ): Boolean =
        reminderDue(
            limitMs.toULong(),
            fromMinute?.toUShort(),
            toMinute?.toUShort(),
            minuteOfDay.toUShort(),
            usedMs.toULong(),
        )

    private fun UsageKind.core() =
        when (this) {
            UsageKind.OPENED -> CoreKind.OPENED
            UsageKind.LEFT -> CoreKind.LEFT
            UsageKind.SCREEN_OFF -> CoreKind.SCREEN_OFF
        }
}
