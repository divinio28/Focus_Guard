package org.focusguard.app.focus

import android.content.Context
import android.content.SharedPreferences

/** The current session and what is needed to restore it in a later process. */
data class StoredSession(
    /** Unique to this session, so that it enters the history only once. */
    val id: String,
    /** The session, as encoded by the engine. */
    val data: String,
    /** Local calendar day it started on. A later time zone change does not move it. */
    val day: Int,
    /** Wall-clock start, to show in the history. */
    val startedAtMs: Long,
    /** The boot the monotonic times below belong to. */
    val bootCount: Int,
    /** Monotonic time of the last save: the last moment known to have happened. */
    val savedAtMs: Long,
    /** Set once the finished session is in the history, so that deleting it is final. */
    val recorded: Boolean = false,
    val pausedByRestart: Boolean = false,
)

interface SessionStorage {
    var session: StoredSession?
}

/** SharedPreferences: reads and writes are immediate, also from a broadcast receiver. */
class PreferencesSessionStorage(context: Context) : SessionStorage {
    private val preferences =
        context.getSharedPreferences("current_session", Context.MODE_PRIVATE)

    override var session: StoredSession?
        get() = preferences.read()
        set(value) {
            val editor = preferences.edit().clear()
            value?.let {
                editor
                    .putString("id", it.id)
                    .putString("data", it.data)
                    .putInt("day", it.day)
                    .putLong("startedAt", it.startedAtMs)
                    .putInt("bootCount", it.bootCount)
                    .putLong("savedAt", it.savedAtMs)
                    .putBoolean("recorded", it.recorded)
                    .putBoolean("pausedByRestart", it.pausedByRestart)
            }
            editor.apply()
        }

    private fun SharedPreferences.read(): StoredSession? {
        val id = getString("id", null) ?: return null
        return StoredSession(
            id = id,
            data = getString("data", null).orEmpty(),
            day = getInt("day", 0),
            startedAtMs = getLong("startedAt", 0),
            bootCount = getInt("bootCount", 0),
            savedAtMs = getLong("savedAt", 0),
            recorded = getBoolean("recorded", false),
            pausedByRestart = getBoolean("pausedByRestart", false),
        )
    }
}
