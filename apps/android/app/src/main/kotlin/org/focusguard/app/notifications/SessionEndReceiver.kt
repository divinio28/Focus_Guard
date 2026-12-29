package org.focusguard.app.notifications

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.focusguard.app.focus.AndroidSessionAlarm
import org.focusguard.app.focus.PreferencesSessionStorage
import org.focusguard.app.focus.androidDevice
import org.focusguard.app.focus.sessionEndedByAlarm
import org.focusguard.app.focus.toRecord
import org.focusguard.app.history.HistoryDatabase
import org.focusguard.engine.RustFocusSessionEngine

/** Runs when a session ends, whether or not the app is open. */
class SessionEndReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val id = intent.getStringExtra(AndroidSessionAlarm.EXTRA_ID) ?: return
        val storage = PreferencesSessionStorage(context)
        val (stored, snapshot) =
            sessionEndedByAlarm(
                id,
                RustFocusSessionEngine(),
                storage,
                androidDevice(context),
                AndroidSessionAlarm(context),
            ) ?: return
        notifySessionEnded(context, snapshot.elapsedMs)
        // Already in the history, and possibly deleted from it since.
        if (stored.recorded) return

        val record = stored.toRecord(snapshot)
        val sessions = HistoryDatabase.get(context).sessions()
        val pending = goAsync()
        HistoryDatabase.writes.launch {
            try {
                sessions.insert(record)
                // Marked only once written, so that a killed process loses nothing.
                withContext(Dispatchers.Main) {
                    storage.session
                        ?.takeIf { it.id == id }
                        ?.let { storage.session = it.copy(recorded = true) }
                }
            } finally {
                pending?.finish()
            }
        }
    }
}
