package org.focusguard.app.ui.screens

import androidx.compose.runtime.Composable
import org.focusguard.app.ui.components.Heading
import org.focusguard.app.ui.components.MutedText
import org.focusguard.app.ui.components.Page

/** Says plainly that a section is not built yet. Never add controls that do nothing. */
@Composable
fun UnavailableScreen(title: String, body: String) {
    Page {
        Heading(title)
        MutedText(body)
    }
}
