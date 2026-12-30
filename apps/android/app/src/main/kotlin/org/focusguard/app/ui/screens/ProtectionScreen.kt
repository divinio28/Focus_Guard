package org.focusguard.app.ui.screens

import android.Manifest
import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.VpnService
import android.os.Build
import android.provider.Settings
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
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import org.focusguard.app.BuildConfig
import org.focusguard.app.R
import org.focusguard.app.protection.ProtectionStatus
import org.focusguard.app.protection.ProtectionStore
import org.focusguard.app.protection.ProtectionVpnService
import org.focusguard.app.protection.Snapshot
import org.focusguard.app.protection.UnderlyingNetworks
import org.focusguard.app.protection.diagnosis
import org.focusguard.app.protection.diagnosisSummary
import org.focusguard.app.protection.protectionState
import org.focusguard.app.protection.stateBody
import org.focusguard.app.protection.stateTitle
import org.focusguard.app.ui.components.FocusCard
import org.focusguard.app.ui.components.FocusDialog
import org.focusguard.app.ui.components.Heading
import org.focusguard.app.ui.components.MutedText
import org.focusguard.app.ui.components.Page
import org.focusguard.app.ui.components.PrimaryButton
import org.focusguard.app.ui.components.SecondaryButton
import org.focusguard.app.ui.components.rememberNotificationsAsked
import org.focusguard.app.ui.components.shouldAskForNotifications
import org.focusguard.engine.ProtectionState

private fun send(context: Context, action: String) {
    val intent = ProtectionVpnService.intent(context, action)
    if (action == ProtectionVpnService.ACTION_START ||
        action == ProtectionVpnService.ACTION_RESTART
    ) {
        context.startForegroundService(intent)
    } else {
        context.startService(intent)
    }
}

/** Strict private DNS, read from the networks as they are now. */
private fun strictPrivateDns(context: Context): Boolean =
    UnderlyingNetworks(context).apply { read() }.strictPrivateDns()

private enum class Explanation { VPN, PRIVATE_DNS }

@Composable
fun ProtectionScreen() {
    val context = LocalContext.current
    val store = remember { ProtectionStore(context) }
    val seen by ProtectionStatus.observed.collectAsStateWithLifecycle()
    var blocked by remember { mutableStateOf(store.blocked) }
    var allowed by remember { mutableStateOf(store.allowed) }
    var explaining by rememberSaveable { mutableStateOf<Explanation?>(null) }
    val state = remember(seen) { protectionState(context, seen) }

    val start = { send(context, ProtectionVpnService.ACTION_START) }
    val notifications =
        rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { start() }
    // Warnings need the permission on Android 13 and later: asked once, after the consent.
    val startAsking = {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            shouldAskForNotifications(context)
        ) {
            rememberNotificationsAsked(context)
            notifications.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            start()
        }
    }
    val consent =
        rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
            if (it.resultCode == Activity.RESULT_OK) startAsking()
        }
    val turnOn = {
        when {
            strictPrivateDns(context) -> explaining = Explanation.PRIVATE_DNS
            // Explained before Android asks, never after.
            VpnService.prepare(context) != null -> explaining = Explanation.VPN
            else -> startAsking()
        }
    }

    LifecycleResumeEffect(Unit) {
        if (store.wanted && !store.revoked && ProtectionVpnService.alive) {
            send(context, ProtectionVpnService.ACTION_CHECK)
        }
        onPauseOrDispose {}
    }

    fun changed() {
        blocked = store.blocked
        allowed = store.allowed
        if (ProtectionVpnService.alive) send(context, ProtectionVpnService.ACTION_RELOAD)
    }

    when (explaining) {
        Explanation.VPN ->
            FocusDialog(
                title = stringResource(R.string.protection_ask_title),
                onDismiss = { explaining = null },
                confirmButton = {
                    TextButton(
                        onClick = {
                            explaining = null
                            VpnService.prepare(context)?.let(consent::launch) ?: startAsking()
                        },
                    ) {
                        Text(stringResource(R.string.protection_continue))
                    }
                },
                dismissButton = {
                    TextButton(onClick = { explaining = null }) {
                        Text(stringResource(R.string.cancel))
                    }
                },
            ) {
                Text(stringResource(R.string.protection_ask_body))
            }
        Explanation.PRIVATE_DNS ->
            FocusDialog(
                title = stringResource(R.string.protection_strict_title),
                onDismiss = { explaining = null },
                confirmButton = {
                    TextButton(
                        onClick = {
                            explaining = null
                            openNetworkSettings(context)
                        },
                    ) {
                        Text(stringResource(R.string.protection_network_settings))
                    }
                },
                dismissButton = {
                    TextButton(onClick = { explaining = null }) {
                        Text(stringResource(R.string.cancel))
                    }
                },
            ) {
                Text(stringResource(R.string.protection_strict_help))
            }
        null -> Unit
    }

    Page {
        Heading(stringResource(R.string.nav_protection))
        FocusCard {
            Heading(
                stringResource(stateTitle(state, seen.waitingForNetwork)),
                MaterialTheme.typography.titleMedium,
            )
            MutedText(stringResource(stateBody(state, seen)))
            if (!seen.tunnelUp && store.stalled) {
                Text(stringResource(R.string.protection_stalled))
            }
            when (state) {
                ProtectionState.OFF ->
                    PrimaryButton(stringResource(R.string.protection_turn_on), turnOn)
                ProtectionState.OTHER_VPN,
                ProtectionState.TURNED_OFF,
                ProtectionState.STOPPED,
                ProtectionState.NEEDS_CONSENT,
                ProtectionState.NOT_VERIFIED,
                -> PrimaryButton(stringResource(R.string.protection_retry), turnOn)
                ProtectionState.STRICT_PRIVATE_DNS -> {
                    MutedText(stringResource(R.string.protection_strict_help))
                    PrimaryButton(stringResource(R.string.protection_network_settings)) {
                        openNetworkSettings(context)
                    }
                }
                ProtectionState.INTERNET_BLOCKED ->
                    PrimaryButton(stringResource(R.string.protection_vpn_settings)) {
                        openVpnSettings(context)
                    }
                ProtectionState.CHECKING, ProtectionState.ACTIVE -> Unit
            }
            if (state != ProtectionState.OFF) {
                SecondaryButton(stringResource(R.string.protection_turn_off)) {
                    send(context, ProtectionVpnService.ACTION_STOP)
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
        if (BuildConfig.APP_CUT) AppCutCard(seen, state != ProtectionState.OFF, ::changed)
        AdultListCard(::changed)
        PersonalListCard(::changed)
        AlwaysOnCard()
        DiagnosisCard(seen)
        FocusCard {
            Heading(
                stringResource(R.string.protection_limits_title),
                MaterialTheme.typography.titleMedium,
            )
            MutedText(stringResource(R.string.protection_limits_body))
        }
    }
}

private fun openNetworkSettings(context: Context) {
    context.startActivity(Intent(Settings.ACTION_WIRELESS_SETTINGS))
}

private fun openVpnSettings(context: Context) {
    context.startActivity(Intent(Settings.ACTION_VPN_SETTINGS))
}

/** Android's permanent VPN: offered, never turned on by the app. */
@Composable
private fun AlwaysOnCard() {
    val context = LocalContext.current
    FocusCard {
        Heading(
            stringResource(R.string.protection_always_on_title),
            MaterialTheme.typography.titleMedium,
        )
        MutedText(stringResource(R.string.protection_always_on_body))
        SecondaryButton(stringResource(R.string.protection_vpn_settings)) {
            openVpnSettings(context)
        }
    }
}

@Composable
private fun DiagnosisCard(seen: Snapshot) {
    val context = LocalContext.current
    val lines = remember(seen) { diagnosis(context, seen) }
    FocusCard {
        Heading(
            stringResource(R.string.diagnosis_title),
            MaterialTheme.typography.titleMedium,
        )
        lines.forEach { (label, value) ->
            MutedText(stringResource(R.string.diagnosis_line, label, value))
        }
        SecondaryButton(stringResource(R.string.diagnosis_copy)) {
            context
                .getSystemService(ClipboardManager::class.java)
                .setPrimaryClip(
                    ClipData.newPlainText("FOCUS GUARD", diagnosisSummary(context, seen)),
                )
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
