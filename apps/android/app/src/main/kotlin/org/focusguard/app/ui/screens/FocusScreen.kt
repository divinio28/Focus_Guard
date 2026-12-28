package org.focusguard.app.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import org.focusguard.app.R
import org.focusguard.app.focus.FocusSessionController
import org.focusguard.app.focus.FocusState
import org.focusguard.app.ui.components.AlertStatus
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
fun FocusScreen(state: FocusState, controller: FocusSessionController, onStart: () -> Unit) {
    // Measured here because a scrolling page has no height of its own.
    BoxWithConstraints {
        val snapshot = state.snapshot
        val active =
            snapshot?.phase == FocusPhase.RUNNING || snapshot?.phase == FocusPhase.PAUSED
        if (snapshot != null && active && maxWidth > maxHeight) {
            WideSession(snapshot, state, controller)
        } else {
            val height = maxHeight
            Page {
                Heading(stringResource(R.string.focus_title))
                state.failure?.let { FailureText(it) }
                when (snapshot?.phase) {
                    null -> DurationPicker(state, controller, onStart)
                    FocusPhase.RUNNING,
                    FocusPhase.PAUSED ->
                        ActiveSession(snapshot, state.pausedByRestart, controller, height)
                    FocusPhase.COMPLETED,
                    FocusPhase.ENDED_EARLY -> FinishedSession(snapshot, controller::dismiss)
                }
            }
        }
    }
}

@Composable
private fun DurationPicker(
    state: FocusState,
    controller: FocusSessionController,
    onStart: () -> Unit,
) {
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
    PrimaryButton(stringResource(R.string.focus_start), onStart)
    AlertStatus()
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

/** Height the rest of the portrait page needs around the ring. */
private val AROUND_RING = 320.dp

@Composable
private fun ActiveSession(
    snapshot: FocusSnapshot,
    pausedByRestart: Boolean,
    controller: FocusSessionController,
    height: Dp,
) {
    // Smaller on a short screen, so that both buttons stay in view.
    val ring = (height - AROUND_RING).coerceIn(160.dp, 300.dp)
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
        CountdownRing(snapshot, Modifier.widthIn(max = ring).fillMaxWidth().aspectRatio(1f))
    }
    SessionControls(snapshot, pausedByRestart, controller)
}

/** A wide, short screen: the ring on the left, what to do on the right. */
@Composable
private fun WideSession(
    snapshot: FocusSnapshot,
    state: FocusState,
    controller: FocusSessionController,
) {
    Row(
        modifier = Modifier.fillMaxSize().padding(horizontal = 24.dp, vertical = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(24.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CountdownRing(
            snapshot,
            Modifier.heightIn(max = 300.dp)
                .fillMaxHeight()
                .aspectRatio(1f, matchHeightConstraintsFirst = true),
        )
        Column(
            modifier = Modifier.weight(1f).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            state.failure?.let { FailureText(it) }
            SessionControls(snapshot, state.pausedByRestart, controller)
        }
    }
}

@Composable
private fun SessionControls(
    snapshot: FocusSnapshot,
    pausedByRestart: Boolean,
    controller: FocusSessionController,
) {
    val paused = snapshot.phase == FocusPhase.PAUSED
    Text(
        text =
            stringResource(
                when {
                    pausedByRestart -> R.string.focus_paused_after_restart
                    paused -> R.string.focus_status_paused
                    else -> R.string.focus_status_running
                },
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
    AlertStatus()
}

@Composable
private fun FailureText(failure: FocusFailure) {
    Text(
        text = failureMessage(failure),
        color = MaterialTheme.colorScheme.error,
        style = MaterialTheme.typography.bodyMedium,
        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
    )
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
