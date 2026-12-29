package org.focusguard.app.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import org.focusguard.app.R
import org.focusguard.app.protection.ProtectionStore
import org.focusguard.app.protection.Snapshot
import org.focusguard.app.protection.canCutApps
import org.focusguard.app.protection.choosableApps
import org.focusguard.app.ui.components.FocusCard
import org.focusguard.app.ui.components.FocusDialog
import org.focusguard.app.ui.components.Heading
import org.focusguard.app.ui.components.MutedText
import org.focusguard.app.ui.components.PrimaryButton
import org.focusguard.app.ui.components.SecondaryButton

private enum class Asking { NOW, FOCUS }

/** Choosing the apps to cut off the network, and when. */
@Composable
fun AppCutCard(seen: Snapshot, protectionOn: Boolean, onChanged: () -> Unit) {
    val context = LocalContext.current
    val store = remember { ProtectionStore(context) }
    var chosen by remember { mutableStateOf(store.cutApps) }
    // Read again when protection goes off, which ends an immediate cut.
    var now by remember(protectionOn) { mutableStateOf(store.cutNow) }
    var duringFocus by remember { mutableStateOf(store.cutDuringFocus) }
    var choosing by rememberSaveable { mutableStateOf(false) }
    var asking by rememberSaveable { mutableStateOf<Asking?>(null) }

    fun apply(cutNow: Boolean = now, focus: Boolean = duringFocus) {
        store.cutNow = cutNow
        store.cutDuringFocus = focus
        now = cutNow
        duringFocus = focus
        onChanged()
    }

    FocusCard {
        Heading(stringResource(R.string.apps_title), MaterialTheme.typography.titleMedium)
        if (!canCutApps) {
            MutedText(stringResource(R.string.apps_needs_android_10))
            return@FocusCard
        }
        MutedText(stringResource(R.string.apps_body))
        SecondaryButton(stringResource(R.string.apps_choose, chosen.size)) { choosing = true }
        if (!protectionOn) {
            MutedText(stringResource(R.string.apps_needs_protection))
            return@FocusCard
        }
        if (chosen.isEmpty()) return@FocusCard
        Row(
            modifier =
                Modifier.fillMaxWidth().toggleable(value = duringFocus, role = Role.Switch) {
                    if (it) asking = Asking.FOCUS else apply(focus = false)
                },
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(stringResource(R.string.apps_during_focus), Modifier.weight(1f))
            Switch(checked = duringFocus, onCheckedChange = null)
        }
        if (now) {
            PrimaryButton(stringResource(R.string.apps_stop)) { apply(cutNow = false) }
        } else {
            SecondaryButton(stringResource(R.string.apps_cut_now)) { asking = Asking.NOW }
        }
        if (seen.cutting) Text(stringResource(R.string.apps_cutting))
        if (seen.relayFailed) Text(stringResource(R.string.apps_failed))
    }

    asking?.let { what ->
        FocusDialog(
            title = stringResource(R.string.apps_ask_title),
            onDismiss = { asking = null },
            confirmButton = {
                TextButton(
                    onClick = {
                        asking = null
                        if (what == Asking.NOW) apply(cutNow = true) else apply(focus = true)
                    },
                ) {
                    Text(stringResource(R.string.protection_continue))
                }
            },
            dismissButton = {
                TextButton(onClick = { asking = null }) { Text(stringResource(R.string.cancel)) }
            },
        ) {
            Text(stringResource(R.string.apps_ask_body))
        }
    }

    if (choosing) {
        val apps = remember { choosableApps(context) }
        FocusDialog(
            title = stringResource(R.string.apps_pick_title),
            onDismiss = { choosing = false },
            confirmButton = {
                TextButton(onClick = { choosing = false }) {
                    Text(stringResource(R.string.apps_done))
                }
            },
            dismissButton = {},
        ) {
            Column {
                MutedText(stringResource(R.string.apps_never))
                LazyColumn(Modifier.heightIn(max = 360.dp)) {
                    items(apps, key = { it.packageName }) { app ->
                        val checked = app.packageName in chosen
                        Row(
                            modifier =
                                Modifier.fillMaxWidth()
                                    .heightIn(min = 48.dp)
                                    .toggleable(checked, role = Role.Checkbox) {
                                        chosen =
                                            if (it) chosen + app.packageName
                                            else chosen - app.packageName
                                        store.cutApps = chosen
                                        onChanged()
                                    },
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Checkbox(checked = checked, onCheckedChange = null)
                            Text(app.label)
                        }
                    }
                }
            }
        }
    }
}
