package org.focusguard.app.focus

import android.content.Context
import org.focusguard.engine.FocusEngineException
import org.focusguard.engine.FocusPhase
import org.focusguard.engine.RustFocusSessionEngine

/**
 * Pauses a session that was running when the phone went off, without waiting for the app to be
 * opened. Does nothing for any other session: the screen deals with those.
 */
fun pauseAfterRestart(context: Context) {
    val storage = PreferencesSessionStorage(context)
    val stored = storage.session ?: return
    val device = androidDevice(context)
    if (stored.bootCount == device.bootCount()) return
    val engine = RustFocusSessionEngine()
    try {
        val atLastSave = engine.snapshot(engine.decode(stored.data), stored.savedAtMs)
        if (atLastSave.phase != FocusPhase.RUNNING) return
    } catch (error: FocusEngineException) {
        // Damaged data: the screen reports it when the app is opened.
        return
    }
    // Restoring the session is what pauses it. Nothing finishes here, so nothing is recorded.
    FocusSessionController(engine, storage, device, AndroidSessionAlarm(context)) {}
}
