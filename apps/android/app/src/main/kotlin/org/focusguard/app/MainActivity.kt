package org.focusguard.app

import android.content.Context
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.addCallback
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import org.focusguard.app.language.LanguageStore
import org.focusguard.app.language.localeOverride
import org.focusguard.app.notifications.scheduleHabitReminder
import org.focusguard.app.protection.ProtectionStatus
import org.focusguard.app.protection.recoverProtection
import org.focusguard.app.ui.FocusGuardApp
import org.focusguard.app.ui.theme.FocusGuardTheme
import org.focusguard.app.usage.syncUsageWatch

class MainActivity : ComponentActivity() {
    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(newBase)
        applyOverrideConfiguration(localeOverride(newBase))
    }

    // After a forced stop, opening the app is the first chance to bring protection back.
    override fun onResume() {
        super.onResume()
        recoverProtection(this)
        // The reminder is not set again at the start of the phone: this is where it comes back.
        scheduleHabitReminder(this)
        syncUsageWatch(this)
        // Anything may have changed in Android's settings or in another app meanwhile.
        ProtectionStatus.report { it }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        val transparentDark = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        enableEdgeToEdge(statusBarStyle = transparentDark, navigationBarStyle = transparentDark)
        super.onCreate(savedInstanceState)
        // Before Android 12, back finishes the root activity and the running session
        // is lost with it. Do what newer versions do and keep the task.
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {
            onBackPressedDispatcher.addCallback(this) { moveTaskToBack(true) }
        }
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
