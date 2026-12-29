package org.focusguard.app.focus

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import org.focusguard.app.notifications.SessionEndReceiver
import org.focusguard.engine.FocusEngineException
import org.focusguard.engine.FocusPhase
import org.focusguard.engine.FocusSessionEngine
import org.focusguard.engine.FocusSnapshot

data class StoredEnd(val stored: StoredSession, val snapshot: FocusSnapshot)

/** Wakes the app when a running session ends. */
interface SessionAlarm {
    /** Replaces any alarm already set. [atElapsedMs] is on the session's monotonic clock. */
    fun schedule(id: String, atElapsedMs: Long)

    fun cancel()
}

/** Android 12 lets the user take exact alarms away from an app. */
fun canUseExactAlarms(context: Context): Boolean =
    Build.VERSION.SDK_INT < Build.VERSION_CODES.S ||
        context.getSystemService(AlarmManager::class.java).canScheduleExactAlarms()

class AndroidSessionAlarm(context: Context) : SessionAlarm {
    private val context = context.applicationContext
    private val manager = this.context.getSystemService(AlarmManager::class.java)

    override fun schedule(id: String, atElapsedMs: Long) {
        val operation = operation(id, PendingIntent.FLAG_UPDATE_CURRENT) ?: return
        val type = AlarmManager.ELAPSED_REALTIME_WAKEUP
        if (canUseExactAlarms(context)) {
            manager.setExactAndAllowWhileIdle(type, atElapsedMs, operation)
        } else {
            // May ring minutes late. The screen says so.
            manager.setAndAllowWhileIdle(type, atElapsedMs, operation)
        }
    }

    override fun cancel() {
        operation("", PendingIntent.FLAG_NO_CREATE)?.let(manager::cancel)
    }

    private fun operation(id: String, flag: Int): PendingIntent? =
        PendingIntent.getBroadcast(
            context,
            0,
            Intent(context, SessionEndReceiver::class.java).putExtra(EXTRA_ID, id),
            flag or PendingIntent.FLAG_IMMUTABLE,
        )

    companion object {
        const val EXTRA_ID = "session"
    }
}

/**
 * The session that just ended, when the alarm for [id] rings. Null if that session is
 * no longer the current one, or isn't over; an early alarm is set again.
 */
fun sessionEndedByAlarm(
    id: String,
    engine: FocusSessionEngine,
    storage: SessionStorage,
    device: Device,
    alarm: SessionAlarm,
): StoredEnd? {
    val stored =
        storage.session?.takeIf { it.id == id && it.bootCount == device.bootCount() }
            ?: return null
    return try {
        val now = device.clock()
        val snapshot = engine.snapshot(engine.decode(stored.data), now)
        when (snapshot.phase) {
            FocusPhase.COMPLETED -> StoredEnd(stored, snapshot)
            FocusPhase.RUNNING -> {
                alarm.schedule(id, now + snapshot.remainingMs)
                null
            }
            FocusPhase.PAUSED, FocusPhase.ENDED_EARLY -> null
        }
    } catch (e: FocusEngineException) {
        // Damaged data: the screen reports it when the app is opened.
        null
    }
}
