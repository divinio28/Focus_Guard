package org.focusguard.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.time.format.TextStyle
import org.focusguard.app.R
import org.focusguard.app.history.SessionRecord
import org.focusguard.app.ui.components.FocusCard
import org.focusguard.app.ui.components.GoalDialog
import org.focusguard.app.ui.components.Heading
import org.focusguard.app.ui.components.MutedText
import org.focusguard.app.ui.components.SecondaryButton
import org.focusguard.app.ui.components.durationText
import org.focusguard.engine.DayFocus
import org.focusguard.engine.FocusAnalytics

private const val DAYS = 7

/** What the confirmation dialog is about: one session identifier, or all of them. */
private const val ALL = "*"

fun dayFocus(sessions: List<SessionRecord>) = sessions.map { DayFocus(it.day, it.focusedMs) }

@Composable
fun ProgressScreen(
    sessions: List<SessionRecord>?,
    today: Int,
    goalMinutes: Int?,
    onGoalChange: (Int?) -> Unit,
    onDelete: (String) -> Unit,
    onDeleteAll: () -> Unit,
) {
    var deleting by rememberSaveable { mutableStateOf<String?>(null) }
    var editingGoal by rememberSaveable { mutableStateOf(false) }
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 24.dp, vertical = 32.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item { Heading(stringResource(R.string.nav_progress)) }
        // Nothing is drawn before the database answers, so that "empty" is never a guess.
        if (sessions == null) return@LazyColumn
        item { WeekCard(sessions, today) }
        item { GoalCard(goalMinutes, onEdit = { editingGoal = true }) }
        item {
            Heading(
                stringResource(R.string.progress_sessions),
                MaterialTheme.typography.titleMedium,
            )
        }
        if (sessions.isEmpty()) {
            item { MutedText(stringResource(R.string.progress_empty)) }
        } else {
            items(sessions, key = { it.id }) { SessionRow(it, onDelete = { deleting = it.id }) }
            item {
                SecondaryButton(stringResource(R.string.progress_delete_all)) { deleting = ALL }
            }
        }
    }
    if (editingGoal) {
        GoalDialog(
            current = goalMinutes,
            onSave = {
                onGoalChange(it)
                editingGoal = false
            },
            onDismiss = { editingGoal = false },
        )
    }
    deleting?.let { id ->
        ConfirmDelete(
            all = id == ALL,
            onConfirm = {
                if (id == ALL) onDeleteAll() else onDelete(id)
                deleting = null
            },
            onDismiss = { deleting = null },
        )
    }
}

@Composable
private fun WeekCard(sessions: List<SessionRecord>, today: Int) {
    val week =
        remember(sessions, today) {
            FocusAnalytics.summarize(dayFocus(sessions), today, DAYS)
        }
    val locale = LocalConfiguration.current.locales[0]
    val days = (today - DAYS + 1..today).map { LocalDate.ofEpochDay(it.toLong()) }
    val spoken =
        days.zip(week.dailyMs)
            .map { (day, ms) ->
                day.dayOfWeek.getDisplayName(TextStyle.FULL, locale) + " : " + durationText(ms)
            }
            .joinToString(", ")
    val tallest = week.dailyMs.maxOrNull()?.coerceAtLeast(1) ?: 1
    FocusCard {
        MutedText(stringResource(R.string.progress_last_days))
        Text(durationText(week.totalMs), style = MaterialTheme.typography.headlineMedium)
        Row(
            modifier = Modifier.fillMaxWidth().clearAndSetSemantics { contentDescription = spoken },
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            days.zip(week.dailyMs).forEach { (day, ms) ->
                Column(
                    modifier = Modifier.weight(1f),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Box(Modifier.height(96.dp).fillMaxWidth(), Alignment.BottomCenter) {
                        // A day without focus keeps a thin line, so the week stays readable.
                        val share = ms.toFloat() / tallest
                        Box(
                            Modifier.fillMaxWidth()
                                .fillMaxHeight(share.coerceAtLeast(0.02f))
                                .background(
                                    if (ms > 0) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        MaterialTheme.colorScheme.outlineVariant
                                    },
                                    MaterialTheme.shapes.small,
                                ),
                        )
                    }
                    MutedText(day.dayOfWeek.getDisplayName(TextStyle.NARROW, locale))
                }
            }
        }
    }
}

@Composable
private fun GoalCard(minutes: Int?, onEdit: () -> Unit) {
    FocusCard {
        Heading(stringResource(R.string.goal_title), MaterialTheme.typography.titleMedium)
        MutedText(
            if (minutes == null) {
                stringResource(R.string.goal_none)
            } else {
                stringResource(R.string.goal_value, durationText(minutes * 60_000L))
            },
        )
        SecondaryButton(
            stringResource(if (minutes == null) R.string.goal_set else R.string.goal_change),
            onEdit,
        )
    }
}

@Composable
private fun SessionRow(session: SessionRecord, onDelete: () -> Unit) {
    val locale = LocalConfiguration.current.locales[0]
    // The stored day, not the current zone's: a trip does not move a session.
    val date =
        LocalDate.ofEpochDay(session.day.toLong())
            .format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(locale))
    val time =
        Instant.ofEpochMilli(session.startedAtMs)
            .atZone(ZoneId.systemDefault())
            .format(DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT).withLocale(locale))
    val deleteLabel = stringResource(R.string.progress_delete_session, "$date $time")
    FocusCard {
        MutedText("$date · $time")
        Text(
            stringResource(
                R.string.progress_session_time,
                durationText(session.focusedMs),
                durationText(session.plannedMs),
            ),
            style = MaterialTheme.typography.bodyLarge,
        )
        TextButton(
            onClick = onDelete,
            modifier = Modifier.semantics { contentDescription = deleteLabel },
        ) {
            Text(stringResource(R.string.delete))
        }
    }
}

@Composable
private fun ConfirmDelete(all: Boolean, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                stringResource(
                    if (all) R.string.progress_confirm_all else R.string.progress_confirm_one,
                ),
            )
        },
        text = { Text(stringResource(R.string.progress_confirm_body)) },
        confirmButton = {
            TextButton(onClick = onConfirm) { Text(stringResource(R.string.delete)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
        },
    )
}
