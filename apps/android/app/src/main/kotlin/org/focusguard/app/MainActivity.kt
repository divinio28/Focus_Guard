package org.focusguard.app

import android.content.Context
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import org.focusguard.app.language.LanguageStore
import org.focusguard.app.language.localeOverride
import org.focusguard.app.ui.FocusGuardApp
import org.focusguard.app.ui.theme.FocusGuardTheme

class MainActivity : ComponentActivity() {
    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(newBase)
        applyOverrideConfiguration(localeOverride(newBase))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        val transparentDark = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        enableEdgeToEdge(statusBarStyle = transparentDark, navigationBarStyle = transparentDark)
        super.onCreate(savedInstanceState)
        val languageStore = LanguageStore(this)
        setContent {
            FocusGuardTheme {
                FocusGuardApp(
                    language = languageStore.choice,
                    onLanguageChange = { choice ->
                        if (choice != languageStore.choice) {
                            languageStore.choice = choice
                            // The view model survives, so a running session continues.
                            recreate()
                        }
                    },
                )
            }
        }
    }
}
