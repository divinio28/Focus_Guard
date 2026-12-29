package org.focusguard.app.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import org.focusguard.app.BuildConfig
import org.focusguard.app.R
import org.focusguard.app.language.AppLanguage
import org.focusguard.app.ui.components.FocusCard
import org.focusguard.app.ui.components.Heading
import org.focusguard.app.ui.components.MutedText
import org.focusguard.app.ui.components.Page

@Composable
fun SettingsScreen(language: AppLanguage, onLanguageChange: (AppLanguage) -> Unit) {
    Page {
        Heading(stringResource(R.string.nav_settings))
        FocusCard {
            Heading(
                stringResource(R.string.settings_language),
                MaterialTheme.typography.titleMedium,
            )
            Column(Modifier.selectableGroup()) {
                AppLanguage.entries.forEach { option ->
                    LanguageOption(
                        option = option,
                        selected = option == language,
                        onSelect = { onLanguageChange(option) },
                    )
                }
            }
            MutedText(stringResource(R.string.settings_language_system_hint))
        }
        FocusCard {
            Heading(
                stringResource(R.string.settings_privacy),
                MaterialTheme.typography.titleMedium,
            )
            MutedText(stringResource(R.string.settings_privacy_body))
        }
        FocusCard {
            Heading(
                stringResource(R.string.settings_boot_title),
                MaterialTheme.typography.titleMedium,
            )
            MutedText(stringResource(R.string.settings_boot_body))
        }
        FocusCard {
            Heading(
                stringResource(R.string.settings_about),
                MaterialTheme.typography.titleMedium,
            )
            MutedText(stringResource(R.string.settings_version, BuildConfig.VERSION_NAME))
            MutedText(stringResource(R.string.settings_license))
            MutedText(stringResource(R.string.settings_disclaimer))
        }
    }
}

@Composable
private fun LanguageOption(option: AppLanguage, selected: Boolean, onSelect: () -> Unit) {
    val label =
        when (option) {
            AppLanguage.SYSTEM -> R.string.settings_language_system
            // Each language is written in itself, so it can be found from any other.
            AppLanguage.FRENCH -> R.string.language_french
            AppLanguage.ENGLISH -> R.string.language_english
        }
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .selectable(selected = selected, role = Role.RadioButton, onClick = onSelect),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        RadioButton(selected = selected, onClick = null)
        Text(text = stringResource(label), style = MaterialTheme.typography.bodyLarge)
    }
}
