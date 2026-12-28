package org.focusguard.app.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedIconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import org.focusguard.app.R
import org.focusguard.app.focus.FocusSessionController
import org.focusguard.app.focus.FocusState
import org.focusguard.app.ui.components.CountdownRing
import org.focusguard.app.ui.components.Heading
import org.focusguard.app.ui.components.MutedText
import org.focusguard.app.ui.components.Page
import org.focusguard.app.ui.components.PrimaryButton
import org.focusguard.app.ui.components.SecondaryButton
import org.focusguard.engine.FocusFailure
import org.focusguard.engine.FocusPhase
import org.focusguard.engine.FocusSnapshot

private val presets = listOf(15, 25, 45, 60)

@Composable
fun FocusScreen(state: FocusState, controller: FocusSessionController) {
    Page {
        Heading(stringResource(R.string.focus_title))
        state.failure?.let { failure ->
            Text(
                text = failureMessage(failure),
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            )
        }
        val snapshot = state.snapshot
        when (snapshot?.phase) {
            null -> DurationPicker(state, controller)
            FocusPhase.RUNNING, FocusPhase.PAUSED -> ActiveSession(snapshot, controller)
            FocusPhase.COMPLETED, FocusPhase.ENDED_EARLY ->
                FinishedSession(snapshot, controller::dismiss)
        }
    }
}

@Composable
private fun DurationPicker(state: FocusState, controller: FocusSessionController) {
    MutedText(stringResource(R.string.focus_choose_duration))
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        StepButton("−", stringResource(R.string.focus_shorter), controller::shorten)
        Text(
            text = minutes(state.selectedMinutes),
            style = MaterialTheme.typography.headlineMedium,
            textAlign = TextAlign.Center,
            modifier = Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite },
        )
        StepButton("+", stringResource(R.string.focus_longer), controller::lengthen)
    }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        presets.forEach { preset ->
            FilterChip(
                selected = preset == state.selectedMinutes,
                onClick = { controller.select(preset) },
                label = { Text(minutes(preset)) },
            )
        }
    }
    PrimaryButton(stringResource(R.string.focus_start), controller::start)
    MutedText(stringResource(R.string.focus_no_alert))
}

@Composable
private fun StepButton(symbol: String, description: String, onClick: () -> Unit) {
    OutlinedIconButton(
        onClick = onClick,
        modifier = Modifier.size(56.dp).semantics { contentDescription = description },
    ) {
        Text(
            text = symbol,
            style = MaterialTheme.typography.headlineMedium,
            modifier = Modifier.clearAndSetSemantics {},
        )
    }
}

@Composable
private fun ActiveSession(snapshot: FocusSnapshot, controller: FocusSessionController) {
    val paused = snapshot.phase == FocusPhase.PAUSED
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
        CountdownRing(snapshot)
    }
    Text(
        text =
            stringResource(
                if (paused) R.string.focus_status_paused else R.string.focus_status_running,
            ),
        style = MaterialTheme.typography.bodyLarge,
        textAlign = TextAlign.Center,
        modifier = Modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite },
    )
    if (paused) {
        PrimaryButton(stringResource(R.string.focus_resume), controller::resume)
    } else {
        PrimaryButton(stringResource(R.string.focus_pause), controller::pause)
    }
    SecondaryButton(stringResource(R.string.focus_end), controller::end)
}

@Composable
private fun FinishedSession(snapshot: FocusSnapshot, onNewSession: () -> Unit) {
    val title =
        if (snapshot.phase == FocusPhase.COMPLETED) {
            R.string.focus_completed_title
        } else {
            R.string.focus_ended_title
        }
    Heading(stringResource(title), MaterialTheme.typography.titleMedium)
    Text(
        text = finishedMessage(snapshot.elapsedMs),
        style = MaterialTheme.typography.bodyLarge,
        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
    )
    PrimaryButton(stringResource(R.string.focus_new), onNewSession)
}

@Composable
private fun minutes(count: Int): String =
    pluralStringResource(R.plurals.focus_minutes, count, count)

/** The only place where core errors become words. */
@Composable
private fun failureMessage(failure: FocusFailure): String =
    when (failure) {
        is FocusFailure.DurationOutOfRange ->
            stringResource(
                R.string.error_duration,
                minutes((failure.minMs / 60_000).toInt()),
                minutes((failure.maxMs / 60_000).toInt()),
            )
        is FocusFailure.ActionNotPossible -> stringResource(R.string.error_action)
        FocusFailure.ClockWentBackwards, FocusFailure.InvalidStoredSession ->
            stringResource(R.string.error_session_lost)
        FocusFailure.Internal -> stringResource(R.string.error_internal)
    }
