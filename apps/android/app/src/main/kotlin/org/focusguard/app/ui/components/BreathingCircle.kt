package org.focusguard.app.ui.components

import android.os.SystemClock
import android.provider.Settings
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import org.focusguard.app.R
import org.focusguard.engine.Breathing

private const val FRAME_MS = 50L
/** The circle never vanishes: this share of it stays when the lungs are empty. */
private const val EMPTY = 0.45f

/** Whether the user asked Android to remove animations. */
@Composable
fun animationsRemoved(): Boolean {
    val resolver = LocalContext.current.contentResolver
    return remember {
        Settings.Global.getFloat(resolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
    }
}

/**
 * A circle that grows while breathing in and shrinks while breathing out, counted from
 * [startedAt] on the elapsed-time clock. Without animations, it stays still and the seconds left
 * are written instead.
 */
@Composable
fun BreathingCircle(startedAt: Long) {
    val still = animationsRemoved()
    var now by remember { mutableLongStateOf(SystemClock.elapsedRealtime()) }
    LaunchedEffect(startedAt, still) {
        while (true) {
            now = SystemClock.elapsedRealtime()
            delay(if (still) 1_000L else FRAME_MS)
        }
    }
    val breath = Breathing.at(now - startedAt)
    val color = MaterialTheme.colorScheme.primary
    // Smaller on a low screen, so that the words below the circle stay in sight.
    val across = (LocalConfiguration.current.screenHeightDp * 3 / 10).coerceIn(96, 180).dp
    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Box(Modifier.size(across), contentAlignment = Alignment.Center) {
            // Drawn only: the words below say the same to a screen reader.
            Canvas(Modifier.size(across)) {
                val fill = if (still) 1f else EMPTY + (1f - EMPTY) * breath.fill
                drawCircle(color.copy(alpha = 0.25f), radius = size.minDimension / 2 * fill)
                drawCircle(color, radius = size.minDimension / 2 * EMPTY)
            }
        }
        Text(
            text = stringResource(if (breath.inhaling) R.string.sos_inhale else R.string.sos_exhale),
            style = MaterialTheme.typography.headlineMedium,
            // Spoken at each change, so that the eyes can stay closed.
            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
        )
        if (still) {
            MutedText(stringResource(R.string.sos_seconds, ((breath.leftMs + 999) / 1000).toInt()))
        }
    }
}
