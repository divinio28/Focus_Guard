package org.focusguard.app.ui.screens

import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import org.focusguard.app.R
import org.focusguard.app.ui.components.Heading
import org.focusguard.app.ui.components.MutedText
import org.focusguard.app.ui.components.Page
import org.focusguard.app.ui.components.PrimaryButton

/** Whether the introduction has been read or skipped. */
class IntroStore(context: Context) {
    private val preferences = context.getSharedPreferences("intro", Context.MODE_PRIVATE)

    var seen: Boolean
        get() = preferences.getBoolean("seen", false)
        set(value) = preferences.edit().putBoolean("seen", value).apply()
}

private val pages =
    listOf(
        R.string.intro_focus_title to R.string.intro_focus_body,
        R.string.intro_private_title to R.string.intro_private_body,
        R.string.intro_limits_title to R.string.intro_limits_body,
    )

@Composable
fun IntroScreen(onDone: () -> Unit) {
    var index by rememberSaveable { mutableIntStateOf(0) }
    BackHandler(enabled = index > 0) { index -= 1 }
    val (title, body) = pages[index]
    val last = index == pages.lastIndex
    Scaffold { padding ->
        Box(Modifier.padding(padding)) {
            Page {
                MutedText(stringResource(R.string.intro_step, index + 1, pages.size))
                Heading(stringResource(title))
                Text(stringResource(body), style = MaterialTheme.typography.bodyLarge)
                PrimaryButton(
                    stringResource(if (last) R.string.intro_start else R.string.intro_next),
                ) {
                    if (last) onDone() else index += 1
                }
                if (!last) {
                    TextButton(onClick = onDone) { Text(stringResource(R.string.intro_skip)) }
                }
            }
        }
    }
}
