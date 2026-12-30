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
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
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
import org.focusguard.app.focus.minutesDone
import org.focusguard.app.history.UsageRuleRecord
import org.focusguard.app.ui.components.FocusCard
import org.focusguard.app.ui.components.FocusDialog
import org.focusguard.app.ui.components.Heading
import org.focusguard.app.ui.components.MutedText
import org.focusguard.app.ui.components.Page
import org.focusguard.app.ui.components.PrimaryButton
import org.focusguard.app.ui.components.SecondaryButton
import org.focusguard.app.usage.AppsViewModel
import org.focusguard.app.usage.UsageStore
import org.focusguard.app.usage.hasUsageAccess
import org.focusguard.app.usage.openUsageAccessSettings
import org.focusguard.app.usage.syncUsageWatch

private const val LIMIT_STEP = 15
private const val MAX_LIMIT = 8 * 60
private const val TIME_STEP = 30
private const val MINUTES_PER_DAY = 24 * 60

/** The user's reminders about apps: whether they are on, and one rule for each chosen app. */
@Composable
fun AppsScreen(onClose: () -> Unit, viewModel: AppsViewModel = viewModel()) {
    val context = LocalContext.current
    val rules by viewModel.rules.collectAsStateWithLifecycle()
    val apps by viewModel.apps.collectAsStateWithLifecycle()
    val used by viewModel.used.collectAsStateWithLifecycle()
    var granted by remember { mutableStateOf(hasUsageAccess(context)) }
    var choosing by rememberSaveable { mutableStateOf(false) }
    var edited by rememberSaveable { mutableStateOf<String?>(null) }
    // Back from Android's settings, access may have changed.
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        granted = hasUsageAccess(context)
        viewModel.refresh()
        syncUsageWatch(context)
    }
    BackHandler(onBack = onClose)
    val labels = apps.associate { it.packageName to it.label }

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
                Heading(stringResource(R.string.reminders_title))
                MutedText(stringResource(R.string.reminders_intro))
                SwitchCard(granted)
                rules.forEach { rule ->
                    RuleCard(
                        rule = rule,
                        label = labels[rule.packageName] ?: rule.packageName,
                        usedMs = used[rule.packageName],
                        onEdit = { edited = rule.packageName },
                        onRemove = { viewModel.remove(rule.packageName) },
                    )
                }
                PrimaryButton(stringResource(R.string.reminders_add)) { choosing = true }
            }
        }
    }

    if (choosing) {
        FocusDialog(
            title = stringResource(R.string.reminders_add),
            onDismiss = { choosing = false },
            confirmButton = {},
            dismissButton = {
                TextButton(onClick = { choosing = false }) {
                    Text(stringResource(R.string.cancel))
                }
            },
        ) {
            val taken = rules.map { it.packageName }.toSet()
            Column(Modifier.heightIn(max = 320.dp).verticalScroll(rememberScrollState())) {
                apps.filter { it.packageName !in taken }.forEach { app ->
                    TextButton(
                        onClick = {
                            choosing = false
                            edited = app.packageName
                        },
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                    ) {
                        Text(app.label, Modifier.fillMaxWidth())
                    }
                }
            }
        }
    }
    edited?.let { packageName ->
        RuleDialog(
            label = labels[packageName] ?: packageName,
            rule = rules.firstOrNull { it.packageName == packageName },
            onDismiss = { edited = null },
            onSave = { limit, from, to ->
                viewModel.save(packageName, limit, from, to)
                edited = null
            },
        )
    }
}

private fun notificationsAllowed(context: Context) =
    context.getSystemService(NotificationManager::class.java).areNotificationsEnabled()

/** The switch, and what is missing for it to work. Each need is explained before it is asked. */
@Composable
private fun SwitchCard(granted: Boolean) {
    val context = LocalContext.current
    val store = remember { UsageStore(context) }
    var enabled by remember { mutableStateOf(store.enabled) }
    var explaining by rememberSaveable { mutableStateOf(false) }
    var allowed by remember { mutableStateOf(notificationsAllowed(context)) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { allowed = notificationsAllowed(context) }
    val request =
        rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
            allowed = notificationsAllowed(context)
        }
    FocusCard {
        Row(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .toggleable(value = enabled, role = Role.Switch) { on ->
                        store.enabled = on
                        enabled = on
                        syncUsageWatch(context)
                        if (
                            on &&
                                Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                                context.checkSelfPermission(
                                    Manifest.permission.POST_NOTIFICATIONS,
                                ) != PackageManager.PERMISSION_GRANTED
                        ) {
                            explaining = true
                        }
                    },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(stringResource(R.string.reminders_switch), Modifier.weight(1f))
            Switch(checked = enabled, onCheckedChange = null)
        }
        if (enabled && !granted) {
            MutedText(stringResource(R.string.reminders_access_body))
            PrimaryButton(stringResource(R.string.reminders_access_open)) {
                openUsageAccessSettings(context)
            }
        }
        if (enabled && !allowed) MutedText(stringResource(R.string.habits_notifications_off))
        MutedText(stringResource(R.string.reminders_restart))
    }
    if (explaining) {
        FocusDialog(
            title = stringResource(R.string.reminders_switch),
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
            Text(stringResource(R.string.reminders_ask_notifications))
        }
    }
}

private fun clock(minute: Int): String =
    LocalTime.of(minute / 60, minute % 60)
        .format(DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT))

@Composable
private fun minutesText(minutes: Int): String =
    pluralStringResource(R.plurals.focus_minutes, minutes, minutes)

@Composable
private fun RuleCard(
    rule: UsageRuleRecord,
    label: String,
    usedMs: Long?,
    onEdit: () -> Unit,
    onRemove: () -> Unit,
) {
    FocusCard {
        Heading(label, MaterialTheme.typography.titleMedium)
        MutedText(stringResource(R.string.reminders_rule_after, minutesText(rule.limitMinutes)))
        if (rule.fromMinute != null && rule.toMinute != null) {
            MutedText(
                stringResource(
                    R.string.reminders_rule_hours,
                    clock(rule.fromMinute),
                    clock(rule.toMinute),
                ),
            )
        }
        usedMs?.let {
            MutedText(stringResource(R.string.reminders_used_today, minutesText(minutesDone(it))))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TextButton(onClick = onEdit) { Text(stringResource(R.string.habits_edit)) }
            TextButton(onClick = onRemove) { Text(stringResource(R.string.habits_remove)) }
        }
    }
}

@Composable
private fun Stepper(value: String, less: String, more: String, onStep: (Int) -> Unit) {
    Text(value)
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        TextButton(onClick = { onStep(-1) }) { Text(less) }
        TextButton(onClick = { onStep(1) }) { Text(more) }
    }
}

@Composable
private fun RuleDialog(
    label: String,
    rule: UsageRuleRecord?,
    onDismiss: () -> Unit,
    onSave: (Int, Int?, Int?) -> Unit,
) {
    var limit by rememberSaveable { mutableStateOf(rule?.limitMinutes ?: 30) }
    var hours by rememberSaveable { mutableStateOf(rule?.fromMinute != null) }
    var from by rememberSaveable { mutableStateOf(rule?.fromMinute ?: (22 * 60)) }
    var to by rememberSaveable { mutableStateOf(rule?.toMinute ?: (7 * 60)) }
    val less = stringResource(R.string.reminders_less)
    val more = stringResource(R.string.reminders_more)

    fun time(minute: Int, step: Int) =
        (minute + step * TIME_STEP + MINUTES_PER_DAY) % MINUTES_PER_DAY

    FocusDialog(
        title = label,
        onDismiss = onDismiss,
        confirmButton = {
            TextButton(
                onClick = {
                    // Two equal ends would leave no time at all: that means the whole day.
                    val daily = hours && from != to
                    onSave(limit, from.takeIf { daily }, to.takeIf { daily })
                },
            ) {
                Text(stringResource(R.string.habits_save))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
        },
    ) {
        Column(Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState())) {
            Stepper(
                stringResource(R.string.reminders_rule_after, minutesText(limit)),
                less,
                more,
            ) { step ->
                limit = (limit + step * LIMIT_STEP).coerceIn(0, MAX_LIMIT)
            }
            Row(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .toggleable(value = hours, role = Role.Switch) { hours = it },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(stringResource(R.string.reminders_only_hours), Modifier.weight(1f))
                Switch(checked = hours, onCheckedChange = null)
            }
            if (hours) {
                Stepper(stringResource(R.string.reminders_from, clock(from)), less, more) {
                    from = time(from, it)
                }
                Stepper(stringResource(R.string.reminders_to, clock(to)), less, more) {
                    to = time(to, it)
                }
            }
        }
    }
}
