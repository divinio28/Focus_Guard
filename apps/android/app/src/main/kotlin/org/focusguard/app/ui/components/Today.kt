package org.focusguard.app.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import java.time.LocalDate
import kotlinx.coroutines.delay
import org.focusguard.app.R
import org.focusguard.app.focus.minutesDone

private fun epochDay() = LocalDate.now().toEpochDay().toInt()

/** The local day, kept current: the app can stay open past midnight. */
@Composable
fun rememberToday(): Int {
    var today by remember { mutableIntStateOf(epochDay()) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                today = epochDay()
                delay(30_000)
            }
        }
    }
    return today
}

/** Focus time in words, rounded down so that it is never overstated. */
@Composable
fun durationText(ms: Long): String {
    val minutes = minutesDone(ms)
    return when {
        ms > 0 && minutes == 0 -> stringResource(R.string.duration_under_minute)
        minutes < 60 -> stringResource(R.string.duration_minutes, minutes)
        else -> stringResource(R.string.duration_hours, minutes / 60, minutes % 60)
    }
}
