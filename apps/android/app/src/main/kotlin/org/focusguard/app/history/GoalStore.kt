package org.focusguard.app.history

import android.content.Context

/** The optional daily goal. */
class GoalStore(context: Context) {
    private val preferences = context.getSharedPreferences("goal", Context.MODE_PRIVATE)

    /** Null when the user has not set one. */
    var minutes: Int?
        get() = preferences.getInt(KEY, 0).takeIf { it > 0 }
        set(value) {
            val editor = preferences.edit()
            if (value == null) editor.remove(KEY) else editor.putInt(KEY, value)
            editor.apply()
        }

    private companion object {
        const val KEY = "minutes"
    }
}
