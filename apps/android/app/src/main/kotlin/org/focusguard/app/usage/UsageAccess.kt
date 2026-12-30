package org.focusguard.app.usage

import android.app.AppOpsManager
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Process
import android.provider.Settings
import java.time.LocalDate
import java.time.ZoneId
import org.focusguard.app.protection.freePackages
import org.focusguard.engine.Usage
import org.focusguard.engine.UsageChange
import org.focusguard.engine.UsageKind
import org.focusguard.engine.UsageToday

/** An app already open at midnight was opened before: look back this far to find it. */
private const val LOOK_BACK_MS = 6 * 60 * 60 * 1000L

/** Whether the user granted "usage access" in Android's settings. */
fun hasUsageAccess(context: Context): Boolean {
    val ops = context.getSystemService(AppOpsManager::class.java)
    val operation = AppOpsManager.OPSTR_GET_USAGE_STATS
    val mode =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ops.unsafeCheckOpNoThrow(operation, Process.myUid(), context.packageName)
        } else {
            @Suppress("DEPRECATION")
            ops.checkOpNoThrow(operation, Process.myUid(), context.packageName)
        }
    return mode == AppOpsManager.MODE_ALLOWED
}

fun openUsageAccessSettings(context: Context) {
    context.startActivity(
        Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
    )
}

/** Apps never reminded about and never paused: calls, messages, emergencies, settings, home. */
fun untouchablePackages(context: Context): Set<String> {
    val home =
        context.packageManager
            .resolveActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME), 0)
            ?.activityInfo
            ?.packageName
    return freePackages(context) + listOfNotNull(home, "com.android.systemui")
}

/**
 * Today's use, read from Android and added up by the core. Nothing is kept. Empty without usage
 * access, and while the phone is still locked after a start.
 */
fun usageToday(context: Context, nowMs: Long = System.currentTimeMillis()): UsageToday {
    val midnight =
        LocalDate.now().atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
    val events =
        context.getSystemService(UsageStatsManager::class.java)
            ?.queryEvents(midnight - LOOK_BACK_MS, nowMs)
    val changes = mutableListOf<UsageChange>()
    val event = UsageEvents.Event()
    while (events != null && events.getNextEvent(event)) {
        val kind = kindOf(event.eventType) ?: continue
        changes +=
            UsageChange(
                event.packageName.orEmpty(),
                event.className.orEmpty(),
                event.timeStamp,
                kind,
            )
    }
    return Usage.today(changes, midnight, nowMs)
}

// The names of the first two changed with Android 10; their values did not.
@Suppress("DEPRECATION")
private fun kindOf(type: Int): UsageKind? =
    when (type) {
        UsageEvents.Event.MOVE_TO_FOREGROUND -> UsageKind.OPENED
        UsageEvents.Event.MOVE_TO_BACKGROUND -> UsageKind.LEFT
        // Android 9 and later.
        SCREEN_NON_INTERACTIVE -> UsageKind.SCREEN_OFF
        else -> null
    }

private const val SCREEN_NON_INTERACTIVE = 16
