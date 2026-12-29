package org.focusguard.app.ui.screens

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.focusguard.app.R
import org.focusguard.app.protection.ProtectionLists
import org.focusguard.app.protection.ProtectionStore
import org.focusguard.app.ui.components.FocusCard
import org.focusguard.app.ui.components.Heading
import org.focusguard.app.ui.components.MutedText
import org.focusguard.app.ui.components.SecondaryButton
import org.focusguard.engine.SiteFilter

/** The adult-site list shipped with the app, off until the user turns it on. */
@Composable
fun AdultListCard(onChanged: () -> Unit) {
    val context = LocalContext.current
    val store = remember { ProtectionStore(context) }
    var on by remember { mutableStateOf(store.adultList) }
    val entries = remember { SiteFilter.entries(ProtectionLists(context).adult()) ?: 0 }
    FocusCard {
        Row(
            modifier =
                Modifier.fillMaxWidth().toggleable(value = on, role = Role.Switch) {
                    on = it
                    store.adultList = it
                    onChanged()
                },
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Heading(
                stringResource(R.string.protection_adult_title),
                MaterialTheme.typography.titleMedium,
            )
            Switch(checked = on, onCheckedChange = null)
        }
        MutedText(stringResource(R.string.protection_adult_body, entries))
        MutedText(stringResource(R.string.protection_adult_sources))
    }
}

/** A list the user imports from a file on the phone. Nothing is downloaded. */
@Composable
fun PersonalListCard(onChanged: () -> Unit) {
    val context = LocalContext.current
    val lists = remember { ProtectionLists(context) }
    val scope = rememberCoroutineScope()
    var entries by remember { mutableIntStateOf(lists.personalEntries()) }
    var message by remember { mutableStateOf<Int?>(null) }

    fun import(uri: Uri) {
        message = R.string.protection_import_reading
        scope.launch {
            val imported =
                withContext(Dispatchers.Default) {
                    try {
                        context.contentResolver.openInputStream(uri)?.use(lists::import)
                    } catch (error: java.io.IOException) {
                        null
                    } catch (error: SecurityException) {
                        null
                    }
                }
            message = if (imported == null) R.string.protection_import_failed else null
            if (imported != null) {
                entries = imported
                onChanged()
            }
        }
    }

    val picker =
        rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            if (uri != null) import(uri)
        }

    FocusCard {
        Heading(
            stringResource(R.string.protection_import_title),
            MaterialTheme.typography.titleMedium,
        )
        MutedText(stringResource(R.string.protection_import_body))
        if (entries > 0) Text(stringResource(R.string.protection_import_count, entries))
        message?.let { MutedText(stringResource(it)) }
        SecondaryButton(stringResource(R.string.protection_import_choose)) {
            // Hosts files often have no extension, so any type is offered.
            picker.launch(arrayOf("*/*"))
        }
        if (entries > 0) {
            SecondaryButton(stringResource(R.string.protection_import_remove)) {
                lists.removePersonal()
                entries = 0
                message = null
                onChanged()
            }
        }
    }
}
