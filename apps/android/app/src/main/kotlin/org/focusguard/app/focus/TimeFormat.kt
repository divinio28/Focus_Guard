package org.focusguard.app.focus

import java.util.Locale

private const val MS_PER_SECOND = 1_000L

/** Formats time left as `mm:ss` or `h:mm:ss`, reaching zero only when time is up. */
fun formatCountdown(remainingMs: Long, locale: Locale): String {
    val seconds = (remainingMs + MS_PER_SECOND - 1) / MS_PER_SECOND
    val hours = seconds / 3_600
    val minutes = seconds / 60 % 60
    return if (hours > 0) {
        String.format(locale, "%d:%02d:%02d", hours, minutes, seconds % 60)
    } else {
        String.format(locale, "%02d:%02d", minutes, seconds % 60)
    }
}

/** Minutes left, rounded up, so that a running session never reads "0 minutes". */
fun minutesLeft(remainingMs: Long): Int = ((remainingMs + 59_999) / 60_000).toInt()

/** Whole minutes done, rounded down, so that focus time is never overstated. */
fun minutesDone(elapsedMs: Long): Int = (elapsedMs / 60_000).toInt()
