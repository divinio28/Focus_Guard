package org.focusguard.app.ui.screens

import android.Manifest
import android.app.NotificationManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import org.focusguard.app.R
import org.focusguard.app.history.Commitment
import org.focusguard.app.history.CommitmentsViewModel
import org.focusguard.app.notifications.ReminderStore
import org.focusguard.app.notifications.scheduleHabitReminder
import org.focusguard.app.ui.components.FocusCard
import org.focusguard.app.ui.components.FocusDialog
import org.focusguard.app.ui.components.Heading
import org.focusguard.app.ui.components.MutedText
import org.focusguard.app.ui.components.Page
import org.focusguard.app.ui.components.PrimaryButton
import org.focusguard.app.ui.components.SecondaryButton
import org.focusguard.engine.Habits

private const val REMINDER_STEP = 30
private const val MINUTES_PER_DAY = 24 * 60
private val WINDOWS = listOf(7, 30)

/** The user's commitments: today's answer, how the last days went, and the daily reminder. */
@Composable
fun HabitsScreen(
    today: Int,
    onClose: () -> Unit,
    viewModel: CommitmentsViewModel = viewModel(),
) {
    val commitments by viewModel.commitments.collectAsStateWithLifecycle()
    BackHandler(onBack = onClose)
    Scaffold(
        bottomBar = {
            Surface(color = MaterialTheme.colorScheme.background) {
                Box(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 12.dp)) {
                    SecondaryButton(stringResource(R.string.habits_close), onClose)
                }
            }
        },
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding)) {
            Page {
                Heading(stringResource(R.string.habits_title))
                MutedText(stringResource(R.string.habits_no_streaks))
                commitments?.forEach { CommitmentCard(it, today, viewModel) }
                AddCard(viewModel)
                ReminderCard()
            }
        }
    }
}

@Composable
private fun CommitmentCard(commitment: Commitment, today: Int, viewModel: CommitmentsViewModel) {
    var editing by rememberSaveable(commitment.id) { mutableStateOf(false) }
    var removing by rememberSaveable(commitment.id) { mutableStateOf(false) }
    val answer = commitment.answerOn(today)
    FocusCard {
        Heading(commitment.title, MaterialTheme.typography.titleMedium)
        MutedText(stringResource(R.string.habits_today))
        // One under the other, so that both stay whole with the largest text.
        AnswerChip(stringResource(R.string.habits_kept), answer == true) {
            viewModel.answer(commitment.id, today, if (answer == true) null else true)
        }
        AnswerChip(stringResource(R.string.habits_hard), answer == false) {
            viewModel.answer(commitment.id, today, if (answer == false) null else false)
        }
        WINDOWS.forEach { days ->
            val progress = Habits.progress(commitment.answers, today, days)
            MutedText(
                if (progress.recorded == 0) {
                    stringResource(R.string.habits_progress_empty, days)
                } else {
                    stringResource(R.string.habits_progress, days, progress.kept, progress.recorded)
                },
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TextButton(onClick = { editing = true }) {
                Text(stringResource(R.string.habits_edit))
            }
            TextButton(onClick = { removing = true }) {
                Text(stringResource(R.string.habits_remove))
            }
        }
    }
    if (editing) {
        var title by rememberSaveable { mutableStateOf(commitment.title) }
        FocusDialog(
            title = stringResource(R.string.habits_edit),
            onDismiss = { editing = false },
            confirmButton = {
                TextButton(
                    onClick = {
                        viewModel.rename(commitment.id, title)
                        editing = false
                    },
                ) {
                    Text(stringResource(R.string.habits_save))
                }
            },
            dismissButton = {
                TextButton(onClick = { editing = false }) { Text(stringResource(R.string.cancel)) }
            },
        ) {
            OutlinedTextField(value = title, onValueChange = { title = it })
        }
    }
    if (removing) {
        FocusDialog(
            title = stringResource(R.string.habits_remove),
            onDismiss = { removing = false },
            confirmButton = {
                TextButton(
                    onClick = {
                        viewModel.remove(commitment.id)
                        removing = false
                    },
                ) {
                    Text(stringResource(R.string.habits_remove))
                }
            },
            dismissButton = {
                TextButton(onClick = { removing = false }) { Text(stringResource(R.string.cancel)) }
            },
        ) {
            Text(stringResource(R.string.habits_remove_body, commitment.title))
        }
    }
}

@Composable
private fun AnswerChip(label: String, selected: Boolean, onClick: () -> Unit) {
    FilterChip(
        selected = selected,
        onClick = onClick,
        label = { Text(label) },
        modifier = Modifier.heightIn(min = 48.dp),
    )
}

@Composable
private fun AddCard(viewModel: CommitmentsViewModel) {
    var title by rememberSaveable { mutableStateOf("") }
    FocusCard {
        OutlinedTextField(
            value = title,
            onValueChange = { title = it },
            label = { Text(stringResource(R.string.habits_new)) },
            modifier = Modifier.fillMaxWidth(),
        )
        PrimaryButton(stringResource(R.string.habits_add)) {
            viewModel.add(title)
            title = ""
        }
    }
}

private fun notificationsAllowed(context: Context): Boolean =
    context.getSystemService(NotificationManager::class.java).areNotificationsEnabled()

private fun needsNotificationPermission(context: Context): Boolean =
    Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
        context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) !=
        PackageManager.PERMISSION_GRANTED

@Composable
private fun ReminderCard() {
    val context = LocalContext.current
    val store = remember { ReminderStore(context) }
    var enabled by remember { mutableStateOf(store.enabled) }
    var minute by remember { mutableIntStateOf(store.minute) }
    var explaining by rememberSaveable { mutableStateOf(false) }
    var allowed by remember { mutableStateOf(notificationsAllowed(context)) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { allowed = notificationsAllowed(context) }
    val request =
        rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
            allowed = notificationsAllowed(context)
        }

    fun apply(on: Boolean, at: Int) {
        store.enabled = on
        store.minute = at
        enabled = on
        minute = at
        scheduleHabitReminder(context)
    }

    FocusCard {
        Row(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .toggleable(value = enabled, role = Role.Switch) { on ->
                        apply(on, minute)
                        if (on && needsNotificationPermission(context)) explaining = true
                    },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(stringResource(R.string.habits_reminder), Modifier.weight(1f))
            Switch(checked = enabled, onCheckedChange = null)
        }
        MutedText(stringResource(R.string.habits_reminder_body))
        if (enabled) {
            val time =
                LocalTime.of(minute / 60, minute % 60)
                    .format(DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT))
            Text(stringResource(R.string.habits_reminder_at, time))
            SecondaryButton(stringResource(R.string.habits_earlier)) {
                apply(true, (minute + MINUTES_PER_DAY - REMINDER_STEP) % MINUTES_PER_DAY)
            }
            SecondaryButton(stringResource(R.string.habits_later)) {
                apply(true, (minute + REMINDER_STEP) % MINUTES_PER_DAY)
            }
            if (!allowed) MutedText(stringResource(R.string.habits_notifications_off))
        }
    }
    if (explaining) {
        FocusDialog(
            title = stringResource(R.string.habits_reminder),
            onDismiss = { explaining = false },
            confirmButton = {
                TextButton(
                    onClick = {
                        explaining = false
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                            request.launch(Manifest.permission.POST_NOTIFICATIONS)
                        }
                    },
                ) {
                    Text(stringResource(R.string.notification_allow))
                }
            },
            dismissButton = {
                TextButton(onClick = { explaining = false }) {
                    Text(stringResource(R.string.notification_not_now))
                }
            },
        ) {
            Text(stringResource(R.string.habits_ask_body))
        }
    }
}
