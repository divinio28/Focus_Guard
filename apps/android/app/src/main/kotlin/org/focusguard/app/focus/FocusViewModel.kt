package org.focusguard.app.focus

import android.os.SystemClock
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import org.focusguard.engine.RustFocusSessionEngine

/** Keeps the session across configuration changes and process death. */
class FocusViewModel(savedState: SavedStateHandle) : ViewModel() {
    val controller =
        FocusSessionController(
            engine = RustFocusSessionEngine(),
            storage = SavedStateStorage(savedState),
            // Keeps counting during sleep and ignores wall-clock changes.
            clock = SystemClock::elapsedRealtime,
        )
}

private class SavedStateStorage(private val savedState: SavedStateHandle) : SessionStorage {
    override var session: String?
        get() = savedState["focus_session"]
        set(value) {
            savedState["focus_session"] = value
        }
}
