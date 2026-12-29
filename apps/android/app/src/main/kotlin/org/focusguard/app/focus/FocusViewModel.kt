package org.focusguard.app.focus

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import org.focusguard.app.history.databaseRecorder
import org.focusguard.engine.RustFocusSessionEngine

/** Keeps the controller across configuration changes. The session itself is on disk. */
class FocusViewModel(application: Application) : AndroidViewModel(application) {
    val controller =
        FocusSessionController(
            engine = RustFocusSessionEngine(),
            storage = PreferencesSessionStorage(application),
            device = androidDevice(application),
            alarm = AndroidSessionAlarm(application),
            history = databaseRecorder(application),
        )
}
