package org.focusguard.app.ui.screens

import android.app.Activity
import android.content.Context
import android.net.VpnService
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import org.focusguard.app.R
import org.focusguard.app.protection.FilterState
import org.focusguard.app.protection.ProtectionStatus
import org.focusguard.app.protection.ProtectionStore
import org.focusguard.app.protection.ProtectionVpnService
import org.focusguard.app.ui.components.FocusCard
import org.focusguard.app.ui.components.FocusDialog
import org.focusguard.app.ui.components.Heading
import org.focusguard.app.ui.components.MutedText
import org.focusguard.app.ui.components.Page
import org.focusguard.app.ui.components.PrimaryButton
import org.focusguard.app.ui.components.SecondaryButton

/** Title of the card that says what the filter is doing. */
internal fun filterTitle(state: FilterState): Int =
    when (state) {
        FilterState.STOPPED -> R.string.protection_off_title
        FilterState.STARTING -> R.string.protection_starting_title
        FilterState.RUNNING -> R.string.protection_running_title
        FilterState.FAILED -> R.string.protection_failed_title
    }

/** What that state means for the user. */
internal fun filterBody(state: FilterState): Int =
    when (state) {
        FilterState.STOPPED -> R.string.protection_off_body
        FilterState.STARTING -> R.string.protection_starting_body
        FilterState.RUNNING -> R.string.protection_running_body
        FilterState.FAILED -> R.string.protection_failed_body
    }

private fun start(context: Context) {
    context.startForegroundService(
        ProtectionVpnService.intent(context, ProtectionVpnService.ACTION_START),
    )
}

@Composable
fun ProtectionScreen() {
    val context = LocalContext.current
    val store = remember { ProtectionStore(context) }
    val state by ProtectionStatus.filter.collectAsStateWithLifecycle()
    var blocked by remember { mutableStateOf(store.blocked) }
    var allowed by remember { mutableStateOf(store.allowed) }
    var explaining by rememberSaveable { mutableStateOf(false) }
    val consent =
        rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
            if (it.resultCode == Activity.RESULT_OK) start(context)
        }

    fun changed() {
        blocked = store.blocked
        allowed = store.allowed
        if (ProtectionStatus.filter.value == FilterState.RUNNING) {
            context.startService(
                ProtectionVpnService.intent(context, ProtectionVpnService.ACTION_RELOAD),
            )
        }
    }

    if (explaining) {
        FocusDialog(
            title = stringResource(R.string.protection_ask_title),
            onDismiss = { explaining = false },
            confirmButton = {
                TextButton(
                    onClick = {
                        explaining = false
                        VpnService.prepare(context)?.let(consent::launch) ?: start(context)
                    },
                ) {
                    Text(stringResource(R.string.protection_continue))
                }
            },
            dismissButton = {
                TextButton(onClick = { explaining = false }) {
                    Text(stringResource(R.string.cancel))
                }
            },
        ) {
            Text(stringResource(R.string.protection_ask_body))
        }
    }

    Page {
        Heading(stringResource(R.string.nav_protection))
        FocusCard {
            Heading(stringResource(filterTitle(state)), MaterialTheme.typography.titleMedium)
            MutedText(stringResource(filterBody(state)))
            if (state == FilterState.RUNNING || state == FilterState.STARTING) {
                SecondaryButton(stringResource(R.string.protection_turn_off)) {
                    context.startService(
                        ProtectionVpnService.intent(context, ProtectionVpnService.ACTION_STOP),
                    )
                }
            } else {
                PrimaryButton(stringResource(R.string.protection_turn_on)) {
                    // Explained before Android asks, never after.
                    if (VpnService.prepare(context) == null) start(context) else explaining = true
                }
            }
        }
        SiteList(
            title = R.string.protection_blocked_title,
            hint = R.string.protection_blocked_hint,
            field = R.string.protection_block_field,
            add = R.string.protection_block_add,
            sites = blocked,
            onAdd = { input -> store.block(input).also { changed() } },
            onRemove = {
                store.unblock(it)
                changed()
            },
        )
        SiteList(
            title = R.string.protection_allowed_title,
            hint = R.string.protection_allowed_hint,
            field = R.string.protection_allow_field,
            add = R.string.protection_allow_add,
            sites = allowed,
            onAdd = { input -> store.allow(input).also { changed() } },
            onRemove = {
                store.disallow(it)
                changed()
            },
        )
        FocusCard {
            Heading(
                stringResource(R.string.protection_limits_title),
                MaterialTheme.typography.titleMedium,
            )
            MutedText(stringResource(R.string.protection_limits_body))
        }
    }
}

@Composable
private fun SiteList(
    title: Int,
    hint: Int,
    field: Int,
    add: Int,
    sites: Set<String>,
    onAdd: (String) -> Boolean,
    onRemove: (String) -> Unit,
) {
    var input by rememberSaveable { mutableStateOf("") }
    var refused by rememberSaveable { mutableStateOf(false) }
    val submit = {
        if (input.isNotBlank()) {
            refused = !onAdd(input)
            if (!refused) input = ""
        }
    }
    FocusCard {
        Heading(stringResource(title), MaterialTheme.typography.titleMedium)
        MutedText(stringResource(hint))
        OutlinedTextField(
            value = input,
            onValueChange = {
                input = it
                refused = false
            },
            label = { Text(stringResource(field)) },
            isError = refused,
            singleLine = true,
            keyboardOptions =
                KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { submit() }),
            modifier = Modifier.fillMaxWidth(),
        )
        if (refused) {
            Text(
                text = stringResource(R.string.protection_invalid),
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodyMedium,
            )
        }
        SecondaryButton(stringResource(add), submit)
        if (sites.isEmpty()) MutedText(stringResource(R.string.protection_list_empty))
        sites.sorted().forEach { site ->
            Row(
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(site, modifier = Modifier.weight(1f))
                val description = stringResource(R.string.protection_remove_site, site)
                TextButton(
                    onClick = { onRemove(site) },
                    modifier = Modifier.semantics { contentDescription = description },
                ) {
                    Text(stringResource(R.string.protection_remove))
                }
            }
        }
    }
}
