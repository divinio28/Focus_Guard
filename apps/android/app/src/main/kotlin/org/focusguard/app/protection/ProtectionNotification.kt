package org.focusguard.app.protection

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.drawable.Icon
import org.focusguard.app.MainActivity
import org.focusguard.app.R
import org.focusguard.app.language.localeOverride

private const val CHANNEL = "protection"

/** The same intent as the launcher icon, so that it brings the app's task forward. */
internal fun openApp(context: Context): PendingIntent =
    PendingIntent.getActivity(
        context,
        0,
        Intent(context, MainActivity::class.java)
            .setAction(Intent.ACTION_MAIN)
            .addCategory(Intent.CATEGORY_LAUNCHER)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        PendingIntent.FLAG_IMMUTABLE,
    )

/** Shown while the filter runs, with a way to turn it off. */
internal fun runningNotification(context: Context): Notification {
    // In the language chosen in the app, which may not be the phone's.
    val words = context.createConfigurationContext(localeOverride(context))
    context
        .getSystemService(NotificationManager::class.java)
        .createNotificationChannel(
            NotificationChannel(
                CHANNEL,
                words.getString(R.string.nav_protection),
                NotificationManager.IMPORTANCE_LOW,
            ),
        )
    val stop =
        PendingIntent.getService(
            context,
            0,
            ProtectionVpnService.intent(context, ProtectionVpnService.ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE,
        )
    return Notification.Builder(context, CHANNEL)
        .setSmallIcon(R.drawable.ic_protection)
        .setContentTitle(words.getString(R.string.protection_running_title))
        .setContentIntent(openApp(context))
        .setOngoing(true)
        .addAction(
            Notification.Action.Builder(
                Icon.createWithResource(context, R.drawable.ic_protection),
                words.getString(R.string.protection_turn_off),
                stop,
            )
                .build(),
        )
        .build()
}
