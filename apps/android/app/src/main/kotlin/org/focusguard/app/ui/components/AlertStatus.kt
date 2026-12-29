package org.focusguard.app.ui.components

import android.Manifest
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.LifecycleResumeEffect
import org.focusguard.app.R
import org.focusguard.app.focus.canUseExactAlarms

private fun preferences(context: Context) =
    context.getSharedPreferences("notifications", Context.MODE_PRIVATE)

private fun notificationsAsked(context: Context) = preferences(context).getBoolean("asked", false)

/** The question is put only once, wherever it was. */
fun rememberNotificationsAsked(context: Context) {
    preferences(context).edit().putBoolean("asked", true).apply()
}

/** True until the one time the app explains and asks, on Android 13 and later. */
fun shouldAskForNotifications(context: Context): Boolean =
    Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
        context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) !=
        PackageManager.PERMISSION_GRANTED &&
        !notificationsAsked(context)

/** Explains, then asks. The session runs whatever the answer. */
@Composable
fun NotificationPrompt(onClose: () -> Unit) {
    val context = LocalContext.current
    val remember = {
        rememberNotificationsAsked(context)
        onClose()
    }
    val request =
        rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
            remember()
        }
    FocusDialog(
        title = stringResource(R.string.notification_ask_title),
        onDismiss = remember,
        confirmButton = {
            TextButton(
                onClick = {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        request.launch(Manifest.permission.POST_NOTIFICATIONS)
                    }
                },
            ) {
                Text(stringResource(R.string.notification_allow))
            }
        },
        dismissButton = {
            TextButton(onClick = remember) { Text(stringResource(R.string.notification_not_now)) }
        },
    ) {
        Text(stringResource(R.string.notification_ask_body))
    }
}

private enum class Alert { ON_TIME, OFF, LATE }

private fun alert(context: Context): Alert =
    when {
        // Nothing to report before the question has been asked.
        shouldAskForNotifications(context) -> Alert.ON_TIME
        !context.getSystemService(NotificationManager::class.java).areNotificationsEnabled() ->
            Alert.OFF
        !canUseExactAlarms(context) -> Alert.LATE
        else -> Alert.ON_TIME
    }

/** Says when the end of a session will not be announced on time, and how to change it. */
@Composable
fun AlertStatus() {
    val context = LocalContext.current
    var status by remember { mutableStateOf(alert(context)) }
    // The user may come back from the system settings, or from the permission question.
    LifecycleResumeEffect(Unit) {
        status = alert(context)
        onPauseOrDispose {}
    }
    when (status) {
        Alert.ON_TIME -> Unit
        Alert.OFF -> {
            MutedText(stringResource(R.string.notification_off))
            TextButton(
                onClick = {
                    context.startActivity(
                        Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                            .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName),
                    )
                },
            ) {
                Text(stringResource(R.string.notification_settings))
            }
        }
        Alert.LATE -> {
            MutedText(stringResource(R.string.notification_late))
            // Only Android 12 has a switch for this app; later versions grant it.
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                TextButton(
                    onClick = {
                        context.startActivity(
                            Intent(
                                Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM,
                                Uri.fromParts("package", context.packageName, null),
                            ),
                        )
                    },
                ) {
                    Text(stringResource(R.string.notification_settings))
                }
            }
        }
    }
}
