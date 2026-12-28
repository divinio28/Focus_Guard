package org.focusguard.app.notifications

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import org.focusguard.app.MainActivity
import org.focusguard.app.R
import org.focusguard.app.focus.minutesDone
import org.focusguard.app.language.localeOverride

private const val CHANNEL = "session_end"
private const val NOTIFICATION = 1

/** Silently does nothing when the user has not allowed notifications. */
fun notifySessionEnded(context: Context, focusedMs: Long) {
    // In the language chosen in the app, which may not be the phone's.
    val words = context.createConfigurationContext(localeOverride(context))
    val manager = context.getSystemService(NotificationManager::class.java)
    manager.createNotificationChannel(
        NotificationChannel(
            CHANNEL,
            words.getString(R.string.notification_channel),
            NotificationManager.IMPORTANCE_DEFAULT,
        ),
    )
    val minutes = minutesDone(focusedMs)
    // The same intent as the launcher icon, so that it brings the app's task forward.
    val open =
        Intent(context, MainActivity::class.java)
            .setAction(Intent.ACTION_MAIN)
            .addCategory(Intent.CATEGORY_LAUNCHER)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    manager.notify(
        NOTIFICATION,
        Notification.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_focus)
            .setContentTitle(words.getString(R.string.notification_title))
            .setContentText(
                words.resources.getQuantityString(R.plurals.focus_minutes_done, minutes, minutes),
            )
            .setCategory(Notification.CATEGORY_ALARM)
            .setContentIntent(
                PendingIntent.getActivity(context, 0, open, PendingIntent.FLAG_IMMUTABLE),
            )
            .setAutoCancel(true)
            .build(),
    )
}
