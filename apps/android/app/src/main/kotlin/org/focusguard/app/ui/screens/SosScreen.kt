package org.focusguard.app.ui.screens

import android.os.SystemClock
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import org.focusguard.app.R
import org.focusguard.app.history.SosNote
import org.focusguard.app.history.SosViewModel
import org.focusguard.app.ui.components.BreathingCircle
import org.focusguard.app.ui.components.FocusCard
import org.focusguard.app.ui.components.FocusDialog
import org.focusguard.app.ui.components.Heading
import org.focusguard.app.ui.components.MutedText
import org.focusguard.app.ui.components.Page
import org.focusguard.app.ui.components.PrimaryButton
import org.focusguard.app.ui.components.SecondaryButton

private const val LOW_SCREEN_DP = 480

private val MESSAGES =
    listOf(
        R.string.sos_message_1,
        R.string.sos_message_2,
        R.string.sos_message_3,
        R.string.sos_message_4,
    )

/**
 * A guided pause over the whole screen. The breathing starts at once; everything else is offered
 * below and nothing is required. It can be left at any moment.
 */
@Composable
fun SosScreen(
    onClose: () -> Unit,
    onStartFocus: () -> Unit,
    viewModel: SosViewModel = viewModel(),
) {
    var startedAt by rememberSaveable { mutableLongStateOf(SystemClock.elapsedRealtime()) }
    var message by rememberSaveable { mutableIntStateOf((startedAt % MESSAGES.size).toInt()) }
    var again by rememberSaveable { mutableStateOf(false) }
    BackHandler(onBack = onClose)

    // The screen stays on while someone follows the circle without touching it.
    val view = LocalView.current
    DisposableEffect(view) {
        view.keepScreenOn = true
        onDispose { view.keepScreenOn = false }
    }

    Scaffold(
        bottomBar = {
            Surface(color = MaterialTheme.colorScheme.background) {
                Box(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 12.dp)) {
                    SecondaryButton(stringResource(R.string.sos_stop), onClose)
                }
            }
        },
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding)) {
            Page {
                // On a low screen, the breathing comes before the title.
                if (LocalConfiguration.current.screenHeightDp >= LOW_SCREEN_DP) {
                    Heading(stringResource(R.string.sos_title))
                }
                BreathingCircle(startedAt)
                if (again) MutedText(stringResource(R.string.sos_again_done))
                Text(
                    text = stringResource(MESSAGES[message]),
                    style = MaterialTheme.typography.bodyLarge,
                )
                TextButton(onClick = { message = (message + 1) % MESSAGES.size }) {
                    Text(stringResource(R.string.sos_other_message))
                }
                FocusCard {
                    Heading(
                        stringResource(R.string.sos_ideas_title),
                        MaterialTheme.typography.titleMedium,
                    )
                    MutedText(stringResource(R.string.sos_ideas_body))
                }
                FocusCard {
                    Heading(
                        stringResource(R.string.sos_again_title),
                        MaterialTheme.typography.titleMedium,
                    )
                    MutedText(stringResource(R.string.sos_again_body))
                    PrimaryButton(stringResource(R.string.sos_again)) {
                        startedAt = SystemClock.elapsedRealtime()
                        again = true
                    }
                    SecondaryButton(stringResource(R.string.sos_start_focus), onStartFocus)
                }
                NotesCard(viewModel)
                FocusCard {
                    Heading(
                        stringResource(R.string.sos_support_title),
                        MaterialTheme.typography.titleMedium,
                    )
                    MutedText(stringResource(R.string.sos_support_body))
                }
            }
        }
    }
}

@Composable
private fun NotesCard(viewModel: SosViewModel) {
    val notes by viewModel.notes.collectAsStateWithLifecycle()
    var text by rememberSaveable { mutableStateOf("") }
    var erasing by rememberSaveable { mutableStateOf(false) }
    FocusCard {
        Heading(stringResource(R.string.sos_note_title), MaterialTheme.typography.titleMedium)
        MutedText(stringResource(R.string.sos_note_privacy))
        OutlinedTextField(
            value = text,
            onValueChange = { text = it },
            label = { Text(stringResource(R.string.sos_note_field)) },
            minLines = 2,
            modifier = Modifier.fillMaxWidth(),
        )
        SecondaryButton(stringResource(R.string.sos_note_keep)) {
            viewModel.keep(text)
            text = ""
        }
        notes.forEach { NoteRow(it) { viewModel.erase(it.id) } }
        if (notes.isNotEmpty()) {
            TextButton(onClick = { erasing = true }) {
                Text(stringResource(R.string.sos_note_erase_all))
            }
        }
    }
    if (erasing) {
        FocusDialog(
            title = stringResource(R.string.sos_note_erase_all),
            onDismiss = { erasing = false },
            confirmButton = {
                TextButton(
                    onClick = {
                        viewModel.eraseAll()
                        erasing = false
                    },
                ) {
                    Text(stringResource(R.string.sos_note_erase))
                }
            },
            dismissButton = {
                TextButton(onClick = { erasing = false }) { Text(stringResource(R.string.cancel)) }
            },
        ) {
            Text(stringResource(R.string.sos_note_erase_all_body))
        }
    }
}

@Composable
private fun NoteRow(note: SosNote, onErase: () -> Unit) {
    val locale = LocalConfiguration.current.locales[0]
    val date =
        Instant.ofEpochMilli(note.createdAtMs)
            .atZone(ZoneId.systemDefault())
            .format(DateTimeFormatter.ofLocalizedDateTime(FormatStyle.SHORT).withLocale(locale))
    Column(Modifier.fillMaxWidth().padding(top = 8.dp)) {
        MutedText(date)
        Text(note.text)
        TextButton(onClick = onErase) { Text(stringResource(R.string.sos_note_erase)) }
    }
}
