package org.focusguard.app.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.unit.dp
import org.focusguard.app.R
import org.focusguard.app.focus.formatCountdown
import org.focusguard.app.focus.minutesLeft
import org.focusguard.engine.FocusSnapshot

/** Time left, as a number and as a ring that fills up. */
@Composable
fun CountdownRing(snapshot: FocusSnapshot, modifier: Modifier = Modifier) {
    val left = minutesLeft(snapshot.remainingMs)
    // Changes once a minute, so screen readers are not flooded every second.
    val description = pluralStringResource(R.plurals.focus_minutes_left, left, left)
    val track = MaterialTheme.colorScheme.surfaceContainer
    val progress = MaterialTheme.colorScheme.primary
    Box(
        contentAlignment = Alignment.Center,
        modifier =
            modifier
                .widthIn(max = 300.dp)
                .fillMaxWidth()
                .aspectRatio(1f)
                .clearAndSetSemantics { contentDescription = description },
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val width = 10.dp.toPx()
            val stroke = Stroke(width = width, cap = StrokeCap.Round)
            val topLeft = Offset(width / 2, width / 2)
            val arc = Size(size.width - width, size.height - width)
            drawArc(track, 0f, 360f, false, topLeft, arc, style = stroke)
            val sweep = 360f * snapshot.elapsedMs / snapshot.plannedMs
            drawArc(progress, -90f, sweep, false, topLeft, arc, style = stroke)
        }
        Text(
            text = formatCountdown(snapshot.remainingMs, LocalConfiguration.current.locales[0]),
            style = MaterialTheme.typography.displayLarge,
            maxLines = 1,
        )
    }
}
