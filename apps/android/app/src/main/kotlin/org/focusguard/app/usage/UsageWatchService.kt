package org.focusguard.app.usage

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import java.time.LocalDate
import java.time.LocalTime
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.focusguard.app.MainActivity
import org.focusguard.app.R
import org.focusguard.app.focus.minutesDone
import org.focusguard.app.history.HistoryDatabase
import org.focusguard.app.language.localeOverride
import org.focusguard.engine.Usage

private const val WATCH_CHANNEL = "usage_watch"
private const val REMINDER_CHANNEL = "usage_reminder"
private const val WATCH_NOTIFICATION = 30
/** A reminder is calm: a quarter of a minute late changes nothing. */
private const val EVERY_MS = 15_000L

/** Whether the user turned the reminders on. */
class UsageStore(context: Context) {
    private val preferences = context.getSharedPreferences("usage", Context.MODE_PRIVATE)

    var enabled: Boolean
        get() = preferences.getBoolean("enabled", false)
        set(value) = preferences.edit().putBoolean("enabled", value).apply()
}

/**
 * Starts or stops the watch to match what the user turned on. It runs only with the reminders on
 * and usage access granted. Call it from the screen, or after an update.
 */
fun syncUsageWatch(context: Context) {
    val service = Intent(context, UsageWatchService::class.java)
    if (UsageStore(context).enabled && hasUsageAccess(context)) {
        context.startForegroundService(service)
    } else {
        context.stopService(service)
    }
}

/**
 * Reminds once a day, for each app with a rule, when the app at the front has reached what the
 * user chose. Runs with a visible notification, and only looks while the screen is on.
 */
class UsageWatchService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var watching = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        show()
        if (!watching) {
            watching = true
            scope.launch { watch() }
        }
        return START_STICKY
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    private suspend fun watch() {
        val power = getSystemService(PowerManager::class.java)
        while (scope.isActive) {
            if (!UsageStore(this).enabled || !hasUsageAccess(this)) {
                stopSelf()
                return
            }
            if (power.isInteractive) remindIfDue(this)
            delay(EVERY_MS)
        }
    }

    private fun show() {
        val words = createConfigurationContext(localeOverride(this))
        getSystemService(NotificationManager::class.java)
            .createNotificationChannel(
                NotificationChannel(
                    WATCH_CHANNEL,
                    words.getString(R.string.reminders_watch_channel),
                    NotificationManager.IMPORTANCE_LOW,
                ),
            )
        val notification =
            Notification.Builder(this, WATCH_CHANNEL)
                .setSmallIcon(R.drawable.ic_focus)
                .setContentTitle(words.getString(R.string.reminders_watch_title))
                .setContentText(words.getString(R.string.reminders_watch_body))
                .setContentIntent(openApp(this))
                .setOngoing(true)
                .build()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(
                WATCH_NOTIFICATION,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE,
            )
        } else {
            startForeground(WATCH_NOTIFICATION, notification)
        }
    }
}

private fun openApp(context: Context): PendingIntent =
    PendingIntent.getActivity(
        context,
        0,
        Intent(context, MainActivity::class.java)
            .setAction(Intent.ACTION_MAIN)
            .addCategory(Intent.CATEGORY_LAUNCHER)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        PendingIntent.FLAG_IMMUTABLE,
    )

/** One look at what is open now. */
suspend fun remindIfDue(context: Context) {
    val dao = HistoryDatabase.get(context).usageRules()
    val rules = dao.all()
    if (rules.isEmpty()) return
    val usage = usageToday(context)
    val front = usage.front ?: return
    if (front in untouchablePackages(context)) return
    val rule = rules.firstOrNull { it.packageName == front } ?: return
    val day = LocalDate.now().toEpochDay().toInt()
    if (rule.remindedDay == day) return
    val used = usage.totals[front] ?: 0
    val minute = LocalTime.now().let { it.hour * 60 + it.minute }
    val due =
        Usage.reminderDue(
            rule.limitMinutes * 60_000L,
            rule.fromMinute,
            rule.toMinute,
            minute,
            used,
        )
    if (!due) return
    dao.reminded(front, day)
    remind(context, front, used)
}

/** Silently does nothing when the user has not allowed notifications. */
private fun remind(context: Context, packageName: String, usedMs: Long) {
    val words = context.createConfigurationContext(localeOverride(context))
    val packages = context.packageManager
    val label =
        runCatching {
            packages.getApplicationInfo(packageName, 0).loadLabel(packages).toString()
        }.getOrDefault(packageName)
    val minutes = minutesDone(usedMs)
    val manager = context.getSystemService(NotificationManager::class.java)
    manager.createNotificationChannel(
        NotificationChannel(
            REMINDER_CHANNEL,
            words.getString(R.string.reminders_reminder_channel),
            NotificationManager.IMPORTANCE_DEFAULT,
        ),
    )
    manager.notify(
        // One notification for each app: a second app does not hide the first.
        packageName,
        WATCH_NOTIFICATION + 1,
        Notification.Builder(context, REMINDER_CHANNEL)
            .setSmallIcon(R.drawable.ic_focus)
            .setContentTitle(words.getString(R.string.reminders_reminder_title, label))
            .setContentText(
                words.resources.getQuantityString(R.plurals.reminders_reminder_body, minutes, minutes),
            )
            .setCategory(Notification.CATEGORY_REMINDER)
            .setContentIntent(openApp(context))
            .setAutoCancel(true)
            .build(),
    )
}
