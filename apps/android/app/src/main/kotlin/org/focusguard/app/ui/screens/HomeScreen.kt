package org.focusguard.app.ui.screens

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import org.focusguard.app.R
import org.focusguard.app.history.Commitment
import org.focusguard.app.focus.FocusState
import org.focusguard.app.focus.minutesDone
import org.focusguard.app.focus.minutesLeft
import org.focusguard.app.history.SessionRecord
import org.focusguard.app.protection.ProtectionStatus
import org.focusguard.app.protection.protectionState
import org.focusguard.app.protection.stateBody
import org.focusguard.app.protection.stateTitle
import org.focusguard.app.ui.components.FocusCard
import org.focusguard.app.ui.components.Heading
import org.focusguard.app.ui.components.MutedText
import org.focusguard.app.ui.components.Page
import org.focusguard.app.ui.components.PrimaryButton
import org.focusguard.app.ui.components.SecondaryButton
import org.focusguard.app.ui.components.durationText
import org.focusguard.engine.FocusAnalytics
import org.focusguard.engine.FocusPhase

@Composable
fun HomeScreen(
    state: FocusState,
    sessions: List<SessionRecord>?,
    today: Int,
    goalMinutes: Int?,
    onOpenFocus: () -> Unit,
    onOpenProtection: () -> Unit,
    onSos: () -> Unit,
    commitments: List<Commitment>?,
    onOpenHabits: () -> Unit,
    onOpenApps: () -> Unit,
) {
    val locale = LocalConfiguration.current.locales[0]
    val date =
        LocalDate.ofEpochDay(today.toLong())
            .format(DateTimeFormatter.ofLocalizedDate(FormatStyle.FULL).withLocale(locale))
            .replaceFirstChar { it.titlecase(locale) }
    Column(Modifier.fillMaxSize()) {
        Box(Modifier.weight(1f)) {
            Page {
                MutedText(date)
                Heading(stringResource(R.string.home_tagline))
                SessionCard(state, onOpenFocus)
                sessions?.let { TodayCard(it, today, goalMinutes) }
                commitments?.let { HabitsCard(it, today, onOpenHabits) }
                ProtectionCard(onOpenProtection)
                AppsCard(onOpenApps)
            }
        }
        // Outside the scrolling page: it is there however far one has read.
        SosButton(onSos)
    }
}

@Composable
private fun HabitsCard(commitments: List<Commitment>, today: Int, onOpen: () -> Unit) {
    FocusCard {
        Heading(stringResource(R.string.habits_title), MaterialTheme.typography.titleMedium)
        MutedText(
            if (commitments.isEmpty()) {
                stringResource(R.string.habits_home_empty)
            } else {
                stringResource(
                    R.string.habits_home_noted,
                    commitments.count { it.answerOn(today) != null },
                    commitments.size,
                )
            },
        )
        SecondaryButton(stringResource(R.string.habits_open), onOpen)
    }
}

@Composable
private fun AppsCard(onOpen: () -> Unit) {
    FocusCard {
        Heading(stringResource(R.string.reminders_title), MaterialTheme.typography.titleMedium)
        MutedText(stringResource(R.string.reminders_home_body))
        SecondaryButton(stringResource(R.string.reminders_open), onOpen)
    }
}

@Composable
private fun SosButton(onClick: () -> Unit) {
    Button(
        onClick = onClick,
        modifier =
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp, vertical = 8.dp)
                .heightIn(min = 56.dp),
    ) {
        Icon(painterResource(R.drawable.ic_sos), contentDescription = null)
        Spacer(Modifier.width(8.dp))
        Text(text = stringResource(R.string.sos_button), style = MaterialTheme.typography.labelLarge)
    }
}

@Composable
private fun ProtectionCard(onOpen: () -> Unit) {
    val context = LocalContext.current
    val seen by ProtectionStatus.observed.collectAsStateWithLifecycle()
    val state = protectionState(context, seen)
    FocusCard {
        Text(
            text = stringResource(stateTitle(state, seen.waitingForNetwork)),
            style = MaterialTheme.typography.titleMedium,
        )
        MutedText(stringResource(stateBody(state, seen)))
        SecondaryButton(stringResource(R.string.home_protection_action), onOpen)
    }
}

@Composable
private fun TodayCard(sessions: List<SessionRecord>, today: Int, goalMinutes: Int?) {
    val goalMs = goalMinutes?.let { it * 60_000L }
    val summary =
        remember(sessions, today, goalMs) {
            FocusAnalytics.summarize(dayFocus(sessions), today, days = 1, goalMs = goalMs)
        }
    val total = summary.totalMs
    FocusCard {
        Text(
            text = stringResource(R.string.home_today_title),
            style = MaterialTheme.typography.titleMedium,
        )
        if (total == 0L) {
            MutedText(stringResource(R.string.home_today_none))
        } else {
            Text(text = durationText(total), style = MaterialTheme.typography.headlineMedium)
        }
        // Only the goal and, once it is met, that it is. Never what is missing.
        if (goalMs != null) {
            MutedText(
                if (summary.daysGoalReached > 0) {
                    stringResource(R.string.goal_reached)
                } else {
                    stringResource(R.string.goal_today, durationText(goalMs))
                },
            )
        }
    }
}

@Composable
private fun SessionCard(state: FocusState, onOpenFocus: () -> Unit) {
    val snapshot = state.snapshot
    val title =
        when (snapshot?.phase) {
            null -> R.string.home_focus_idle_title
            FocusPhase.RUNNING -> R.string.home_focus_running_title
            FocusPhase.PAUSED -> R.string.home_focus_paused_title
            FocusPhase.COMPLETED, FocusPhase.ENDED_EARLY -> R.string.home_focus_finished_title
        }
    val body =
        when (snapshot?.phase) {
            null -> stringResource(R.string.home_focus_idle_body)
            FocusPhase.RUNNING, FocusPhase.PAUSED -> {
                val left = minutesLeft(snapshot.remainingMs)
                pluralStringResource(R.plurals.focus_minutes_left, left, left)
            }
            FocusPhase.COMPLETED, FocusPhase.ENDED_EARLY -> finishedMessage(snapshot.elapsedMs)
        }
    val action =
        if (snapshot == null) R.string.home_focus_idle_action else R.string.home_focus_open_action
    FocusCard {
        Text(text = stringResource(title), style = MaterialTheme.typography.titleMedium)
        MutedText(body)
        if (state.pausedByRestart) MutedText(stringResource(R.string.focus_paused_after_restart))
        PrimaryButton(text = stringResource(action), onClick = onOpenFocus)
    }
}

/** What to say about focused time, without ever announcing "0 minutes". */
@Composable
internal fun finishedMessage(elapsedMs: Long): String {
    val done = minutesDone(elapsedMs)
    return if (done == 0) {
        stringResource(R.string.focus_ended_under_minute)
    } else {
        pluralStringResource(R.plurals.focus_minutes_done, done, done)
    }
}
