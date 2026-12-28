package org.focusguard.app.language

import android.content.Context
import android.content.res.Configuration
import android.os.LocaleList
import java.util.Locale

/**
 * Remembers the chosen language on this device.
 *
 * This is SharedPreferences rather than DataStore because the value is needed
 * synchronously, before the activity loads its first resource.
 */
class LanguageStore(context: Context) {
    private val preferences = context.getSharedPreferences("language", Context.MODE_PRIVATE)

    var choice: AppLanguage
        get() = AppLanguage.fromKey(preferences.getString(KEY, null))
        set(value) = preferences.edit().putString(KEY, value.key).apply()

    private companion object {
        const val KEY = "choice"
    }
}

/** A configuration that overrides the locale and nothing else. */
fun localeOverride(base: Context): Configuration {
    val system = base.resources.configuration.locales
    val systemLocales: List<Locale> = List(system.size()) { system[it] }
    val locale = resolveLocale(LanguageStore(base).choice, systemLocales)
    return Configuration().apply {
        // Zero means "not set". The default of 1 would cancel the user's text size.
        fontScale = 0f
        setLocales(LocaleList(locale))
    }
}
