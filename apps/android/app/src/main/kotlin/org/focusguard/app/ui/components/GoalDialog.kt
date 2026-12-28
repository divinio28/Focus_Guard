package org.focusguard.app.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedIconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import org.focusguard.app.R

private const val STEP = 15
private const val MAX = 12 * 60
private const val DEFAULT = 60

private const val MS_PER_MINUTE = 60_000L

/** Sets, changes or removes the daily goal, by quarters of an hour. */
@Composable
fun GoalDialog(current: Int?, onSave: (Int?) -> Unit, onDismiss: () -> Unit) {
    var minutes by rememberSaveable { mutableIntStateOf(current ?: DEFAULT) }
    val less = stringResource(R.string.goal_less)
    val more = stringResource(R.string.goal_more)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.goal_title)) },
        text = {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                OutlinedIconButton(
                    onClick = { minutes = (minutes - STEP).coerceAtLeast(STEP) },
                    modifier = Modifier.semantics { contentDescription = less },
                ) {
                    Text("−", Modifier.clearAndSetSemantics {})
                }
                Text(
                    text = durationText(minutes * MS_PER_MINUTE),
                    style = MaterialTheme.typography.headlineMedium,
                    textAlign = TextAlign.Center,
                    modifier =
                        Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite },
                )
                OutlinedIconButton(
                    onClick = { minutes = (minutes + STEP).coerceAtMost(MAX) },
                    modifier = Modifier.semantics { contentDescription = more },
                ) {
                    Text("+", Modifier.clearAndSetSemantics {})
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onSave(minutes) }) { Text(stringResource(R.string.save)) }
        },
        dismissButton = {
            Row(horizontalArrangement = Arrangement.End) {
                if (current != null) {
                    TextButton(onClick = { onSave(null) }) {
                        Text(stringResource(R.string.goal_remove))
                    }
                }
                TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
            }
        },
    )
}
