package org.focusguard.app.notifications

import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZonedDateTime
import kotlinx.coroutines.launch
import org.focusguard.app.MainActivity
import org.focusguard.app.R
import org.focusguard.app.history.HistoryDatabase
import org.focusguard.app.language.localeOverride

private const val CHANNEL = "habit_reminder"
private const val NOTIFICATION = 20

/** The optional daily reminder. Off until the user turns it on. */
class ReminderStore(context: Context) {
    private val preferences =
        context.getSharedPreferences("habit_reminder", Context.MODE_PRIVATE)

    var enabled: Boolean
        get() = preferences.getBoolean("enabled", false)
        set(value) = preferences.edit().putBoolean("enabled", value).apply()

    /** Minutes since midnight. */
    var minute: Int
        get() = preferences.getInt("minute", 20 * 60)
        set(value) = preferences.edit().putInt("minute", value).apply()
}

/** The next time the local clock shows [minute] of the day, after [now]. */
fun nextReminder(now: ZonedDateTime, minute: Int): ZonedDateTime {
    val time = LocalTime.of(minute / 60, minute % 60)
    val today = ZonedDateTime.of(now.toLocalDate(), time, now.zone)
    return if (today.isAfter(now)) {
        today
    } else {
        ZonedDateTime.of(now.toLocalDate().plusDays(1), time, now.zone)
    }
}

/**
 * Sets the next reminder, or cancels it when it is off. An inexact alarm: a few minutes late does
 * not matter, and it needs no permission.
 */
fun scheduleHabitReminder(context: Context) {
    val manager = context.getSystemService(AlarmManager::class.java)
    val operation =
        PendingIntent.getBroadcast(
            context,
            0,
            Intent(context, HabitReminderReceiver::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    val store = ReminderStore(context)
    if (!store.enabled) {
        manager.cancel(operation)
        return
    }
    val at = nextReminder(ZonedDateTime.now(), store.minute).toInstant().toEpochMilli()
    manager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, operation)
}

/** Asks how the day went, only when a commitment still has no answer for it. */
class HabitReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (!ReminderStore(context).enabled) return
        val commitments = HistoryDatabase.get(context).commitments()
        val pending = goAsync()
        HistoryDatabase.writes.launch {
            try {
                if (commitments.unanswered(LocalDate.now().toEpochDay().toInt()) > 0) {
                    notifyHabits(context)
                }
                scheduleHabitReminder(context)
            } finally {
                pending?.finish()
            }
        }
    }
}

/** Silently does nothing when the user has not allowed notifications. */
private fun notifyHabits(context: Context) {
    val words = context.createConfigurationContext(localeOverride(context))
    val manager = context.getSystemService(NotificationManager::class.java)
    manager.createNotificationChannel(
        NotificationChannel(
            CHANNEL,
            words.getString(R.string.habits_channel),
            NotificationManager.IMPORTANCE_DEFAULT,
        ),
    )
    val open =
        Intent(context, MainActivity::class.java)
            .setAction(Intent.ACTION_MAIN)
            .addCategory(Intent.CATEGORY_LAUNCHER)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    manager.notify(
        NOTIFICATION,
        Notification.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_focus)
            .setContentTitle(words.getString(R.string.habits_notification_title))
            .setContentText(words.getString(R.string.habits_notification_body))
            .setCategory(Notification.CATEGORY_REMINDER)
            .setContentIntent(
                PendingIntent.getActivity(context, 0, open, PendingIntent.FLAG_IMMUTABLE),
            )
            .setAutoCancel(true)
            .build(),
    )
}
